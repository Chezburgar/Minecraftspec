#!/usr/bin/env node
/*
 * SpecCam Bedrock Bridge
 *
 * Bedrock scripts can't open sockets, but the game itself can dial OUT to a
 * WebSocket server via the in-game `/connect` command. This bridge sits in the
 * middle and also serves the control panel over plain HTTP:
 *
 *   browser (http://localhost:8777 or the GitHub Pages site)
 *        │ ws :8777
 *     bridge ◄── /connect ws://localhost:19131 ── Minecraft Bedrock
 *
 * The panel speaks SpecCam's JSON protocol (same as the Java mod), and the
 * bridge translates it into Bedrock `/camera` commands. While a camera mode is
 * active it freezes player movement/camera input (via /inputpermission) so your
 * keyboard doesn't drag your invisible player around — restored on Off.
 *
 * Run:  npm start   (or double-click "Start SpecCam Bridge.cmd")
 */
"use strict";

const { WebSocketServer } = require("ws");
const http = require("http");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");

const GAME_PORT = 19131;
const PANEL_PORT = 8777;
const WEB_ROOT = path.join(__dirname, "..", "web");

// ---------------------------------------------------------------------------
// Shared state (mirrors the Java mod's StateSerializer shape)
// ---------------------------------------------------------------------------

const state = {
  mode: "off",
  camera: { x: 0, y: 0, z: 0, yaw: 0, pitch: 0, speed: 12, fov: 70 },
  player: null, // {x,y,z,yaw} — feet position
  path: { keyframes: [], duration: 0, playing: false },
  easing: "ease_in_out",
};
let poseInitialized = false;
let inputLocked = false;

// Panel easing names → Bedrock /camera ease types
const EASE_MAP = {
  ease_in_out: "in_out_sine",
  smooth: "in_out_cubic",
  ease_in: "in_quad",
  ease_out: "out_quad",
  linear: "linear",
};
const bedrockEase = () => EASE_MAP[state.easing] || "in_out_sine";

let playTimers = [];
let modeTimer = null; // orbit/follow interval

// ---------------------------------------------------------------------------
// Game side — Minecraft connects to us via /connect
// ---------------------------------------------------------------------------

let game = null;
const pending = new Map(); // requestId → { commandLine, cb }

function runCommand(commandLine, cb) {
  if (!game || game.readyState !== 1) {
    cb && cb(null);
    return;
  }
  const requestId = crypto.randomUUID();
  pending.set(requestId, { commandLine, cb });
  if (pending.size > 500) pending.delete(pending.keys().next().value); // don't leak
  game.send(
    JSON.stringify({
      header: { version: 1, requestId, messagePurpose: "commandRequest", messageType: "commandRequest" },
      body: { version: 1, commandLine, origin: { type: "player" } },
    })
  );
}

// Surface in-game command failures instead of swallowing them.
let lastErrorAt = 0;
function reportGameError(commandLine, body) {
  const text = `${body.statusMessage || "command failed"} — /${commandLine.split(" ")[0]}`;
  console.log(`[bridge] ✗ game rejected: /${commandLine}\n         ${body.statusMessage || "(no message)"}`);
  const now = Date.now();
  if (now - lastErrorAt > 3000) {
    lastErrorAt = now;
    broadcast({ event: "error", message: `Minecraft: ${text}` });
  }
}

let cameraConfirmed = false;
function onCommandResponse(msg) {
  const entry = pending.get(msg.header.requestId);
  if (!entry) return;
  pending.delete(msg.header.requestId);
  const body = msg.body || {};
  if (typeof body.statusCode === "number" && body.statusCode < 0) {
    reportGameError(entry.commandLine, body);
  } else if (!cameraConfirmed && entry.commandLine.startsWith("camera")) {
    cameraConfirmed = true;
    console.log("[bridge] ✓ camera control confirmed by the game");
  }
  entry.cb && entry.cb(body);
}

function queryPlayer(cb) {
  runCommand("querytarget @s", (body) => {
    try {
      const d = JSON.parse(body.details)[0];
      // querytarget reports the entity position at eye level-ish; keep feet.
      state.player = { x: d.position.x, y: d.position.y - 1.62, z: d.position.z, yaw: d.yRot };
      cb && cb(state.player);
    } catch {
      cb && cb(null);
    }
  });
}

const fix = (n) => (Math.round(n * 100) / 100).toFixed(2);

function pushCamera(easeTime = 0.15, easeType = "linear", facing = null) {
  const c = state.camera;
  const target = facing
    ? `facing ${fix(facing.x)} ${fix(facing.y)} ${fix(facing.z)}`
    : `rot ${fix(c.pitch)} ${fix(c.yaw)}`;
  runCommand(
    `camera @s set minecraft:free ease ${easeTime} ${easeType} pos ${fix(c.x)} ${fix(c.y)} ${fix(c.z)} ${target}`
  );
}

function clearCamera() {
  runCommand("camera @s clear");
}

// Freeze/unfreeze the player's own input while the camera is detached, so
// WASD/mouse don't invisibly walk your player around (and mining stays normal
// when the camera is off).
function lockInput(lock) {
  if (lock === inputLocked) return;
  inputLocked = lock;
  const v = lock ? "disabled" : "enabled";
  runCommand(`inputpermission set @s movement ${v}`);
  runCommand(`inputpermission set @s camera ${v}`);
}

function tell(text) {
  runCommand(`tellraw @s {"rawtext":[{"text":"§b[SpecCam]§r ${text}"}]}`);
}

const gameServer = new WebSocketServer({ port: GAME_PORT });
gameServer.on("connection", (ws) => {
  console.log("[bridge] Minecraft connected 🎮");
  game = ws;
  cameraConfirmed = false;
  queryPlayer((p) => {
    if (!p) console.log("[bridge] ⚠ couldn't read player position (querytarget failed) — is this a world with cheats ON?");
    broadcastState();
  });
  tell("Bridge connected — open the panel: http://localhost:8777");

  ws.on("message", (raw) => {
    let msg;
    try { msg = JSON.parse(raw); } catch { return; }
    if (msg.header?.messagePurpose === "commandResponse") onCommandResponse(msg);
  });
  ws.on("close", () => {
    if (game === ws) game = null;
    console.log("[bridge] Minecraft disconnected");
    stopEverything();
    state.mode = "off";
    inputLocked = false;
    broadcastState();
  });
});

// Keep the player position fresh (drives orbit/follow and the panel display).
setInterval(() => {
  if (!game) return;
  const fast = state.mode === "orbit" || state.mode === "follow";
  if (fast || Date.now() % 1000 < 260) queryPlayer(() => broadcastState());
}, 250);

// ---------------------------------------------------------------------------
// Panel side — HTTP static server + WebSocket, same port + protocol as Java mod
// ---------------------------------------------------------------------------

const MIME = { ".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".png": "image/png", ".svg": "image/svg+xml", ".json": "application/json", ".ico": "image/x-icon" };

const httpServer = http.createServer((req, res) => {
  let file = (req.url || "/").split("?")[0];
  if (file === "/") file = "/index.html";
  const full = path.join(WEB_ROOT, path.normalize(file));
  if (!full.startsWith(WEB_ROOT) || !fs.existsSync(full) || !fs.statSync(full).isFile()) {
    res.writeHead(404); res.end("not found"); return;
  }
  res.writeHead(200, { "Content-Type": MIME[path.extname(full)] || "application/octet-stream" });
  fs.createReadStream(full).pipe(res);
});

const panels = new Set();
const panelServer = new WebSocketServer({ server: httpServer });
httpServer.listen(PANEL_PORT);

function stateMessage() {
  return JSON.stringify({
    event: "state",
    mode: state.mode,
    camera: state.camera,
    player: state.player,
    path: {
      keyframes: state.path.keyframes,
      duration: state.path.keyframes.length ? state.path.keyframes[state.path.keyframes.length - 1].time : 0,
      playing: state.path.playing,
    },
    cosmetics: { style: "none", vignette: 0, letterbox: 0, tint: "#000000", tintStrength: 0, ruleOfThirds: false, recIndicator: false },
    backend: "bedrock-bridge",
    gameConnected: !!game,
  });
}

function broadcast(obj) {
  const msg = typeof obj === "string" ? obj : JSON.stringify(obj);
  for (const p of panels) if (p.readyState === 1) p.send(msg);
}
function broadcastState() { broadcast(stateMessage()); }

function panelError(ws, message) {
  ws.send(JSON.stringify({ event: "error", message }));
}

function stopEverything() {
  for (const t of playTimers) clearTimeout(t);
  playTimers = [];
  if (modeTimer) { clearInterval(modeTimer); modeTimer = null; }
  state.path.playing = false;
}

function setModeOff() {
  stopEverything();
  state.mode = "off";
  clearCamera();
  lockInput(false);
}

function setModeFree(ws) {
  stopEverything();
  // Always start from a fresh player position so the camera never spawns
  // somewhere random.
  queryPlayer((p) => {
    if (!p) {
      ws && panelError(ws, "Can't find your player — make sure cheats are ON in this world, then try again.");
      return;
    }
    const wasOff = state.mode === "off";
    state.mode = "free";
    if (!poseInitialized || wasOff) {
      state.camera.x = p.x;
      state.camera.y = p.y + 1.62;
      state.camera.z = p.z;
      state.camera.yaw = p.yaw;
      state.camera.pitch = 0;
      poseInitialized = true;
    }
    lockInput(true);
    pushCamera(0.3, "in_out_sine");
    broadcastState();
  });
}

function startOrbit({ radius = 8, height = 3, degreesPerSecond = 20 }) {
  stopEverything();
  state.mode = "orbit";
  lockInput(true);
  let angle = 0;
  const tickMs = 100;
  modeTimer = setInterval(() => {
    const p = state.player;
    if (!p) return;
    angle += (degreesPerSecond * tickMs) / 1000;
    const rad = (angle * Math.PI) / 180;
    state.camera.x = p.x + radius * Math.cos(rad);
    state.camera.y = p.y + 1.62 + height;
    state.camera.z = p.z + radius * Math.sin(rad);
    poseInitialized = true;
    pushCamera(tickMs / 1000 + 0.05, "linear", { x: p.x, y: p.y + 1.62, z: p.z });
    broadcastState();
  }, tickMs);
}

function startFollow({ distance = 6, height = 2, smoothing = 0.15 }) {
  stopEverything();
  state.mode = "follow";
  lockInput(false); // follow mode: you keep walking, the camera chases you
  const tickMs = 100;
  const lerp = (a, b, t) => a + (b - a) * t;
  modeTimer = setInterval(() => {
    const p = state.player;
    if (!p) return;
    const rad = (p.yaw * Math.PI) / 180;
    const tx = p.x + Math.sin(rad) * distance;
    const tz = p.z - Math.cos(rad) * distance;
    const ty = p.y + 1.62 + height;
    const s = Math.min(Math.max(smoothing, 0.02), 1);
    if (!poseInitialized) { state.camera.x = tx; state.camera.y = ty; state.camera.z = tz; poseInitialized = true; }
    state.camera.x = lerp(state.camera.x, tx, s);
    state.camera.y = lerp(state.camera.y, ty, s);
    state.camera.z = lerp(state.camera.z, tz, s);
    pushCamera(tickMs / 1000 + 0.05, "linear", { x: p.x, y: p.y + 1.62, z: p.z });
    broadcastState();
  }, tickMs);
}

function playPath({ loop = false, speed = 1 } = {}) {
  const kfs = state.path.keyframes;
  if (kfs.length < 2) return "Need at least 2 keyframes";
  stopEverything();
  state.mode = "free";
  state.path.playing = true;
  lockInput(true);
  const rate = speed > 0 ? speed : 1;

  // Snap to the first keyframe, then ease through the rest on schedule.
  const k0 = kfs[0];
  Object.assign(state.camera, { x: k0.x, y: k0.y, z: k0.z, yaw: k0.yaw, pitch: k0.pitch });
  poseInitialized = true;
  pushCamera(0.05, "linear");

  for (let i = 1; i < kfs.length; i++) {
    const prev = kfs[i - 1];
    const kf = kfs[i];
    const startMs = (prev.time / rate) * 1000;
    const dur = Math.max((kf.time - prev.time) / rate, 0.05);
    playTimers.push(
      setTimeout(() => {
        Object.assign(state.camera, { x: kf.x, y: kf.y, z: kf.z, yaw: kf.yaw, pitch: kf.pitch });
        pushCamera(dur, bedrockEase());
        broadcastState();
      }, startMs)
    );
  }
  const endMs = (kfs[kfs.length - 1].time / rate) * 1000 + 100;
  playTimers.push(
    setTimeout(() => {
      state.path.playing = false;
      if (loop) playPath({ loop, speed });
      else broadcastState();
    }, endMs)
  );
  return null;
}

function handlePanelCommand(ws, msg) {
  const c = state.camera;
  switch (msg.cmd) {
    case "status":
      ws.send(stateMessage());
      return;
    case "setmode":
      if (msg.mode === "off") setModeOff();
      else if (msg.mode === "free") { setModeFree(ws); return; } // async, broadcasts itself
      else if (msg.mode === "orbit") startOrbit({});
      else if (msg.mode === "follow") startFollow({});
      break;
    case "setpose":
      if (state.mode === "off") { state.mode = "free"; lockInput(true); }
      if (Number.isFinite(msg.x)) c.x = msg.x;
      if (Number.isFinite(msg.y)) c.y = msg.y;
      if (Number.isFinite(msg.z)) c.z = msg.z;
      if (Number.isFinite(msg.yaw)) c.yaw = msg.yaw;
      if (Number.isFinite(msg.pitch)) c.pitch = msg.pitch;
      poseInitialized = true;
      pushCamera(0.25, "in_out_sine");
      break;
    case "nudge":
      if (!poseInitialized) { setModeFree(ws); return; }
      if (state.mode === "off") { state.mode = "free"; lockInput(true); }
      c.x += msg.dx || 0;
      c.y += msg.dy || 0;
      c.z += msg.dz || 0;
      pushCamera(0.2, "out_quad");
      break;
    case "look":
      if (!poseInitialized) { setModeFree(ws); return; }
      if (state.mode === "off") { state.mode = "free"; lockInput(true); }
      c.yaw = ((c.yaw + (msg.dx || 0) * 0.15 + 540) % 360) - 180;
      c.pitch = Math.min(90, Math.max(-90, c.pitch + (msg.dy || 0) * 0.15));
      pushCamera(0.2, "out_quad");
      break;
    case "setspeed":
      c.speed = msg.speed;
      break;
    case "setfov":
      panelError(ws, "FOV control isn't available on Bedrock — set FOV in video settings instead.");
      return;
    case "addkeyframe": {
      const last = state.path.keyframes[state.path.keyframes.length - 1];
      state.path.keyframes.push({ x: c.x, y: c.y, z: c.z, yaw: c.yaw, pitch: c.pitch, time: last ? last.time + 3 : 0, fov: 70 });
      break;
    }
    case "updatekeyframe": {
      const kf = state.path.keyframes[msg.index];
      if (kf) for (const f of ["x", "y", "z", "yaw", "pitch", "time", "fov"]) if (Number.isFinite(msg[f])) kf[f] = msg[f];
      state.path.keyframes.sort((a, b) => a.time - b.time);
      break;
    }
    case "removekeyframe":
      state.path.keyframes.splice(msg.index, 1);
      break;
    case "clearpath":
      state.path.keyframes = [];
      break;
    case "loadpath":
      if (Array.isArray(msg.keyframes)) {
        state.path.keyframes = msg.keyframes
          .filter((k) => Number.isFinite(k.x))
          .map((k, i) => ({ x: k.x, y: k.y, z: k.z, yaw: k.yaw || 0, pitch: k.pitch || 0, time: Number.isFinite(k.time) ? k.time : i * 3, fov: k.fov || 70 }));
      }
      break;
    case "seteasing":
      state.easing = msg.easing;
      break;
    case "playpath": {
      const err = playPath(msg);
      if (err) { panelError(ws, err); return; }
      break;
    }
    case "stoppath":
      stopEverything();
      break;
    case "orbit":
      startOrbit(msg);
      break;
    case "follow":
      startFollow(msg);
      break;
    case "capture":
      panelError(ws, "Hi-res capture isn't possible on Bedrock — screen-record with Win+G instead (see Live Preview).");
      return;
    case "cosmetics":
    case "listcosmetics":
      panelError(ws, "Cosmetic overlays are Java-only for now.");
      return;
    default:
      panelError(ws, `Unknown command: ${msg.cmd}`);
      return;
  }
  broadcastState();
}

panelServer.on("connection", (ws) => {
  panels.add(ws);
  console.log("[bridge] Web panel connected 🌐");
  ws.on("message", (raw) => {
    let msg;
    try { msg = JSON.parse(raw); } catch { return; }
    if (!game) {
      panelError(ws, "Minecraft not connected — in game chat run: /connect ws://localhost:" + GAME_PORT);
      return;
    }
    try { handlePanelCommand(ws, msg); } catch (e) { panelError(ws, String(e)); }
  });
  ws.on("close", () => {
    panels.delete(ws);
    // Last panel gone while the camera is detached → put the player back so
    // nobody is left stuck in a floating camera with frozen controls.
    if (panels.size === 0 && state.mode !== "off" && game) {
      console.log("[bridge] last panel left — restoring player view/input");
      setModeOff();
    }
  });
});

// Ctrl+C → restore the player before exiting.
process.on("SIGINT", () => {
  console.log("\n[bridge] shutting down — restoring player view/input");
  if (game) {
    setModeOff();
    setTimeout(() => process.exit(0), 400);
  } else {
    process.exit(0);
  }
});

console.log(`
SpecCam Bedrock Bridge
──────────────────────
Panel:  http://localhost:${PANEL_PORT}   (also works from the GitHub Pages site)
Game:   in a world with cheats ON ("Require Encrypted Websockets" OFF in
        Settings → General), run:   /connect ws://localhost:${GAME_PORT}

Waiting for connections…
`);

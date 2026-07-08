#!/usr/bin/env node
/*
 * SpecCam Bedrock Bridge
 *
 * Bedrock scripts can't open sockets, but the game itself can dial OUT to a
 * WebSocket server via the in-game `/connect` command. This bridge sits in the
 * middle:
 *
 *   web panel (ws://127.0.0.1:8777)  ←→  bridge  ←→  Minecraft (/connect ws://localhost:19131)
 *
 * The panel speaks SpecCam's JSON protocol (same as the Java mod), and the
 * bridge translates it into Bedrock `/camera` commands.
 *
 * Usage:
 *   npm install && npm start
 *   In Minecraft (world with cheats ON):  /connect ws://localhost:19131
 *   In the panel: keep port 8777, press Connect.
 */
"use strict";

const { WebSocketServer } = require("ws");
const crypto = require("crypto");

const GAME_PORT = 19131;
const PANEL_PORT = 8777;

// ---------------------------------------------------------------------------
// Shared state (mirrors the Java mod's StateSerializer shape)
// ---------------------------------------------------------------------------

const state = {
  mode: "off",
  camera: { x: 0, y: 100, z: 0, yaw: 0, pitch: 0, speed: 12, fov: 70 },
  player: null, // {x,y,z,yaw}
  path: { keyframes: [], duration: 0, playing: false },
  easing: "ease_in_out",
};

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
let posePushTimer = null;

// ---------------------------------------------------------------------------
// Game side — Minecraft connects to us via /connect
// ---------------------------------------------------------------------------

let game = null;
const pending = new Map(); // requestId → callback

function runCommand(commandLine, cb) {
  if (!game || game.readyState !== 1) return cb && cb(null);
  const requestId = crypto.randomUUID();
  if (cb) pending.set(requestId, cb);
  game.send(
    JSON.stringify({
      header: { version: 1, requestId, messagePurpose: "commandRequest", messageType: "commandRequest" },
      body: { version: 1, commandLine, origin: { type: "player" } },
    })
  );
}

function queryPlayer(cb) {
  runCommand("querytarget @s", (body) => {
    try {
      const d = JSON.parse(body.details)[0];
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

const gameServer = new WebSocketServer({ port: GAME_PORT });
gameServer.on("connection", (ws) => {
  console.log("[bridge] Minecraft connected 🎮");
  game = ws;
  queryPlayer(() => broadcastState());
  runCommand('tellraw @s {"rawtext":[{"text":"§b[SpecCam]§r Bridge connected — open the web panel and press Connect."}]}');

  ws.on("message", (raw) => {
    let msg;
    try { msg = JSON.parse(raw); } catch { return; }
    if (msg.header?.messagePurpose === "commandResponse") {
      const cb = pending.get(msg.header.requestId);
      if (cb) {
        pending.delete(msg.header.requestId);
        cb(msg.body);
      }
    }
  });
  ws.on("close", () => {
    if (game === ws) game = null;
    console.log("[bridge] Minecraft disconnected");
    stopEverything();
    broadcastState();
  });
});

// Keep the player position fresh for the panel's "TP to player" button.
setInterval(() => { if (game) queryPlayer(() => broadcastState()); }, 1000);

// ---------------------------------------------------------------------------
// Panel side — same port + protocol as the Java mod
// ---------------------------------------------------------------------------

const panels = new Set();
const panelServer = new WebSocketServer({ port: PANEL_PORT });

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
  });
}

function broadcastState() {
  const msg = stateMessage();
  for (const p of panels) if (p.readyState === 1) p.send(msg);
}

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
}

function setModeFree() {
  stopEverything();
  state.mode = "free";
  if (state.player && state.camera.y === 100 && state.camera.x === 0) {
    // First use: start the camera at the player's head.
    state.camera.x = state.player.x;
    state.camera.y = state.player.y + 2;
    state.camera.z = state.player.z;
    state.camera.yaw = state.player.yaw;
    state.camera.pitch = 0;
  }
  pushCamera(0.3, "in_out_sine");
}

function startOrbit({ radius = 8, height = 3, degreesPerSecond = 20 }) {
  stopEverything();
  state.mode = "orbit";
  let angle = 0;
  const tickMs = 100;
  modeTimer = setInterval(() => {
    const center = state.player;
    if (!center) return;
    angle += (degreesPerSecond * tickMs) / 1000;
    const rad = (angle * Math.PI) / 180;
    state.camera.x = center.x + radius * Math.cos(rad);
    state.camera.y = center.y + 1.62 + height;
    state.camera.z = center.z + radius * Math.sin(rad);
    pushCamera(tickMs / 1000 + 0.05, "linear", { x: center.x, y: center.y + 1.62, z: center.z });
    broadcastState();
  }, tickMs);
}

function startFollow({ distance = 6, height = 2, smoothing = 0.15 }) {
  stopEverything();
  state.mode = "follow";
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
  const rate = speed > 0 ? speed : 1;

  // Snap to the first keyframe, then ease through the rest on schedule.
  const k0 = kfs[0];
  Object.assign(state.camera, { x: k0.x, y: k0.y, z: k0.z, yaw: k0.yaw, pitch: k0.pitch });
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
      else if (msg.mode === "free") setModeFree();
      else if (msg.mode === "orbit") startOrbit({});
      else if (msg.mode === "follow") startFollow({});
      break;
    case "setpose":
      if (state.mode === "off") state.mode = "free";
      if (Number.isFinite(msg.x)) c.x = msg.x;
      if (Number.isFinite(msg.y)) c.y = msg.y;
      if (Number.isFinite(msg.z)) c.z = msg.z;
      if (Number.isFinite(msg.yaw)) c.yaw = msg.yaw;
      if (Number.isFinite(msg.pitch)) c.pitch = msg.pitch;
      pushCamera(0.25, "in_out_sine");
      break;
    case "nudge":
      if (state.mode === "off") state.mode = "free";
      c.x += msg.dx || 0;
      c.y += msg.dy || 0;
      c.z += msg.dz || 0;
      pushCamera(0.2, "out_quad");
      break;
    case "look":
      if (state.mode === "off") state.mode = "free";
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
      panelError(ws, "Hi-res capture isn't possible on Bedrock — screen-record with Win+G instead.");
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
  ws.on("close", () => panels.delete(ws));
});

console.log(`
SpecCam Bedrock Bridge
──────────────────────
1. In Minecraft (world with cheats ON, "Require Encrypted Websockets" OFF in
   Settings → General), run:   /connect ws://localhost:${GAME_PORT}
2. Open the panel (https://chezburgar.github.io/Minecraftspec/), port ${PANEL_PORT}, Connect.

Waiting for connections…  panel: ws://127.0.0.1:${PANEL_PORT}   game: ws://localhost:${GAME_PORT}
`);

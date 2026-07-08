/* SpecCam control panel — talks to the mod's local WebSocket server. */
"use strict";

const $ = (id) => document.getElementById(id);

let ws = null;
let state = null;

// ---------------------------------------------------------------------------
// Connection
// ---------------------------------------------------------------------------

function setConnStatus(kind, text) {
  const el = $("connStatus");
  el.className = "status status-" + kind;
  el.textContent = text;
}

function connect() {
  if (ws) {
    ws.onclose = null;
    ws.close();
    ws = null;
    setConnStatus("off", "Disconnected");
    $("connectBtn").textContent = "Connect";
    return;
  }
  const port = parseInt($("port").value, 10) || 8777;
  setConnStatus("wait", "Connecting…");
  ws = new WebSocket(`ws://127.0.0.1:${port}`);

  ws.onopen = () => {
    setConnStatus("on", "Connected");
    $("connectBtn").textContent = "Disconnect";
    send({ cmd: "status" });
    toast("Connected to Minecraft", "okay");
  };
  ws.onclose = () => {
    ws = null;
    setConnStatus("off", "Disconnected");
    $("connectBtn").textContent = "Connect";
  };
  ws.onerror = () => {
    toast("Connection failed — is Minecraft running with SpecCam?", "error");
  };
  ws.onmessage = (event) => {
    let msg;
    try { msg = JSON.parse(event.data); } catch { return; }
    if (msg.event === "state") {
      state = msg;
      if (msg.backend === "bedrock-bridge") {
        setConnStatus("on", msg.gameConnected ? "Connected — Bedrock" : "Bridge only — run /connect in game");
      }
      renderState();
    } else if (msg.event === "error") {
      toast(msg.message, "error");
    }
  };
}

function send(obj) {
  if (!ws || ws.readyState !== WebSocket.OPEN) {
    toast("Not connected — press Connect first", "error");
    return false;
  }
  ws.send(JSON.stringify(obj));
  return true;
}

// ---------------------------------------------------------------------------
// State rendering
// ---------------------------------------------------------------------------

const fmt = (n, digits = 1) => (typeof n === "number" ? n.toFixed(digits) : "—");

function renderState() {
  if (!state) return;
  const cam = state.camera || {};
  $("poseX").textContent = fmt(cam.x);
  $("poseY").textContent = fmt(cam.y);
  $("poseZ").textContent = fmt(cam.z);
  $("poseYaw").textContent = fmt(cam.yaw) + "°";
  $("posePitch").textContent = fmt(cam.pitch) + "°";
  $("poseMode").textContent = (state.mode || "off").toUpperCase();

  document.querySelectorAll(".mode-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.mode === state.mode);
  });

  if (document.activeElement !== $("speed")) {
    $("speed").value = cam.speed ?? 12;
    $("speedVal").textContent = fmt(cam.speed, 0);
  }
  if (cam.fov > 0 && document.activeElement !== $("fov")) {
    $("fov").value = cam.fov;
    $("fovVal").textContent = fmt(cam.fov, 0) + "°";
  }

  renderKeyframes();
  renderCosmetics();
}

function renderKeyframes() {
  const path = state.path || { keyframes: [] };
  const list = $("kfList");
  $("kfCount").textContent = path.keyframes.length;
  $("pathDuration").textContent = fmt(path.duration, 1);
  $("playPathBtn").textContent = path.playing ? "▶ Playing…" : "▶ Play path";

  if (!path.keyframes.length) {
    list.innerHTML = '<div class="kf-empty">No keyframes yet — fly the camera somewhere and press "Add keyframe".</div>';
    return;
  }

  list.innerHTML = "";
  path.keyframes.forEach((kf, i) => {
    const row = document.createElement("div");
    row.className = "kf-item";
    row.innerHTML = `
      <span class="kf-index">${i + 1}</span>
      <span class="kf-coords">${fmt(kf.x)}, ${fmt(kf.y)}, ${fmt(kf.z)} · yaw ${fmt(kf.yaw, 0)}° pitch ${fmt(kf.pitch, 0)}°</span>
      <label>t(s) <input type="number" step="0.5" min="0" value="${kf.time}" data-field="time"></label>
      <label>FOV <input type="number" step="1" min="10" max="150" value="${Math.round(kf.fov)}" data-field="fov"></label>
      <span class="spacer"></span>
      <button data-act="goto" title="Move camera to this keyframe">👁 View</button>
      <button data-act="update" title="Replace with current camera position">⟳ Re-shoot</button>
      <button data-act="remove" class="danger" title="Delete keyframe">✕</button>`;

    row.querySelectorAll("input").forEach((input) => {
      input.addEventListener("change", () => {
        send({ cmd: "updatekeyframe", index: i, [input.dataset.field]: parseFloat(input.value) });
      });
    });
    row.querySelector('[data-act="goto"]').addEventListener("click", () => {
      send({ cmd: "setpose", x: kf.x, y: kf.y, z: kf.z, yaw: kf.yaw, pitch: kf.pitch });
    });
    row.querySelector('[data-act="update"]').addEventListener("click", () => {
      const cam = state.camera;
      send({ cmd: "updatekeyframe", index: i, x: cam.x, y: cam.y, z: cam.z, yaw: cam.yaw, pitch: cam.pitch });
    });
    row.querySelector('[data-act="remove"]').addEventListener("click", () => {
      send({ cmd: "removekeyframe", index: i });
    });
    list.appendChild(row);
  });
}

function renderCosmetics() {
  const cos = state.cosmetics;
  if (!cos) return;
  document.querySelectorAll(".style-btn").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.style === cos.style);
  });
  const setIfIdle = (id, value, label, suffix = "") => {
    const el = $(id);
    if (document.activeElement !== el) {
      el.value = value;
      if (label) $(label).textContent = Math.round(value) + suffix;
    }
  };
  setIfIdle("vignette", (cos.vignette ?? 0) * 100, "vignetteVal");
  setIfIdle("letterbox", (cos.letterbox ?? 0) * 100, "letterboxVal");
  setIfIdle("tintStrength", (cos.tintStrength ?? 0) * 100, "tintStrengthVal");
  if (cos.tint && document.activeElement !== $("tintColor")) $("tintColor").value = cos.tint.toLowerCase();
  $("ruleOfThirds").checked = !!cos.ruleOfThirds;
  $("recIndicator").checked = !!cos.recIndicator;
}

// ---------------------------------------------------------------------------
// Toast
// ---------------------------------------------------------------------------

let toastTimer = null;
function toast(text, kind) {
  const el = $("toast");
  el.textContent = text;
  el.className = "toast show " + (kind || "");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (el.className = "toast"), 3500);
}

// ---------------------------------------------------------------------------
// Wiring
// ---------------------------------------------------------------------------

document.addEventListener("DOMContentLoaded", () => {
  $("connectBtn").addEventListener("click", connect);

  // Live preview — mirrors the Minecraft window into the page via screen share.
  let previewStream = null;
  $("previewBtn").addEventListener("click", async () => {
    if (previewStream) {
      previewStream.getTracks().forEach((t) => t.stop());
      return; // 'ended' handler resets the UI
    }
    try {
      previewStream = await navigator.mediaDevices.getDisplayMedia({
        video: { frameRate: 30 },
        audio: false,
      });
    } catch {
      toast("Preview cancelled — pick the Minecraft window to see the game here", "error");
      return;
    }
    $("previewVideo").srcObject = previewStream;
    $("previewOverlay").classList.add("hidden");
    $("previewBtn").textContent = "🖥 Stop preview";
    previewStream.getVideoTracks()[0].addEventListener("ended", () => {
      previewStream = null;
      $("previewVideo").srcObject = null;
      $("previewOverlay").classList.remove("hidden");
      $("previewBtn").textContent = "🖥 Show game view";
    });
  });

  // Tabs
  document.querySelectorAll(".tab").forEach((tab) => {
    tab.addEventListener("click", () => {
      document.querySelectorAll(".tab").forEach((t) => t.classList.remove("active"));
      document.querySelectorAll(".tab-panel").forEach((p) => p.classList.remove("active"));
      tab.classList.add("active");
      $("tab-" + tab.dataset.tab).classList.add("active");
    });
  });

  // Modes
  document.querySelectorAll(".mode-btn").forEach((btn) => {
    btn.addEventListener("click", () => send({ cmd: "setmode", mode: btn.dataset.mode }));
  });

  // Teleport
  $("tpBtn").addEventListener("click", () => {
    send({
      cmd: "setpose",
      x: parseFloat($("tpX").value),
      y: parseFloat($("tpY").value),
      z: parseFloat($("tpZ").value),
    });
  });
  $("tpToPlayerBtn").addEventListener("click", () => {
    if (state && state.player) {
      send({ cmd: "setpose", x: state.player.x, y: state.player.y + 2, z: state.player.z });
    }
  });

  // Nudge pad — moves relative to where the camera looks (yaw only).
  const step = () => parseFloat($("stepSize").value);
  const nudges = {
    fwd: () => {
      const rad = ((state?.camera?.yaw ?? 0) * Math.PI) / 180;
      return { dx: -Math.sin(rad) * step(), dy: 0, dz: Math.cos(rad) * step() };
    },
    back: () => {
      const rad = ((state?.camera?.yaw ?? 0) * Math.PI) / 180;
      return { dx: Math.sin(rad) * step(), dy: 0, dz: -Math.cos(rad) * step() };
    },
    left: () => {
      const rad = ((state?.camera?.yaw ?? 0) * Math.PI) / 180;
      return { dx: -Math.cos(rad) * step(), dy: 0, dz: -Math.sin(rad) * step() };
    },
    right: () => {
      const rad = ((state?.camera?.yaw ?? 0) * Math.PI) / 180;
      return { dx: Math.cos(rad) * step(), dy: 0, dz: Math.sin(rad) * step() };
    },
    up: () => ({ dx: 0, dy: step(), dz: 0 }),
    down: () => ({ dx: 0, dy: -step(), dz: 0 }),
  };
  document.querySelectorAll("[data-nudge]").forEach((btn) => {
    btn.addEventListener("click", () => send({ cmd: "nudge", ...nudges[btn.dataset.nudge]() }));
  });

  const looks = {
    left: { dx: -100, dy: 0 },
    right: { dx: 100, dy: 0 },
    up: { dx: 0, dy: -67 },
    down: { dx: 0, dy: 67 },
  };
  document.querySelectorAll("[data-look]").forEach((btn) => {
    btn.addEventListener("click", () => send({ cmd: "look", ...looks[btn.dataset.look] }));
  });

  $("stepSize").addEventListener("input", () => ($("stepVal").textContent = $("stepSize").value));

  // Speed / FOV
  $("speed").addEventListener("input", () => ($("speedVal").textContent = $("speed").value));
  $("speed").addEventListener("change", () => send({ cmd: "setspeed", speed: parseFloat($("speed").value) }));
  $("fov").addEventListener("input", () => ($("fovVal").textContent = $("fov").value + "°"));
  $("fov").addEventListener("change", () => send({ cmd: "setfov", fov: parseFloat($("fov").value) }));
  $("fovReset").addEventListener("click", () => {
    send({ cmd: "setfov", fov: -1 });
    $("fovVal").textContent = "default";
  });

  // Orbit / follow
  const sliderLabel = (id, labelId, suffix = "") => {
    $(id).addEventListener("input", () => ($(labelId).textContent = $(id).value + suffix));
  };
  sliderLabel("orbitRadius", "orbitRadiusVal");
  sliderLabel("orbitHeight", "orbitHeightVal");
  sliderLabel("orbitSpeed", "orbitSpeedVal");
  sliderLabel("followDist", "followDistVal");
  sliderLabel("followHeight", "followHeightVal");
  sliderLabel("followSmooth", "followSmoothVal");

  $("orbitApply").addEventListener("click", () => {
    send({
      cmd: "orbit",
      aroundPlayer: true,
      radius: parseFloat($("orbitRadius").value),
      height: parseFloat($("orbitHeight").value),
      degreesPerSecond: parseFloat($("orbitSpeed").value),
    });
  });
  $("followApply").addEventListener("click", () => {
    send({
      cmd: "follow",
      distance: parseFloat($("followDist").value),
      height: parseFloat($("followHeight").value),
      smoothing: parseFloat($("followSmooth").value),
    });
  });

  // Path
  $("addKfBtn").addEventListener("click", () => send({ cmd: "addkeyframe" }));
  $("clearPathBtn").addEventListener("click", () => {
    if (confirm("Remove all keyframes?")) send({ cmd: "clearpath" });
  });
  $("pathSpeed").addEventListener("input", () =>
    ($("pathSpeedVal").textContent = parseFloat($("pathSpeed").value).toFixed(1)));
  $("easing").addEventListener("change", () => send({ cmd: "seteasing", easing: $("easing").value }));
  $("playPathBtn").addEventListener("click", () =>
    send({ cmd: "playpath", loop: $("pathLoop").checked, speed: parseFloat($("pathSpeed").value) }));
  $("stopPathBtn").addEventListener("click", () => send({ cmd: "stoppath" }));

  $("exportPathBtn").addEventListener("click", () => {
    if (!state || !state.path) return toast("Nothing to export", "error");
    const blob = new Blob([JSON.stringify({ keyframes: state.path.keyframes }, null, 2)], { type: "application/json" });
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob);
    a.download = "speccam-path.json";
    a.click();
    URL.revokeObjectURL(a.href);
  });
  $("importPathBtn").addEventListener("click", () => $("importFile").click());
  $("importFile").addEventListener("change", async () => {
    const file = $("importFile").files[0];
    if (!file) return;
    try {
      const data = JSON.parse(await file.text());
      send({ cmd: "loadpath", keyframes: data.keyframes || data });
      toast("Path imported", "okay");
    } catch {
      toast("Invalid path file", "error");
    }
    $("importFile").value = "";
  });

  // Capture
  document.querySelectorAll(".res-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll(".res-btn").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      $("capW").value = btn.dataset.w;
      $("capH").value = btn.dataset.h;
    });
  });
  $("captureBtn").addEventListener("click", () => {
    if (send({ cmd: "capture", width: parseInt($("capW").value, 10), height: parseInt($("capH").value, 10) })) {
      toast("Capture requested — check screenshots/speccam/", "okay");
    }
  });

  // Cosmetics
  document.querySelectorAll(".style-btn").forEach((btn) => {
    btn.addEventListener("click", () => send({ cmd: "cosmetics", style: btn.dataset.style }));
  });
  $("vignette").addEventListener("input", () => ($("vignetteVal").textContent = $("vignette").value));
  $("vignette").addEventListener("change", () =>
    send({ cmd: "cosmetics", vignette: parseFloat($("vignette").value) / 100 }));
  $("letterbox").addEventListener("input", () => ($("letterboxVal").textContent = $("letterbox").value));
  $("letterbox").addEventListener("change", () =>
    send({ cmd: "cosmetics", letterbox: parseFloat($("letterbox").value) / 100 }));
  const sendTint = () =>
    send({ cmd: "cosmetics", tint: $("tintColor").value, tintStrength: parseFloat($("tintStrength").value) / 100 });
  $("tintStrength").addEventListener("input", () => ($("tintStrengthVal").textContent = $("tintStrength").value));
  $("tintStrength").addEventListener("change", sendTint);
  $("tintColor").addEventListener("change", sendTint);
  $("ruleOfThirds").addEventListener("change", () =>
    send({ cmd: "cosmetics", ruleOfThirds: $("ruleOfThirds").checked }));
  $("recIndicator").addEventListener("change", () =>
    send({ cmd: "cosmetics", recIndicator: $("recIndicator").checked }));
});

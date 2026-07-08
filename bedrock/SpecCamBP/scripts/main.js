// SpecCam for Bedrock — spectator camera add-on
// Slash commands (autocomplete in chat):
//   /speccam:help                       show all commands
//   /speccam:cam on|off|fade            tripod cam at your view / return / black fade
//   /speccam:kf add|list|clear|remove [n]   manage keyframes
//   /speccam:play [secondsPerSegment] [ease]  fly the camera through keyframes
//   /speccam:orbit [radius] [secondsPerRev] [height]  circle your position
//   /speccam:stop                       stop playback/orbit, camera back to player

import {
  world,
  system,
  Player,
  EasingType,
  CommandPermissionLevel,
  CustomCommandParamType,
  CustomCommandStatus,
} from "@minecraft/server";
import * as mc from "@minecraft/server";

// ---------- per-player session state ----------

const sessions = new Map();

function session(player) {
  let s = sessions.get(player.id);
  if (!s) {
    s = { keyframes: [], timeouts: [], orbitInterval: undefined, active: false };
    sessions.set(player.id, s);
  }
  return s;
}

function msg(player, text) {
  player.sendMessage(`§b[SpecCam]§r ${text}`);
}

function viewPose(player) {
  const head = player.getHeadLocation();
  const rot = player.getRotation();
  return {
    loc: { x: head.x, y: head.y, z: head.z },
    rot: { x: rot.x, y: rot.y },
  };
}

// Accepts "InOutSine", "in_out_sine", "inoutsine" — returns an EasingType value.
const EASE_LOOKUP = new Map(
  Object.keys(EasingType).map((k) => [k.toLowerCase(), EasingType[k]])
);
function resolveEase(name, fallback) {
  if (!name) return fallback;
  return EASE_LOOKUP.get(String(name).replace(/_/g, "").toLowerCase()) ?? fallback;
}

// Freeze/unfreeze the player's own controls while the camera is detached, so
// WASD/mouse don't drag the invisible player around mid-shot.
function setInput(player, enabled) {
  try {
    const ip = player.inputPermissions;
    if (!ip) return;
    const cat = mc.InputPermissionCategory;
    if (cat && typeof ip.setPermissionCategoryEnabled === "function") {
      ip.setPermissionCategoryEnabled(cat.Movement, enabled);
      ip.setPermissionCategoryEnabled(cat.Camera, enabled);
    } else {
      ip.movementEnabled = enabled;
      ip.cameraEnabled = enabled;
    }
  } catch {
    // older game build without input permissions — camera still works
  }
}

// ---------- camera actions ----------

function stopAll(player, announce) {
  const s = session(player);
  for (const id of s.timeouts) system.clearRun(id);
  s.timeouts = [];
  if (s.orbitInterval !== undefined) {
    system.clearRun(s.orbitInterval);
    s.orbitInterval = undefined;
  }
  if (s.active) {
    player.camera.clearCamera();
    setInput(player, true);
    s.active = false;
    if (announce) msg(player, "Camera returned to player — controls restored.");
  }
}

function camOn(player) {
  const s = session(player);
  stopAll(player, false);
  const pose = viewPose(player);
  player.camera.setCamera("minecraft:free", { location: pose.loc, rotation: pose.rot });
  s.active = true;
  msg(player, "Tripod cam locked here — §7/speccam:cam off§r to return. (Your controls still work in tripod mode.)");
}

function fade(player) {
  player.camera.fade({
    fadeTime: { fadeInTime: 0.3, holdTime: 0.4, fadeOutTime: 0.3 },
  });
}

function addKeyframe(player) {
  const s = session(player);
  s.keyframes.push(viewPose(player));
  const p = player.location;
  msg(player, `Keyframe §e#${s.keyframes.length}§r saved at §7${p.x.toFixed(1)}, ${p.y.toFixed(1)}, ${p.z.toFixed(1)}§r.`);
}

function listKeyframes(player) {
  const s = session(player);
  if (s.keyframes.length === 0) {
    msg(player, "No keyframes yet. Fly somewhere and run §7/speccam:kf add§r.");
    return;
  }
  s.keyframes.forEach((k, i) => {
    msg(player, `§e#${i + 1}§r  ${k.loc.x.toFixed(1)}, ${k.loc.y.toFixed(1)}, ${k.loc.z.toFixed(1)}  §7yaw ${k.rot.y.toFixed(0)}° pitch ${k.rot.x.toFixed(0)}°`);
  });
}

function removeKeyframe(player, n) {
  const s = session(player);
  if (!Number.isInteger(n) || n < 1 || n > s.keyframes.length) {
    msg(player, `Usage: §7/speccam:kf remove <1-${s.keyframes.length || "?"}>`);
    return;
  }
  s.keyframes.splice(n - 1, 1);
  msg(player, `Removed keyframe #${n}. ${s.keyframes.length} left.`);
}

function playPath(player, secondsPerSegment, easeName) {
  const s = session(player);
  if (s.keyframes.length < 2) {
    msg(player, "Need at least 2 keyframes. Use §7/speccam:kf add§r while flying between shots.");
    return;
  }
  const perSeg = Number.isFinite(secondsPerSegment) && secondsPerSegment > 0 ? secondsPerSegment : 3;
  const easeType = resolveEase(easeName, EasingType.InOutSine);

  stopAll(player, false);
  s.active = true;
  setInput(player, false);

  // Snap to the first keyframe, then ease through the rest.
  const first = s.keyframes[0];
  player.camera.setCamera("minecraft:free", { location: first.loc, rotation: first.rot });
  msg(player, `Playing path: ${s.keyframes.length} keyframes, ${perSeg}s per segment. §7/speccam:stop§r to cancel.`);

  for (let i = 1; i < s.keyframes.length; i++) {
    const kf = s.keyframes[i];
    const delayTicks = Math.round((i - 1) * perSeg * 20) + 1;
    const id = system.runTimeout(() => {
      player.camera.setCamera("minecraft:free", {
        location: kf.loc,
        rotation: kf.rot,
        easeOptions: { easeTime: perSeg, easeType },
      });
    }, delayTicks);
    s.timeouts.push(id);
  }

  const totalTicks = Math.round((s.keyframes.length - 1) * perSeg * 20) + 10;
  s.timeouts.push(
    system.runTimeout(() => {
      msg(player, "Path finished. §7/speccam:stop§r to return, or §7/speccam:play§r to run it again.");
    }, totalTicks)
  );
}

function orbit(player, radius, secondsPerRev, height) {
  const s = session(player);
  const r = Number.isFinite(radius) && radius > 0.5 ? radius : 8;
  const period = Number.isFinite(secondsPerRev) && secondsPerRev > 0.5 ? secondsPerRev : 12;
  const h = Number.isFinite(height) ? height : 2;

  stopAll(player, false);
  s.active = true;
  setInput(player, false);

  const center = player.getHeadLocation();
  let angle = 0;
  const stepTicks = 2;
  const step = ((2 * Math.PI) / (period * 20)) * stepTicks;

  msg(player, `Orbiting: radius ${r}, ${period}s per revolution. §7/speccam:stop§r to end.`);

  s.orbitInterval = system.runInterval(() => {
    angle += step;
    const loc = {
      x: center.x + r * Math.cos(angle),
      y: center.y + h,
      z: center.z + r * Math.sin(angle),
    };
    player.camera.setCamera("minecraft:free", {
      location: loc,
      facingLocation: center,
      easeOptions: { easeTime: stepTicks / 20, easeType: EasingType.Linear },
    });
  }, stepTicks);
}

const HELP = [
  "§e/speccam:cam on§r — lock a tripod cam at your view; §e/speccam:cam off§r — return",
  "§e/speccam:kf add§r — save a keyframe (also: list, remove, clear)",
  "§e/speccam:play [sec] [ease]§r — fly through keyframes (default 3s, InOutSine)",
  "§e/speccam:orbit [radius] [secPerRev] [height]§r — circle your position",
  "§e/speccam:stop§r — stop everything | §e/speccam:cam fade§r — black fade",
  "§7Tip: use spectator or creative flight to line up shots before adding keyframes.",
];

// ---------- command registration ----------

function playerFrom(origin) {
  const e = origin.sourceEntity;
  return e instanceof Player ? e : undefined;
}

// Command callbacks run in read-only mode; defer all camera work.
function deferred(fn) {
  return (origin, ...args) => {
    const player = playerFrom(origin);
    if (!player) return { status: CustomCommandStatus.Failure, message: "SpecCam commands must be run by a player." };
    system.run(() => fn(player, ...args));
    return { status: CustomCommandStatus.Success };
  };
}

system.beforeEvents.startup.subscribe((init) => {
  const reg = init.customCommandRegistry;

  reg.registerEnum("speccam:cammode", ["on", "off", "fade"]);
  reg.registerEnum("speccam:kfaction", ["add", "list", "clear", "remove"]);
  reg.registerEnum("speccam:ease", Object.keys(EasingType));

  reg.registerCommand(
    {
      name: "speccam:help",
      description: "Show SpecCam camera commands",
      permissionLevel: CommandPermissionLevel.Any,
    },
    deferred((player) => HELP.forEach((l) => msg(player, l)))
  );

  reg.registerCommand(
    {
      name: "speccam:cam",
      description: "Tripod camera: on, off, or fade",
      permissionLevel: CommandPermissionLevel.Any,
      mandatoryParameters: [{ name: "speccam:cammode", type: CustomCommandParamType.Enum }],
    },
    deferred((player, mode) => {
      if (mode === "on") camOn(player);
      else if (mode === "off") stopAll(player, true);
      else if (mode === "fade") fade(player);
    })
  );

  reg.registerCommand(
    {
      name: "speccam:kf",
      description: "Manage camera keyframes",
      permissionLevel: CommandPermissionLevel.Any,
      mandatoryParameters: [{ name: "speccam:kfaction", type: CustomCommandParamType.Enum }],
      optionalParameters: [{ name: "index", type: CustomCommandParamType.Integer }],
    },
    deferred((player, action, index) => {
      if (action === "add") addKeyframe(player);
      else if (action === "list") listKeyframes(player);
      else if (action === "clear") { session(player).keyframes = []; msg(player, "All keyframes cleared."); }
      else if (action === "remove") removeKeyframe(player, index);
    })
  );

  reg.registerCommand(
    {
      name: "speccam:play",
      description: "Play the camera through your keyframes",
      permissionLevel: CommandPermissionLevel.Any,
      optionalParameters: [
        { name: "secondsPerSegment", type: CustomCommandParamType.Float },
        { name: "speccam:ease", type: CustomCommandParamType.Enum },
      ],
    },
    deferred((player, seconds, ease) => playPath(player, seconds, ease))
  );

  reg.registerCommand(
    {
      name: "speccam:orbit",
      description: "Orbit the camera around your position",
      permissionLevel: CommandPermissionLevel.Any,
      optionalParameters: [
        { name: "radius", type: CustomCommandParamType.Float },
        { name: "secondsPerRev", type: CustomCommandParamType.Float },
        { name: "height", type: CustomCommandParamType.Float },
      ],
    },
    deferred((player, radius, secondsPerRev, height) => orbit(player, radius, secondsPerRev, height))
  );

  reg.registerCommand(
    {
      name: "speccam:stop",
      description: "Stop SpecCam playback and return the camera",
      permissionLevel: CommandPermissionLevel.Any,
    },
    deferred((player) => stopAll(player, true))
  );
});

world.afterEvents.playerSpawn.subscribe((ev) => {
  if (!ev.initialSpawn) return;
  system.runTimeout(() => {
    msg(ev.player, "SpecCam loaded! Run §e/speccam:help§r for camera commands.");
  }, 40);
});

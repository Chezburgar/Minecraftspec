# SpecCam for Bedrock 🎥

A Bedrock Edition **Add-On** (behavior pack) that brings SpecCam's spectator camera to
Minecraft Bedrock using the official stable Script API — **no Beta APIs experiment needed**.

> Bedrock can't load Java/Fabric mods, so this is a native re-implementation built on
> Bedrock's Camera API. Same ideas — tripod cam, keyframed cinematic paths with easing,
> orbit shots — driven by proper `/speccam:` slash commands with autocomplete.

**Requires Minecraft Bedrock 1.21.80 or newer** (Windows, mobile, console via Realms/host).

## Install

1. Grab `SpecCam.mcpack` from this folder (or build it: zip the contents of `SpecCamBP/`
   and rename the extension to `.mcpack`).
2. Double-click / open the `.mcpack` — Minecraft imports it automatically.
3. In your world settings → **Behavior Packs → Available**, activate **SpecCam for Bedrock**.

> ⚠️ Like every behavior pack, this disables achievements in that world.

## Commands

Type `/` in chat — the `speccam:` commands autocomplete.

| Command | What it does |
| ------- | ------------ |
| `/speccam:help` | List all commands in chat |
| `/speccam:cam on` | Lock a tripod cam at your current view — walk away and film yourself |
| `/speccam:cam off` | Return the camera to your player |
| `/speccam:cam fade` | Quick black fade (nice for cuts) |
| `/speccam:kf add` | Save a keyframe at your current view |
| `/speccam:kf list` / `remove <n>` / `clear` | Manage keyframes |
| `/speccam:play [secPerSegment] [ease]` | Fly the camera through your keyframes (default 3s, InOutSine) |
| `/speccam:orbit [radius] [secPerRev] [height]` | Circle the camera around where you stand |
| `/speccam:stop` | Stop playback/orbit and free the camera |

Easing options autocomplete too: `Linear`, `InOutSine`, `InOutCubic`, `OutBack`, `Spring`,
and every other `EasingType` the game supports.

## Making a cinematic (Bedrock)

1. Use creative flight or spectator mode to line up your opening shot.
2. `/speccam:kf add` — then fly to the next shot and repeat.
3. `/speccam:play 4 InOutCubic` — the camera glides through your keyframes while your
   player stays put.
4. Screen-record (Xbox Game Bar `Win+G` on Windows) for video.

## Java vs Bedrock feature map

| Feature | Java (Fabric mod) | Bedrock (this add-on) |
| ------- | ---------------- | --------------------- |
| Free camera | ✅ WASD free-fly | ✅ tripod cam + use spectator/creative flight to position |
| Keyframed paths + easing | ✅ Catmull-Rom splines | ✅ eased segments via Camera API |
| Orbit mode | ✅ | ✅ |
| Follow mode | ✅ | — (planned) |
| 4K/8K capture | ✅ | ❌ not possible on Bedrock — screen-record instead |
| Web control panel | ✅ WebSocket | ❌ client scripts can't open sockets; slash commands instead |
| Cosmetic overlays | ✅ | 🔶 use `/camera` fades + video editor |

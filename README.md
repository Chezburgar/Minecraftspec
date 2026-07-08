# SpecCam 🎥

A high-quality **spectator camera mod for Minecraft** — available for **Java Edition** (Fabric, 1.21.1) with a **web control panel**, and for **Bedrock Edition** as a native Add-On.

- **Java Edition** — the Fabric mod described below.
- **Bedrock Edition** — see [`bedrock/`](bedrock/README.md): a behavior pack built on the official Camera Script API with `/speccam:` slash commands (tripod cam, keyframed paths with easing, orbit). Install via [`bedrock/SpecCam.mcpack`](bedrock/SpecCam.mcpack).
- **Web control panel** — live at **https://chezburgar.github.io/Minecraftspec/**. Drives the Java mod directly over a local WebSocket, and drives **Bedrock** too via the [`bedrock-bridge/`](bedrock-bridge/README.md) relay.

- 🕊 **Free camera** — detach from your player and fly anywhere with smooth, weighted movement
- 🎬 **Keyframed cinematic paths** — Catmull-Rom splines with easing, per-keyframe FOV (dolly zooms!), looping, adjustable playback speed
- 🔄 **Orbit mode** — automatic circling shots around the player or any point
- 🎯 **Follow mode** — smoothed chase-cam that tracks the player
- 📸 **4K captures** — render true 3840×2160 (up to 8K) screenshots regardless of your monitor
- ✨ **Equitable cosmetics** — cinematic overlay styles (Cinema, Vintage, Noir, Dream, Action…), vignette, letterbox, color tint, rule-of-thirds grid. **Every cosmetic is free for every player** — no unlocks, no purchases, no randomized rewards
- 🌐 **Web control panel** — a browser UI that drives everything live over a local WebSocket

The mod is fully **client-side** and works in singleplayer and on servers (check server rules before using freecam-style tools).

---

## Installation

1. Install **[Fabric Loader](https://fabricmc.net/use/installer/)** for Minecraft **1.21.1**.
2. Download **[Fabric API](https://modrinth.com/mod/fabric-api)** for 1.21.1.
3. Get the SpecCam jar:
   - from this repository's **CI build artifacts** (GitHub → Actions → latest "Build" run → `speccam-jar`), or
   - build it yourself: `./gradlew build` → jar appears in `build/libs/`.
4. Drop both jars into your `.minecraft/mods` folder and launch the Fabric profile.

## In-game hotkeys

| Key | Action |
| --- | ------ |
| `F6` | Toggle the spectator camera (free-fly) |
| `F7` | Add a keyframe at the camera position |
| `F8` | Play / stop the camera path |
| `F9` | Capture a 4K screenshot |
| `WASD` + `Space`/`Shift` | Fly the camera |
| Sprint key | Speed boost |

All rebindable under **Options → Controls → SpecCam**.

## Web control panel

Open **`web/index.html`** in any browser on the same computer as Minecraft (or serve the `web/` folder — it's a static site that works on GitHub Pages too).

1. Launch Minecraft with SpecCam — the mod starts a control server on `ws://127.0.0.1:8777` (change in `config/speccam.json`).
2. In the panel, keep port `8777` and press **Connect** — the pill turns green.
3. Drive the camera from the **Camera** tab, build cinematics in the **Path Editor**, take stills from **4K Capture**, and style your shot in **Cosmetics**.
4. Full step-by-step help lives in the panel's **Instructions** tab.

> **Security:** the control server binds to `127.0.0.1` only. Nothing outside your computer can reach it.

## Making a cinematic

1. `F6` to detach the camera; fly to your opening shot.
2. `F7` to drop keyframe 1; fly on; `F7` again — repeat.
3. In the Path Editor, tweak each keyframe's time and FOV, pick an easing.
4. Press **Play path** (or `F8`). Capture 4K stills mid-flight, or screen-record for video.

## Building from source

```bash
./gradlew build      # jar lands in build/libs/speccam-<version>.jar
```

Requires JDK 21. CI builds every push via GitHub Actions and uploads the jar as an artifact.

## Protocol (for tinkerers)

The panel speaks JSON over WebSocket, e.g. `{"cmd":"orbit","radius":12,"degreesPerSecond":15}`. See [`CommandRouter`](src/main/java/dev/speccam/server/CommandRouter.java) for the full command set: `status`, `setmode`, `setpose`, `nudge`, `look`, `setspeed`, `setfov`, `addkeyframe`, `updatekeyframe`, `removekeyframe`, `clearpath`, `loadpath`, `seteasing`, `playpath`, `stoppath`, `orbit`, `follow`, `capture`, `cosmetics`, `listcosmetics`. The mod pushes `{"event":"state", ...}` snapshots whenever anything changes.

## License

MIT — see [LICENSE](LICENSE).

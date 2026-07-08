# SpecCam Bedrock Bridge 🌉

Connects the **SpecCam web panel** (https://chezburgar.github.io/Minecraftspec/) to
**Minecraft Bedrock**.

Bedrock add-on scripts can't open network sockets, but the game itself can dial out to a
WebSocket server with the built-in `/connect` command. This small Node app sits in the
middle and translates the panel's JSON protocol into Bedrock `/camera` commands:

```
web panel  ──ws://127.0.0.1:8777──►  bridge  ◄──/connect ws://localhost:19131──  Minecraft
```

## Use (no terminal needed)

1. **Double-click `Start SpecCam Bridge.cmd`** — it installs dependencies on first run,
   starts the bridge, and opens the panel at `http://localhost:8777` automatically.
   (The GitHub Pages panel works too; the local one avoids browser https/ws quirks.)
2. **In Minecraft**, open a world with **cheats/commands enabled**, and make sure
   **Settings → General → Require Encrypted Websockets** is **OFF**. Then in chat:
   ```
   /connect ws://localhost:19131
   ```
   You'll see "[SpecCam] Bridge connected" in chat. (`/connect` must be re-run each
   time you open the world.)
3. In the panel press **Connect** — the pill shows **Connected — Bedrock**.

Requirements: Node.js 18+, Minecraft Bedrock 1.19.50+ (any recent version).

While a camera mode is active the bridge **freezes your player's own controls**
(`/inputpermission`) so your keyboard drives nothing but the camera — pressing **Off**
restores them. If anything is ever stuck: `/camera @s clear` and
`/inputpermission set @s movement enabled` in chat.

Any command the game rejects is shown as a red toast in the panel and logged in the
bridge window — if buttons "do nothing", read those messages (usually: cheats are off).

Now the Camera tab (free cam, nudge pad, teleport), Path Editor (keyframes, easing,
play/loop), Orbit and Follow modes all drive the Bedrock camera live.

## What works vs Java

| Panel feature | Bedrock via bridge |
| ------------- | ------------------ |
| Free cam, teleport, nudge/look pad | ✅ |
| Keyframes, path playback with easing, loop, import/export | ✅ |
| Orbit + follow modes | ✅ |
| FOV control | ❌ (no FOV in Bedrock's `/camera`) |
| 4K capture | ❌ — screen-record (`Win+G`) instead |
| Cosmetic overlays | ❌ Java-only |

## Notes

- The bridge only listens on localhost; nothing outside your PC can reach it.
- Works alongside the [SpecCam behavior pack](../bedrock/README.md) — the pack gives you
  in-game `/speccam:` commands, the bridge gives you the browser UI. Use either or both.
- If `/connect` says unavailable, check that cheats are ON for the world.

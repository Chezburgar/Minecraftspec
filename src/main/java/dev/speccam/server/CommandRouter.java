package dev.speccam.server;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import dev.speccam.SpecCamClient;
import dev.speccam.camera.CameraController;
import dev.speccam.camera.Keyframe;
import dev.speccam.capture.HighResCapture;
import dev.speccam.cosmetics.CosmeticsManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;

/**
 * Translates JSON messages from the web panel into camera actions. Every
 * game-state mutation is dispatched onto the client thread.
 */
public final class CommandRouter {
    private static final Gson GSON = new Gson();

    public void handle(WsConnection connection, String message) {
        JsonObject request;
        try {
            request = GSON.fromJson(message, JsonObject.class);
        } catch (JsonSyntaxException e) {
            connection.sendText(error("invalid JSON"));
            return;
        }
        if (request == null || !request.has("cmd")) {
            connection.sendText(error("missing cmd"));
            return;
        }
        String cmd = request.get("cmd").getAsString().toLowerCase(Locale.ROOT);
        MinecraftClient client = MinecraftClient.getInstance();
        CameraController controller = CameraController.get();
        CosmeticsManager cosmetics = CosmeticsManager.get();

        client.execute(() -> {
            try {
                switch (cmd) {
                    case "status" -> connection.sendText(StateSerializer.stateJson(client));
                    case "setmode" -> {
                        String mode = str(request, "mode", "off").toUpperCase(Locale.ROOT);
                        controller.setMode(client, CameraController.Mode.valueOf(mode));
                        ok(connection, cmd);
                    }
                    case "toggle" -> {
                        controller.toggle(client);
                        ok(connection, cmd);
                    }
                    case "setpose" -> {
                        controller.setPose(
                                dbl(request, "x", controller.x()),
                                dbl(request, "y", controller.y()),
                                dbl(request, "z", controller.z()),
                                request.has("yaw") ? request.get("yaw").getAsFloat() : null,
                                request.has("pitch") ? request.get("pitch").getAsFloat() : null
                        );
                        ok(connection, cmd);
                    }
                    case "nudge" -> {
                        controller.nudge(dbl(request, "dx", 0), dbl(request, "dy", 0), dbl(request, "dz", 0));
                        ok(connection, cmd);
                    }
                    case "look" -> {
                        controller.rotate(dbl(request, "dx", 0), dbl(request, "dy", 0));
                        ok(connection, cmd);
                    }
                    case "setspeed" -> {
                        controller.setSpeed(dbl(request, "speed", controller.speed()));
                        ok(connection, cmd);
                    }
                    case "setfov" -> {
                        controller.setFovOverride(dbl(request, "fov", -1));
                        ok(connection, cmd);
                    }
                    case "addkeyframe" -> {
                        if (request.has("x") || request.has("time")) {
                            Keyframe defaults = new Keyframe(controller.x(), controller.y(), controller.z(),
                                    controller.yaw(), controller.pitch(),
                                    controller.fovOverride() > 0 ? controller.fovOverride() : 70,
                                    controller.path().duration() + 3.0);
                            controller.path().add(Keyframe.fromJson(request, defaults));
                        } else {
                            controller.addKeyframeHere(client);
                        }
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "updatekeyframe" -> {
                        int index = (int) dbl(request, "index", -1);
                        var frames = controller.path().keyframes();
                        if (index >= 0 && index < frames.size()) {
                            controller.path().update(index, Keyframe.fromJson(request, frames.get(index)));
                        }
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "removekeyframe" -> {
                        controller.path().remove((int) dbl(request, "index", -1));
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "clearpath" -> {
                        controller.path().clear();
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "loadpath" -> {
                        if (request.has("keyframes") && request.get("keyframes").isJsonArray()) {
                            controller.path().loadJson(request.getAsJsonArray("keyframes"));
                        }
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "seteasing" -> {
                        controller.path().setEasing(dev.speccam.util.Easing.fromString(str(request, "easing", "ease_in_out")));
                        ok(connection, cmd);
                    }
                    case "playpath" -> {
                        controller.playPath(client, bool(request, "loop", false), dbl(request, "speed", 1.0));
                        ok(connection, cmd);
                    }
                    case "stoppath" -> {
                        controller.stopPath(client);
                        ok(connection, cmd);
                    }
                    case "orbit" -> {
                        boolean aroundPlayer = bool(request, "aroundPlayer", !request.has("x"));
                        Vec3d center = request.has("x")
                                ? new Vec3d(dbl(request, "x", 0), dbl(request, "y", 100), dbl(request, "z", 0))
                                : null;
                        controller.configureOrbit(center, aroundPlayer,
                                dbl(request, "radius", 8), dbl(request, "height", 3),
                                dbl(request, "degreesPerSecond", 20));
                        controller.setMode(client, CameraController.Mode.ORBIT);
                        ok(connection, cmd);
                    }
                    case "follow" -> {
                        controller.configureFollow(
                                dbl(request, "distance", 6), dbl(request, "height", 2.5),
                                dbl(request, "smoothing", 0.12));
                        controller.setMode(client, CameraController.Mode.FOLLOW);
                        ok(connection, cmd);
                    }
                    case "capture" -> {
                        HighResCapture.request(
                                (int) dbl(request, "width", SpecCamClient.config().captureWidth),
                                (int) dbl(request, "height", SpecCamClient.config().captureHeight));
                        ok(connection, cmd);
                    }
                    case "cosmetics" -> {
                        if (request.has("style")) cosmetics.applyStyle(str(request, "style", "clean"));
                        if (request.has("vignette")) cosmetics.setVignette(request.get("vignette").getAsFloat());
                        if (request.has("letterbox")) cosmetics.setLetterbox(request.get("letterbox").getAsFloat());
                        if (request.has("tint")) {
                            int rgb = parseColor(str(request, "tint", "#FFFFFF"));
                            float strength = request.has("tintStrength")
                                    ? request.get("tintStrength").getAsFloat() : 0.15f;
                            cosmetics.setTint(rgb, strength);
                        }
                        if (request.has("ruleOfThirds")) cosmetics.setRuleOfThirds(request.get("ruleOfThirds").getAsBoolean());
                        if (request.has("recIndicator")) cosmetics.setRecIndicator(request.get("recIndicator").getAsBoolean());
                        connection.sendText(StateSerializer.stateJson(client));
                    }
                    case "listcosmetics" -> {
                        JsonObject reply = new JsonObject();
                        reply.addProperty("event", "cosmeticsCatalog");
                        reply.add("styles", CosmeticsManager.catalogJson());
                        reply.addProperty("note", "All cosmetics are free for everyone.");
                        connection.sendText(reply.toString());
                    }
                    default -> connection.sendText(error("unknown cmd: " + cmd));
                }
            } catch (Exception e) {
                connection.sendText(error(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            }
        });
    }

    private static void ok(WsConnection connection, String cmd) {
        JsonObject reply = new JsonObject();
        reply.addProperty("event", "ok");
        reply.addProperty("cmd", cmd);
        connection.sendText(reply.toString());
    }

    private static String error(String message) {
        JsonObject reply = new JsonObject();
        reply.addProperty("event", "error");
        reply.addProperty("message", message);
        return reply.toString();
    }

    private static double dbl(JsonObject o, String key, double fallback) {
        return o.has(key) ? o.get(key).getAsDouble() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        return o.has(key) ? o.get(key).getAsBoolean() : fallback;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) ? o.get(key).getAsString() : fallback;
    }

    private static int parseColor(String hex) {
        String cleaned = hex.startsWith("#") ? hex.substring(1) : hex;
        try {
            return Integer.parseInt(cleaned, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0xFFFFFF;
        }
    }
}

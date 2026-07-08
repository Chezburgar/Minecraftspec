package dev.speccam.server;

import com.google.gson.JsonObject;
import dev.speccam.SpecCamClient;
import dev.speccam.camera.CameraController;
import dev.speccam.cosmetics.CosmeticsManager;
import net.minecraft.client.MinecraftClient;

import java.util.Locale;

/**
 * Builds the state snapshot pushed to every connected web panel.
 */
public final class StateSerializer {
    private StateSerializer() {
    }

    /** Must be called on the client thread. */
    public static String stateJson(MinecraftClient client) {
        CameraController controller = CameraController.get();
        JsonObject state = new JsonObject();
        state.addProperty("event", "state");
        state.addProperty("mode", controller.mode().name().toLowerCase(Locale.ROOT));
        state.addProperty("inWorld", client.world != null && client.player != null);

        JsonObject camera = new JsonObject();
        camera.addProperty("x", controller.x());
        camera.addProperty("y", controller.y());
        camera.addProperty("z", controller.z());
        camera.addProperty("yaw", controller.yaw());
        camera.addProperty("pitch", controller.pitch());
        camera.addProperty("speed", controller.speed());
        camera.addProperty("fov", controller.fovOverride());
        state.add("camera", camera);

        if (client.player != null) {
            JsonObject player = new JsonObject();
            player.addProperty("x", client.player.getX());
            player.addProperty("y", client.player.getY());
            player.addProperty("z", client.player.getZ());
            player.addProperty("name", client.player.getGameProfile().getName());
            state.add("player", player);
        }

        JsonObject path = new JsonObject();
        path.add("keyframes", controller.path().toJson());
        path.addProperty("duration", controller.path().duration());
        path.addProperty("playing", controller.isPathPlaying());
        path.addProperty("easing", controller.path().easing().name().toLowerCase(Locale.ROOT));
        state.add("path", path);

        state.add("cosmetics", CosmeticsManager.get().toJson());

        JsonObject capture = new JsonObject();
        capture.addProperty("width", SpecCamClient.config().captureWidth);
        capture.addProperty("height", SpecCamClient.config().captureHeight);
        state.add("capture", capture);

        return state.toString();
    }
}

package dev.speccam;

import dev.speccam.camera.CameraController;
import dev.speccam.capture.HighResCapture;
import dev.speccam.config.SpecCamConfig;
import dev.speccam.cosmetics.CosmeticsManager;
import dev.speccam.server.ControlServer;
import dev.speccam.server.StateSerializer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SpecCamClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("speccam");

    private static SpecCamConfig config;

    private KeyBinding toggleKey;
    private KeyBinding addKeyframeKey;
    private KeyBinding playPathKey;
    private KeyBinding captureKey;

    private int stateBroadcastCooldown = 0;

    public static SpecCamConfig config() {
        return config;
    }

    @Override
    public void onInitializeClient() {
        config = SpecCamConfig.load();
        CameraController.get().applyConfigDefaults(config);

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.speccam.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F6, "category.speccam"));
        addKeyframeKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.speccam.add_keyframe", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, "category.speccam"));
        playPathKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.speccam.play_path", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F8, "category.speccam"));
        captureKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.speccam.capture", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F9, "category.speccam"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            CameraController controller = CameraController.get();

            while (toggleKey.wasPressed()) controller.toggle(client);
            while (addKeyframeKey.wasPressed()) {
                if (controller.isActive()) controller.addKeyframeHere(client);
            }
            while (playPathKey.wasPressed()) controller.togglePath(client);
            while (captureKey.wasPressed()) {
                HighResCapture.request(config.captureWidth, config.captureHeight);
            }

            controller.clientTick(client);

            if (HighResCapture.hasPending()) {
                HighResCapture.runPending(client);
            }

            // Push state to the web panel: immediately when something changed,
            // and at least every 2 seconds as a heartbeat.
            ControlServer server = ControlServer.get();
            if (server.isRunning() && server.hasClients()) {
                stateBroadcastCooldown--;
                if (controller.consumeDirty() || stateBroadcastCooldown <= 0) {
                    server.broadcast(StateSerializer.stateJson(client));
                    stateBroadcastCooldown = 40;
                }
            }
        });

        HudRenderCallback.EVENT.register((context, tickCounter) ->
                CosmeticsManager.get().render(context));

        if (config.enableControlServer) {
            ControlServer.get().start(config.serverPort);
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ControlServer.get().stop());

        LOGGER.info("[SpecCam] Initialized. Control server {} on ws://127.0.0.1:{}",
                config.enableControlServer ? "enabled" : "disabled", config.serverPort);
    }
}

package dev.speccam.capture;

import dev.speccam.mixin.MinecraftClientAccessor;
import dev.speccam.mixin.WindowAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Util;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Renders a single frame into a temporarily enlarged framebuffer (4K by
 * default) and writes it to screenshots/speccam/. The request is queued and
 * executed at the end of a client tick so it never interrupts a normal frame.
 */
public final class HighResCapture {
    private static volatile int pendingWidth = 0;
    private static volatile int pendingHeight = 0;

    private HighResCapture() {
    }

    public static void request(int width, int height) {
        pendingWidth = Math.max(320, Math.min(width, 15360));
        pendingHeight = Math.max(240, Math.min(height, 8640));
    }

    public static boolean hasPending() {
        return pendingWidth > 0;
    }

    /** Runs on the client/render thread at end of tick. */
    public static void runPending(MinecraftClient client) {
        int width = pendingWidth;
        int height = pendingHeight;
        if (width <= 0 || client.world == null) {
            pendingWidth = 0;
            pendingHeight = 0;
            return;
        }
        pendingWidth = 0;
        pendingHeight = 0;

        WindowAccessor window = (WindowAccessor) (Object) client.getWindow();
        int oldWidth = client.getWindow().getFramebufferWidth();
        int oldHeight = client.getWindow().getFramebufferHeight();
        Framebuffer framebuffer = client.getFramebuffer();

        try {
            window.speccam$setFramebufferWidth(width);
            window.speccam$setFramebufferHeight(height);
            framebuffer.resize(width, height, MinecraftClient.IS_SYSTEM_MAC);

            client.gameRenderer.setRenderHand(false);
            client.gameRenderer.render(((MinecraftClientAccessor) client).speccam$getRenderTickCounter(), true);

            NativeImage image = ScreenshotRecorder.takeScreenshot(framebuffer);
            File dir = new File(client.runDirectory, "screenshots/speccam");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            String name = "speccam-" + new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss").format(new Date())
                    + "-" + width + "x" + height + ".png";
            File file = new File(dir, name);

            Util.getIoWorkerExecutor().execute(() -> {
                try (image) {
                    image.writeTo(file);
                    client.execute(() -> message(client,
                            "Saved " + width + "x" + height + " capture to screenshots/speccam/" + name,
                            Formatting.GREEN));
                } catch (Exception e) {
                    client.execute(() -> message(client, "Capture failed: " + e.getMessage(), Formatting.RED));
                }
            });
        } catch (Exception e) {
            message(client, "Capture failed: " + e.getMessage(), Formatting.RED);
        } finally {
            client.gameRenderer.setRenderHand(true);
            window.speccam$setFramebufferWidth(oldWidth);
            window.speccam$setFramebufferHeight(oldHeight);
            framebuffer.resize(oldWidth, oldHeight, MinecraftClient.IS_SYSTEM_MAC);
        }
    }

    private static void message(MinecraftClient client, String text, Formatting color) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[SpecCam] " + text).formatted(color), false);
        }
    }
}

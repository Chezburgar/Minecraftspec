package dev.speccam.mixin;

import dev.speccam.camera.CameraController;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Redirects mouse look from the local player to the free camera while it is
 * active.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "changeLookDirection", at = @At("HEAD"), cancellable = true)
    private void speccam$redirectLook(double cursorDeltaX, double cursorDeltaY, CallbackInfo ci) {
        CameraController controller = CameraController.get();
        if (!controller.isControllingInput()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null && (Object) this == client.player) {
            controller.rotate(cursorDeltaX, cursorDeltaY);
            ci.cancel();
        }
    }
}

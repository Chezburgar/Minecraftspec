package dev.speccam.mixin;

import dev.speccam.camera.CameraController;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the free camera is controlling input, the player stops responding to
 * movement keys — they drive the camera instead.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {
    @Inject(method = "tick", at = @At("TAIL"))
    private void speccam$freezePlayer(boolean slowDown, float slowDownFactor, CallbackInfo ci) {
        if (CameraController.get().isControllingInput()) {
            this.pressingForward = false;
            this.pressingBack = false;
            this.pressingLeft = false;
            this.pressingRight = false;
            this.jumping = false;
            this.sneaking = false;
            this.movementForward = 0f;
            this.movementSideways = 0f;
        }
    }
}

package dev.speccam.mixin;

import dev.speccam.camera.CameraController;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    private boolean thirdPerson;

    @Inject(method = "update", at = @At("TAIL"))
    private void speccam$overridePose(BlockView area, Entity focusedEntity, boolean thirdPerson,
                                      boolean inverseView, float tickDelta, CallbackInfo ci) {
        CameraController controller = CameraController.get();
        if (!controller.isActive()) return;

        CameraController.Pose pose = controller.renderPose(tickDelta);
        setRotation(pose.yaw(), pose.pitch());
        setPos(pose.x(), pose.y(), pose.z());
        // Mark as third person so the local player model stays visible on camera.
        this.thirdPerson = true;
    }
}

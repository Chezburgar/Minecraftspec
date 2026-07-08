package dev.speccam.mixin;

import net.minecraft.client.util.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Window.class)
public interface WindowAccessor {
    @Accessor("framebufferWidth")
    void speccam$setFramebufferWidth(int width);

    @Accessor("framebufferHeight")
    void speccam$setFramebufferHeight(int height);
}

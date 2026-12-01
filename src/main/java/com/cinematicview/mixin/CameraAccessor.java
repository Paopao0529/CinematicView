package com.cinematicview.mixin;

import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 26.3 的 Camera#setPosition / #setRotation 是 protected，用 @Invoker 暴露成公开方法。
 */
@Mixin(Camera.class)
public interface CameraAccessor {

    @Invoker("setPosition")
    void cinematicview$setPosition(Vec3 position);

    @Invoker("setRotation")
    void cinematicview$setRotation(float yRot, float xRot);
}

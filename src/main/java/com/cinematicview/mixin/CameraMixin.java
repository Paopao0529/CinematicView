package com.cinematicview.mixin;

import com.cinematicview.CinematicCameraController;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 关键：必须在 Camera#update 计算视锥之前把机位写回去。
 *
 * 26.3 的 update 顺序是：alignWithEntity（算出玩家第一人称机位）→ calculateFov
 * → getViewRotationMatrix(...) → createProjectionMatrixForCulling() → prepareCullFrustum(...)
 * → setupPerspective(...)。
 * 如果在 TAIL 才改相机，视锥已经按玩家脸朝的方向算完，环绕时背后/侧面的区块会被视锥剔掉，
 * 看起来就像“只有面前那一片有区块”。所以这里插在 getViewRotationMatrix 之前，
 * 让视图矩阵、剔除用投影、视锥都基于电影机位重新计算。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Inject(method = "update(Lnet/minecraft/client/DeltaTracker;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/Camera;getViewRotationMatrix(Lorg/joml/Matrix4f;)Lorg/joml/Matrix4f;",
                    shift = At.Shift.BEFORE))
    private void cinematicview$applyCinematicCamera(DeltaTracker deltaTracker, CallbackInfo ci) {
        CinematicCameraController.applyCamera(
                (Camera) (Object) this,
                (CameraAccessor) (Object) this,
                deltaTracker.getGameTimeDeltaPartialTick(false));
    }
}

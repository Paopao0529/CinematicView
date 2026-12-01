package com.cinematicview;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fabric 客户端入口：注册挂机计时。
 * 相机与黑边在 Mixin 里做，这里只负责每 tick 推进状态机。
 */
public final class CinematicViewClient implements ClientModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static boolean broken;

    @Override
    public void onInitializeClient() {
        CinematicViewConfig.load();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (broken) {
                return;
            }
            try {
                CinematicCameraController.onClientTick();
            } catch (Throwable throwable) {
                // 客户端模组不该把游戏崩掉：出错就本次游戏内自我禁用，并留日志
                broken = true;
                LOGGER.error("[cinematicview] 状态机异常，本次游戏内已禁用该模组。", throwable);
            }
        });
    }
}

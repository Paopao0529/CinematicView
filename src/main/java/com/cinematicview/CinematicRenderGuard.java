package com.cinematicview;

import net.minecraft.client.Minecraft;

/**
 * 区块加载/渲染距离的“护栏”。
 *
 * 本模组本身从不修改 renderDistance / simulationDistance，区块加载中心始终是玩家
 * （服务端只按玩家位置发区块），所以电影视角下的加载范围本来就等于游戏设置里的值。
 * 这个类只做一件事：进入电影视角时记下玩家当前的设置，期间若被别的来源（切第三人称触发的
 * 某些优化模组、动态视距等）改动，就按记下的值恢复，退出时再恢复一次。
 */
public final class CinematicRenderGuard {

    private static int renderDistance = -1;
    private static int simulationDistance = -1;

    private CinematicRenderGuard() {
    }

    public static void pin(Minecraft mc) {
        renderDistance = mc.options.renderDistance().get();
        simulationDistance = mc.options.simulationDistance().get();
    }

    public static void enforce(Minecraft mc) {
        if (!CinematicViewConfig.lockRenderSettings()) {
            return;
        }
        if (renderDistance >= 0 && mc.options.renderDistance().get() != renderDistance) {
            mc.options.renderDistance().set(renderDistance);
        }
        if (simulationDistance >= 0 && mc.options.simulationDistance().get() != simulationDistance) {
            mc.options.simulationDistance().set(simulationDistance);
        }
    }

    public static void release(Minecraft mc) {
        enforce(mc);
        renderDistance = -1;
        simulationDistance = -1;
    }
}

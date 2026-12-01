package com.cinematicview;

import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;

/**
 * 电影视角下「世界要继续实时跑」的保障。
 *
 * 1. 窗口失焦不暂停：原版 pauseOnLostFocus 一开，挂机看镜头时切出去/失焦世界就冻住，
 *    生物、玩家都不再 tick。电影视角期间临时关掉，退出时恢复。
 * 2. 实体渲染距离拉满：原版 entityDistanceScaling 默认 100%，远处的怪物/玩家会被直接剔掉；
 *    电影视角期间按配置拉到上限，退出时恢复。
 */
public final class CinematicEntityBoost {

    private static double savedScaling = Double.NaN;
    private static boolean savedPauseOnLostFocus;
    private static InactivityFpsLimit savedFpsLimit;
    /** 实体渲染距离的目标值。 */
    private static double targetScaling = Double.NaN;

    private CinematicEntityBoost() {
    }

    public static void pin(Minecraft mc) {
        if (!CinematicViewConfig.keepWorldRunning() || !Double.isNaN(savedScaling)) {
            return;
        }
        savedScaling = mc.options.entityDistanceScaling().get();
        targetScaling = Math.max(savedScaling, CinematicViewConfig.maxEntityDistance());
        savedPauseOnLostFocus = mc.options.pauseOnLostFocus;
        savedFpsLimit = mc.options.inactivityFpsLimit().get();

        mc.options.pauseOnLostFocus = false;
        mc.options.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
        // 实体渲染距离不一次性拉满：远处的实体/玩家要在这一刻集中加载模型贴图，
        // 会卡住一两秒。改成每 tick 涨一点，把这份开销摊到整个进入动画里。
    }

    /** 每 tick 把实体渲染距离往目标值推一小步。 */
    public static void enforce(Minecraft mc) {
        if (Double.isNaN(targetScaling) || Double.isNaN(savedScaling)) {
            return;
        }
        double current = mc.options.entityDistanceScaling().get();
        if (current >= targetScaling) {
            return;
        }
        double seconds = Math.max(1.0D, CinematicViewConfig.entityRampSeconds());
        double step = (targetScaling - savedScaling) * 20.0D / seconds;
        mc.options.entityDistanceScaling().set(Math.min(targetScaling, current + Math.max(0.05D, step)));
    }

    public static void release(Minecraft mc) {
        if (Double.isNaN(savedScaling)) {
            return;
        }
        mc.options.entityDistanceScaling().set(savedScaling);
        mc.options.pauseOnLostFocus = savedPauseOnLostFocus;
        if (savedFpsLimit != null) {
            mc.options.inactivityFpsLimit().set(savedFpsLimit);
            savedFpsLimit = null;
        }
        savedScaling = Double.NaN;
        targetScaling = Double.NaN;
    }
}

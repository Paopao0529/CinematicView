package com.cinematicview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 电影黑边。26.3 的 GUI 是「先提取渲染状态、后统一绘制」的两段式，
 * 所以在 Gui#extractRenderState 结束时往 GuiRenderState 里追加两条纯色矩形即可。
 */
public final class CinematicLetterbox {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static final int BAR_COLOR = 0xFF000000;

    private static boolean broken;
    /** 有界面打开时黑边平滑收起（1 = 正常，0 = 完全收起），避免压住聊天框 / 菜单。 */
    private static float screenFade = 1.0F;

    private CinematicLetterbox() {
    }

    public static void render(GuiRenderState renderState, Minecraft mc) {
        if (broken || !CinematicViewConfig.letterbox()) {
            return;
        }
        // 工作方块界面时黑边会压在原版 UI 上，直接不画
        if (CinematicCameraController.workstationCinematic()) {
            return;
        }
        float alpha = CinematicCameraController.overlayWeight();
        if (alpha <= 0.002F) {
            return;
        }

        // 打开了聊天框、暂停菜单、背包等任何界面时，黑边要收起来，
        // 否则上下两条黑条会压在这些窗口上，把按钮和文字挡住。
        // 这里用逐帧插值做平滑收起 / 恢复，不是硬切。
        float target = (mc.gui != null && mc.gui.screen() != null) ? 0.0F : 1.0F;
        screenFade += (target - screenFade) * 0.25F;
        if (screenFade <= 0.01F) {
            screenFade = 0.0F;
            return;
        }

        try {
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            // 有 letterboxAspect 时按「影院宽银幕」自动算：内容画幅 = width / (height - 2*bar)
            double aspect = CinematicViewConfig.letterboxAspect();
            double barRatio;
            if (aspect > 1.0D) {
                double screenAspect = (double) width / (double) height;
                barRatio = 0.5D * (1.0D - screenAspect / aspect);
            } else {
                barRatio = CinematicViewConfig.letterboxPercent();
            }
            if (barRatio <= 0.0D) {
                return;
            }

            int barHeight = (int) Math.round(height * barRatio * alpha * screenFade);
            if (barHeight <= 0) {
                return;
            }

            GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(mc, renderState, width, height);
            extractor.fill(0, 0, width, barHeight, BAR_COLOR);
            extractor.fill(0, height - barHeight, width, height, BAR_COLOR);

        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 电影黑边渲染失败，本次游戏内已自动禁用该效果。", throwable);
        }
    }
}

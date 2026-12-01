package com.cinematicview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * 电影视角里，把 MuoniumPlayer 当前的歌词显示成一条「歌词字幕」：
 * 位置在聊天字幕的上一行，样式与聊天字幕一致（居中、淡入淡出、按字数停留），
 * 唯一区别是使用荧光蓝。
 *
 * 数据来源是它自己公开的静态状态（CloudMusic.currentLyric），只用反射读，
 * 不混入它的任何类，所以不会影响它原本的 3D 歌词显示。
 */
public final class CinematicLyrics {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static boolean broken;

    private static final double FADE_SECONDS = 0.2D;
    private static final int MAX_LINES = 2;

    private static String shown;
    private static long shownNanos;

    private static boolean resolved;
    private static boolean available;
    private static Field currentLyricField;
    private static Method getCurrentLyric;
    private static Field lyricTextField;
    private static Field translationTextField;
    private static Field timestampField;
    private static Method isAudibleNow;

    private static Object lastLineObject;
    /** 排版缓存：只在歌词内容变化时重新按宽度切行，避免每帧都新建字形序列。 */
    private static String cachedText;
    private static int cachedWrap;
    private static List<FormattedCharSequence> cachedLines;

    private CinematicLyrics() {
    }

    /** 从 MuoniumPlayer 公开的静态状态里读“当前歌词行”，换行时才更新显示内容。 */
    public static void poll() {
        if (broken || !CinematicViewConfig.lyricsEnabled()) {
            return;
        }
        if (!CinematicCameraController.subtitlesActive()) {
            lastLineObject = null;
            shown = null;
            return;
        }
        try {
            if (!resolved) {
                resolved = true;
                try {
                    Class<?> cloud = Class.forName("com.muoniumplayer.core.ncm.music.CloudMusic");
                    try {
                        currentLyricField = cloud.getField("currentLyric");
                    } catch (NoSuchFieldException e) {
                        getCurrentLyric = cloud.getMethod("getCurrentLyric");
                    }
                    try {
                        isAudibleNow = cloud.getMethod("isAudibleNow");
                    } catch (NoSuchMethodException e) {
                        isAudibleNow = null;
                    }
                    Class<?> line = Class.forName("com.muoniumplayer.core.screens.ncm.LyricLine");
                    lyricTextField = line.getField("lyric");
                    translationTextField = line.getField("translationText");
                    timestampField = line.getField("timestamp");
                    available = true;
                } catch (Throwable throwable) {
                    available = false;
                    LOGGER.info("[cinematicview] 未找到 MuoniumPlayer 的歌词状态，歌词字幕不可用。");
                }
            }
            if (!available) {
                return;
            }
            // 歌曲暂停 / 静音时不出歌词
            if (isAudibleNow != null) {
                Object audible = isAudibleNow.invoke(null);
                if (audible instanceof Boolean b && !b) {
                    shown = null;
                    lastLineObject = null;
                    return;
                }
            }
            Object line = currentLyricField != null
                    ? currentLyricField.get(null)
                    : getCurrentLyric.invoke(null);
            if (line == null) {
                // 间奏等没有当前歌词，跟着一起清掉，避免停在上一句
                shown = null;
                lastLineObject = null;
                return;
            }
            if (line == lastLineObject) {
                return;
            }
            Object lyric = lyricTextField.get(line);
            String text = lyric instanceof String s ? s.trim() : "";
            if (text.isEmpty()) {
                Object translation = translationTextField.get(line);
                text = translation instanceof String tr ? tr.trim() : "";
            }
            text = text.replace('\n', ' ').replace('\r', ' ').trim();
            if (text.isEmpty()) {
                return;
            }
            lastLineObject = line;
            // 两侧统一成同一个音符，避免前后符号不一致
            String prefix = CinematicViewConfig.lyricsPrefix();
            String suffix = CinematicViewConfig.lyricsSuffix();
            String note = prefix.isEmpty() ? suffix : prefix;
            shown = note.isEmpty() ? text : note + " " + text + " " + note;
            shownNanos = System.nanoTime();
            // 时间戳只用于区分同一行歌词重复出现的情况，不参与排版
            timestampField.getLong(line);
        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 读取 MuoniumPlayer 歌词失败，本次游戏内已自动禁用歌词字幕。", throwable);
        }
    }

    /** 当前这一刻是否有歌词在显示。 */
    public static boolean isShowing() {
        return visibleLineCount() > 0;
    }

    /** 歌词当前占几行（0 表示没有歌词），聊天字幕据此决定上移多少。 */
    public static int visibleLineCount() {
        if (broken || !CinematicViewConfig.lyricsEnabled()) {
            return 0;
        }
        poll();
        String text = shown;
        if (text == null || text.isEmpty()) {
            return 0;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.font == null) {
                return 1;
            }
            int width = mc.getWindow().getGuiScaledWidth();
            if (width <= 0) {
                return 1;
            }
            List<FormattedCharSequence> lines = linesFor(mc, text, (int) Math.round(width * 0.72D));
            return Math.max(1, Math.min(MAX_LINES, lines.size()));
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static void clear() {
        shown = null;
        lastLineObject = null;
        cachedText = null;
        cachedLines = null;
    }

    /** 按宽度切行，结果缓存到歌词换行为止（每帧只读同一个列表）。 */
    private static List<FormattedCharSequence> linesFor(Minecraft mc, String text, int wrapWidth) {
        if (cachedLines != null && cachedText != null && cachedText.equals(text) && cachedWrap == wrapWidth) {
            return cachedLines;
        }
        List<FormattedCharSequence> lines = mc.font.split(Component.literal(text), wrapWidth);
        cachedText = text;
        cachedWrap = wrapWidth;
        cachedLines = lines;
        return lines;
    }

    public static void render(GuiRenderState renderState, Minecraft mc) {
        if (broken || !CinematicViewConfig.lyricsEnabled()) {
            return;
        }
        if (!CinematicCameraController.subtitlesActive()) {
            shown = null;
            lastLineObject = null;
            return;
        }
        poll();
        String text = shown;
        if (text == null || text.isEmpty()) {
            return;
        }
        try {
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            // 歌词只在出现时淡入，之后一直显示到换行（或暂停/间奏）为止，
            // 不再按停留时间淡出，避免长句子还没唱完就消失
            double age = (System.nanoTime() - shownNanos) / 1_000_000_000.0D;
            double alpha = 1.0D;
            if (age < FADE_SECONDS) {
                alpha = age / FADE_SECONDS;
            }
            alpha = Math.min(1.0D, Math.max(0.0D, alpha));
            int a = (int) Math.round(alpha * 240.0D);
            if (a <= 4) {
                return;
            }

            // 与聊天字幕同一套黑边布局，只是往上挪一行
            double aspect = CinematicViewConfig.letterboxAspect();
            double barRatio = 0.0D;
            if (CinematicViewConfig.letterbox() && aspect > 1.0D) {
                double screenAspect = (double) width / (double) height;
                barRatio = 0.5D * (1.0D - screenAspect / aspect);
            }
            int top = (int) Math.round(height * Math.max(0.0D, barRatio)) + 2;
            int bottom = height - top;

            int lineHeight = mc.font.lineHeight + 2;
            // 歌词固定在最低处：长句分成最多两行，最后一行贴底，其余往上叠
            int y = bottom - 18;

            GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(mc, renderState, width, height);
            int wrapWidth = (int) Math.round(width * 0.72D);
            List<FormattedCharSequence> lines = linesFor(mc, text, wrapWidth);
            int count = Math.min(MAX_LINES, lines.size());
            int color = (a << 24) | CinematicViewConfig.lyricsColor();
            for (int i = 0; i < count; i++) {
                FormattedCharSequence line = lines.get(i);
                int lineY = y - (count - 1 - i) * lineHeight;
                extractor.text(mc.font, line, width / 2 - mc.font.width(line) / 2, lineY, color, true);
            }
        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 歌词字幕渲染失败，本次游戏内已自动禁用该效果。", throwable);
        }
    }

}

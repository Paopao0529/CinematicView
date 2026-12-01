package com.cinematicview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 电影视角（挂机 / 睡觉）期间，把「玩家发言」显示成一条电影字幕。
 *
 * 规则：
 *  - 同一时间只显示一条，永远是最新那条；
 *  - 只认玩家发言，系统提示 / 服务端公告一律不上字幕；
 *  - 不继承原版聊天的任何颜色、斜体、前缀，统一成「名字：内容」的白字；
 *  - 淡入淡出各 0.2 秒，停留时间随文字长度变长。
 */
public final class CinematicSubtitles {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static boolean broken;

    private static final double FADE_SECONDS = 0.2D;

    /** 原版玩家聊天是「<名字> 正文」，这里拆成名字和正文。 */
    private static final Pattern PLAYER_CHAT = Pattern.compile("^<([^>]{1,64})>\\s*(.*)$", Pattern.DOTALL);

    private record Entry(String name, String body, long nanos) {
    }

    /** 正在显示的那一条。 */
    private static Entry latest;
    /** 排队等着的消息：一条没播满最短时间，后面的不能抢播。 */
    private static final Deque<Entry> PENDING = new ArrayDeque<>();
    private static final int MAX_PENDING = 8;

    private CinematicSubtitles() {
    }

    /** 收到一条玩家发言；其余来源直接忽略，不上字幕。 */
    public static void push(Component text) {
        if (text == null) {
            return;
        }
        String plain = text.getString();
        if (plain == null || plain.isEmpty()) {
            return;
        }
        plain = plain.replace('\n', ' ').replace('\r', ' ').trim();

        String name = null;
        String body = plain;
        Matcher matcher = PLAYER_CHAT.matcher(plain);
        if (matcher.matches()) {
            name = matcher.group(1).trim();
            body = matcher.group(2).trim();
        }
        if (body.isEmpty()) {
            return;
        }
        // 一条只显示一行：把整句按字幕宽度切成多行，第一行先播，其余排队
        String shown = name == null ? body : name + "：" + body;
        List<String> chunks = wrap(shown);
        if (chunks.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        if (latest == null) {
            latest = new Entry(null, chunks.get(0), now);
            chunks.remove(0);
        }
        for (String chunk : chunks) {
            PENDING.addLast(new Entry(null, chunk, now));
            while (PENDING.size() > MAX_PENDING) {
                PENDING.removeFirst();
            }
        }
    }

    /** 按字幕可用宽度把整句切成多行，每行单独作为一条显示。 */
    private static List<String> wrap(String text) {
        List<String> out = new java.util.ArrayList<>();
        int maxWidth = 1;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.getWindow() != null) {
                maxWidth = Math.max(1, (int) Math.round(mc.getWindow().getGuiScaledWidth() * 0.72D));
            }
        } catch (Throwable ignored) {
            // 拿不到窗口尺寸时退化成不换行
        }
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            line.append(c);
            if (mcWidth(line.toString()) > maxWidth && line.length() > 1) {
                line.setLength(line.length() - 1);
                out.add(line.toString());
                line.setLength(0);
                line.append(c);
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out;
    }

    private static int mcWidth(String text) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.font != null) {
                return mc.font.width(text);
            }
        } catch (Throwable ignored) {
            // 字体不可用时按字宽估算
        }
        return text.length() * 6;
    }

    public static void clear() {
        latest = null;
        PENDING.clear();
    }

    public static void render(GuiRenderState renderState, Minecraft mc) {
        if (broken || !CinematicViewConfig.subtitlesEnabled()) {
            return;
        }
        if (!CinematicCameraController.subtitlesActive()) {
            // 电影视角之外收到的消息不要留到下次再播
            latest = null;
            PENDING.clear();
            return;
        }
        if (latest == null) {
            return;
        }
        Entry entry = latest;
        try {
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            double age = (System.nanoTime() - entry.nanos()) / 1_000_000_000.0D;
            String shown = entry.name == null ? entry.body : entry.name + "：" + entry.body;
            double hold = holdSeconds(shown);
            if (age >= hold) {
                // 这一条播满了，换下一条排队中的；它的计时从现在开始
                latest = PENDING.pollFirst();
                if (latest == null) {
                    return;
                }
                latest = new Entry(latest.name, latest.body, System.nanoTime());
                entry = latest;
                age = 0.0D;
                shown = entry.name == null ? entry.body : entry.name + "：" + entry.body;
                hold = holdSeconds(shown);
            }
            double alpha = 1.0D;
            if (age < FADE_SECONDS) {
                alpha = age / FADE_SECONDS;
            } else if (age > hold - FADE_SECONDS) {
                alpha = (hold - age) / FADE_SECONDS;
            }
            alpha = Math.min(1.0D, Math.max(0.0D, alpha));
            int a = (int) Math.round(alpha * 240.0D);
            if (a <= 4) {
                return;
            }

            // 只画在黑边之间的画面区域里，字幕贴画面底部
            double aspect = CinematicViewConfig.letterboxAspect();
            double barRatio = 0.0D;
            if (CinematicViewConfig.letterbox() && aspect > 1.0D) {
                double screenAspect = (double) width / (double) height;
                barRatio = 0.5D * (1.0D - screenAspect / aspect);
            }
            int top = (int) Math.round(height * Math.max(0.0D, barRatio)) + 2;
            int bottom = height - top;

            GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(mc, renderState, width, height);
            int lineHeight = mc.font.lineHeight + 2;
            int wrapWidth = (int) Math.round(width * 0.72D);
            FormattedCharSequence line = Component.literal(shown).getVisualOrderText();
            // 有歌词时歌词占最底处，聊天按歌词实际行数往上让
            int y = bottom - 18;
            int lyricLines = CinematicLyrics.visibleLineCount();
            if (lyricLines > 0) {
                y -= lyricLines * lineHeight;
            }
            int color = (a << 24) | 0x00FFFFFF;
            extractor.text(mc.font, line, width / 2 - mc.font.width(line) / 2, y, color, true);
        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 字幕渲染失败，本次游戏内已自动禁用该效果。", throwable);
        }
    }

    /** 停留时间随长度增长：基础 1.2 秒 + 每个字 0.16 秒，夹在最短 3.5 秒到最长 8 秒之间。 */
    private static double holdSeconds(String text) {
        double min = Math.max(1.0D, CinematicViewConfig.subtitleSeconds());
        double perChar = CinematicViewConfig.subtitleSecondsPerChar();
        int length = Math.max(1, text.length());
        return Math.min(8.0D, Math.max(min, 1.2D + length * perChar));
    }
}

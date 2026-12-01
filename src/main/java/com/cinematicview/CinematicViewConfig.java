package com.cinematicview;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;

/**
 * config/cinematicview.properties，改完重启游戏生效。
 * 只暴露 6 个玩家真正会调的开关，其余机位与画面参数全部固定在代码里，
 * 免得配置表越滚越长、误改还容易出问题。
 */
public final class CinematicViewConfig {

    private static final String FILE_NAME = "cinematicview.properties";

    private static final String DEFAULT_TEXT = """
            # 电影视角 Cinematic View —— 改完重启游戏生效
            # 1. 总开关：是否开启电影视角（全局）
            enabled=true
            # 2. 打开容器界面（合成台、熔炉、箱子、木桶等）后是否切到第三人称
            workstationCinematic=true
            # 3. 睡觉时是否切到电影视角
            sleepCinematic=true
            # 4. 挂机时是否切到电影视角
            idleCinematic=true
            # 5. 无操作多少秒后进入电影视角（3-600）
            idleSeconds=5
            # 6. 电影视角里是否把玩家聊天显示成字幕
            subtitlesEnabled=true
            # 7. 电影视角里是否出现萤火虫（只在黑夜出现）
            firefliesEnabled=true
            # 8. 同屏萤火虫数量（3-12）
            firefliesCount=5
            """;

    private static final Map<String, String> VALUES = new HashMap<>();

    private CinematicViewConfig() {
    }

    public static void load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        try {
            String text = DEFAULT_TEXT;
            if (Files.exists(path)) {
                String existing = Files.readString(path, StandardCharsets.UTF_8);
                // 旧版配置文件里有一大堆已经废弃的键，缺了新键就整体重写为精简版
                if (existing.contains("firefliescount") && existing.contains("idlecinematic")) {
                    text = existing;
                }
            } else {
                Files.createDirectories(path.getParent());
            }
            Files.writeString(path, text, StandardCharsets.UTF_8);
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            VALUES.clear();
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                    continue;
                }
                int split = line.indexOf('=');
                if (split <= 0) {
                    continue;
                }
                VALUES.put(line.substring(0, split).trim().toLowerCase(Locale.ROOT),
                        line.substring(split + 1).trim());
            }
        } catch (IOException ignored) {
            // 读不到就用默认值，不影响游戏启动
        }
    }

    private static boolean bool(String key, boolean fallback) {
        String value = VALUES.get(key);
        if (value == null) {
            return fallback;
        }
        return "true".equalsIgnoreCase(value) || "1".equals(value);
    }

    private static double number(String key, double fallback) {
        String value = VALUES.get(key);
        if (value == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ---------------- 可配置的 6 项 ----------------

    /** 1. 总开关。 */
    public static boolean enabled() {
        return bool("enabled", true);
    }

    /** 2. 容器界面是否切换电影视角。 */
    public static boolean workstationCinematic() {
        return bool("workstationcinematic", true);
    }

    /** 3. 睡觉是否切换电影视角。 */
    public static boolean sleepCinematic() {
        return bool("sleepcinematic", true);
    }

    /** 4. 挂机是否切换电影视角。 */
    public static boolean idleCinematic() {
        return bool("idlecinematic", true);
    }

    /** 5. 挂机多少秒进入。 */
    public static int idleSeconds() {
        return (int) Math.max(3.0D, Math.min(600.0D, number("idleseconds", 5.0D)));
    }

    /** 7. 萤火虫开关（只在黑夜生效）。 */
    public static boolean firefliesEnabled() {
        return bool("firefliesenabled", true);
    }

    /** 8. 同屏萤火虫数量（3-12）。 */
    public static double firefliesCount() {
        return Math.max(3.0D, Math.min(12.0D, number("firefliescount", 5.0D)));
    }

    /** 6. 聊天字幕开关。 */
    public static boolean subtitlesEnabled() {
        return bool("subtitlesenabled", true);
    }

    // ---------------- 固定参数（不再暴露到配置文件） ----------------

    public static double transitionSeconds() {
        return 1.2D;
    }

    public static double orbitRadius() {
        return 4.5D;
    }

    public static double orbitSpeed() {
        return 6.0D;
    }

    public static boolean styleAerial() {
        return false;
    }

    public static double aerialHeadHeight() {
        return 3.0D;
    }

    public static double aerialPitch() {
        return -14.0D;
    }

    public static double subtitleSeconds() {
        return 3.5D;
    }

    public static double subtitleSecondsPerChar() {
        return 0.16D;
    }

    public static boolean lyricsEnabled() {
        return true;
    }

    public static String lyricsPrefix() {
        return "♪";
    }

    public static String lyricsSuffix() {
        return "♪";
    }

    public static boolean hideMuoniumWorldLyrics() {
        return true;
    }

    public static int lyricsColor() {
        return 0xFFFFFF;
    }

    public static double firefliesDelaySeconds() {
        return 1.0D;
    }

    public static double firefliesDistanceMin() {
        return 6.0D;
    }

    public static double firefliesDistanceMax() {
        return 18.0D;
    }

    public static double firefliesMaxOnScreen() {
        return 3.0D;
    }

    public static double firefliesSizeScale() {
        return 1.0D;
    }

    public static double firefliesFadeSeconds() {
        return 2.0D;
    }

    public static double entryPullSeconds() {
        return 3.0D;
    }

    public static double entryFaceDistance() {
        return 0.8D;
    }

    public static double cameraHeight() {
        return 0.4D;
    }

    public static double sway() {
        return 0.12D;
    }

    public static boolean showPlayerModel() {
        return true;
    }

    public static boolean letterbox() {
        return true;
    }

    public static double letterboxPercent() {
        return 0.16D;
    }

    public static double letterboxAspect() {
        return 2.39D;
    }

    public static boolean exitOnDamage() {
        return true;
    }

    public static boolean safeMode() {
        return false;
    }

    public static boolean lockRenderSettings() {
        return true;
    }

    public static boolean sleepText() {
        return true;
    }

    public static double sleepTextScale() {
        return 1.0D;
    }

    public static double sleepOrbitRadius() {
        return 3.0D;
    }

    public static double workstationDistance() {
        return 3.2D;
    }

    public static boolean keepWorldRunning() {
        return true;
    }

    public static double entityRampSeconds() {
        return 2.0D;
    }

    public static double maxEntityDistance() {
        return 5.0D;
    }

    public static boolean frontLookEnabled() {
        return true;
    }

    public static double frontLookSeconds() {
        return 4.0D;
    }

    public static boolean environmentLook() {
        return true;
    }

    public static double selfLookSeconds() {
        return 8.0D;
    }

    public static double environmentLookSeconds() {
        return 8.0D;
    }

    public static boolean environmentAerial() {
        return true;
    }

    public static double environmentHeight() {
        return 4.2D;
    }

    public static double environmentAimHeight() {
        return 2.6D;
    }

    public static double environmentRadiusScale() {
        return 2.0D;
    }

    public static double environmentPitch() {
        return -4.0D;
    }

    public static boolean exitFrontSweep() {
        return true;
    }

    public static double exitFaceDistance() {
        return 1.0D;
    }

    public static boolean environmentCut() {
        return true;
    }

    public static boolean triggerOnUnfocus() {
        return true;
    }
}

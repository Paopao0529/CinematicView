package com.cinematicview;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;

/**
 * 电影视角期间把 MuoniumPlayer 的「世界 3D 歌词」临时关掉：
 * 它自己对 3D 歌词的绘制由 HudConfig.worldLyricsEnabled 这个静态开关控制，
 * 这里只在进来时置 false、退出时写回原值，不调用它的 save()，所以不会写进它的配置文件。
 * 纯反射，不改它的字节码，任何一步失败都静默放弃。
 */
public final class MuoniumWorldLyrics {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");

    private static boolean resolved;
    private static Field field;
    private static boolean saved;
    private static boolean hidden;

    private MuoniumWorldLyrics() {
    }

    public static void hide() {
        if (!CinematicViewConfig.hideMuoniumWorldLyrics()) {
            return;
        }
        try {
            if (!resolved) {
                resolved = true;
                Class<?> hud = Class.forName("com.muoniumplayer.core.settings.HudConfig");
                field = hud.getField("worldLyricsEnabled");
            }
            if (field == null) {
                return;
            }
            if (field.getBoolean(null)) {
                saved = true;
                field.setBoolean(null, false);
                hidden = true;
            }
        } catch (Throwable throwable) {
            field = null;
            LOGGER.info("[cinematicview] 未能关闭 MuoniumPlayer 的世界 3D 歌词：{}", throwable.toString());
        }
    }

    public static void restore() {
        if (field == null || !hidden) {
            return;
        }
        try {
            field.setBoolean(null, saved);
        } catch (Throwable ignored) {
            // 恢复失败也不影响退出流程
        }
        hidden = false;
    }
}

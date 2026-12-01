package com.cinematicview;

import com.cinematicview.CinematicCameraController.CameraSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3x2fStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 睡觉时的「头顶 ZZZZ」。
 * 把玩家头顶的世界坐标用电影机位（位置/朝向/视场角）投影成屏幕坐标，
 * 再在 GUI 层用原生字体画一串向上飘、逐渐变淡的白色 Z。
 */
public final class CinematicSleepText {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static final int Z_COUNT = 4;
    private static final long CYCLE_MS = 2600L;

    private static boolean broken;
    /** 用模组自带的「宋体风」Z 字形位图字体渲染的字符。 */
    private static Component serifZ;

    private static Component serifZ() {
        if (serifZ == null) {
            serifZ = Component.literal("Z").setStyle(Style.EMPTY.withFont(
                    new FontDescription.Resource(
                            Identifier.fromNamespaceAndPath("cinematicview", "serif"))));
        }
        return serifZ;
    }

    private CinematicSleepText() {
    }

    public static void render(GuiRenderState renderState, Minecraft mc) {
        if (broken || !CinematicViewConfig.sleepText()) {
            return;
        }
        if (!CinematicCameraController.sleepCinematic()) {
            return;
        }
        float alpha = CinematicCameraController.overlayWeight();
        if (alpha <= 0.02F) {
            return;
        }

        LocalPlayer player = mc.player;
        if (player == null || !player.isSleeping()) {
            return;
        }
        CameraSnapshot camera = CinematicCameraController.lastCamera();
        if (camera == null) {
            return;
        }

        try {
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            Vec3 eye = player.getEyePosition(1.0F);
            double[] screen = project(camera, new Vec3(eye.x, eye.y + 0.6D, eye.z), width, height);
            if (screen == null) {
                return;
            }

            double depth = screen[2];
            double scale = CinematicViewConfig.sleepTextScale() * Mth.clamp(3.0D / depth, 0.45D, 3.0D);
            GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(mc, renderState, width, height);
            Matrix3x2fStack pose = extractor.pose();
            long now = System.currentTimeMillis();
            float basePhase = (now % CYCLE_MS) / (float) CYCLE_MS;

            for (int i = 0; i < Z_COUNT; i++) {
                float phase = (basePhase + i * 0.22F) % 1.0F;
                float rise = phase * 26.0F;
                float fade = 1.0F - phase;
                int a = (int) (alpha * fade * fade * 255.0F);
                if (a <= 6) {
                    continue;
                }

                double x = screen[0] + (i * 6.0D - 2.5D) * scale;
                double y = screen[1] - (10.0D + rise + i * 7.5D) * scale;
                int px = (int) Math.round(x);
                int py = (int) Math.round(y);
                int color = (a << 24) | 0x00FFFFFF;

                pose.pushMatrix();
                pose.translate((float) px, (float) py);
                pose.scale((float) scale, (float) scale);
                extractor.text(mc.font, serifZ(), 0, 0, color, false);
                pose.popMatrix();
            }
        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 头顶 ZZZ 渲染失败，本次游戏内已自动禁用该效果。", throwable);
        }
    }

    /** 世界坐标 → GUI 屏幕坐标，返回 {x, y, 深度}；在相机背后时返回 null。 */
    private static double[] project(CameraSnapshot cam, Vec3 point, int width, int height) {
        double yaw = Math.toRadians(cam.yaw());
        double pitch = Math.toRadians(cam.pitch());

        // yaw=0 时朝 +Z
        double fx = -Math.sin(yaw) * Math.cos(pitch);
        double fy = -Math.sin(pitch);
        double fz = Math.cos(yaw) * Math.cos(pitch);
        // 右手方向 = 朝 +Y 轴转 -90°，yaw=0 时为 -X
        double rx = -Math.cos(yaw);
        double ry = 0.0D;
        double rz = -Math.sin(yaw);
        // up = right × forward
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;

        double dx = point.x - cam.x();
        double dy = point.y - cam.y();
        double dz = point.z - cam.z();

        double depth = dx * fx + dy * fy + dz * fz;
        if (depth < 0.2D) {
            return null;
        }
        double side = dx * rx + dy * ry + dz * rz;
        double up = dx * ux + dy * uy + dz * uz;

        double focal = 1.0D / Math.tan(Math.toRadians(cam.fov()) * 0.5D);
        double aspect = (double) width / (double) Math.max(1, height);
        double ndcX = (side / depth) * focal / aspect;
        double ndcY = (up / depth) * focal;

        double sx = (ndcX * 0.5D + 0.5D) * width;
        double sy = (0.5D - ndcY * 0.5D) * height;
        return new double[]{sx, sy, depth};
    }
}

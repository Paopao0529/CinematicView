package com.cinematicview;

import com.cinematicview.CinematicCameraController.CameraSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Random;

/**
 * 黑夜时电影机位里飘的黄色萤火虫。
 *
 * 它们是「世界坐标里的一群小点」，不是贴在屏幕上的一层贴图：
 * 每帧用当前机位把它们投影到屏幕，所以镜头环绕时它们会自己从画面边缘进出，
 * 近的显大、远的显小，跟着机位产生真实的远近感。
 * 屏幕上同时最多只画最近的三只，其余仍在场景里漂，位置合适了才轮到它出现。
 * 不参与世界光照、不生成实体，只画几个柔光方块，开销可忽略。
 */
public final class CinematicFireflies {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");
    private static boolean broken;

    /** 萤火虫的世界坐标与个体参数，进电影视角时才生成一批。 */
    private static final int MAX = 24;
    private static final double[] FX = new double[MAX];
    private static final double[] FY = new double[MAX];
    private static final double[] FZ = new double[MAX];
    /** 个体大小系数（世界半径，格）。 */
    private static final double[] FSIZE = new double[MAX];
    private static final double[] FPHASE = new double[MAX];
    /** 上一次出现在画面里的时间（秒），长时间看不到就重新丢到镜头前方。 */
    private static final double[] FSEEN = new double[MAX];

    private static boolean spawned;
    private static final Random RANDOM = new Random();

    private CinematicFireflies() {
    }

    public static void render(GuiRenderState renderState, Minecraft mc) {
        if (broken || !CinematicViewConfig.firefliesEnabled()) {
            return;
        }
        if (!CinematicCameraController.firefliesActive()) {
            spawned = false;
            return;
        }
        try {
            CameraSnapshot cam = CinematicCameraController.lastCamera();
            Vec3 eye = mc.player == null ? null : mc.player.getEyePosition(1.0F);
            if (cam == null || eye == null) {
                return;
            }
            int width = mc.getWindow().getGuiScaledWidth();
            int height = mc.getWindow().getGuiScaledHeight();
            if (width <= 0 || height <= 0) {
                return;
            }

            // 进入 1 秒后才开始出现，再用 2 秒慢慢浮上来
            double delay = CinematicViewConfig.firefliesDelaySeconds() * 20.0D;
            double fade = Math.max(1.0D, CinematicViewConfig.firefliesFadeSeconds() * 20.0D);
            double shown = (double) CinematicCameraController.cinematicTicks() - delay;
            if (shown <= 0.0D) {
                return;
            }
            double appear = Math.min(1.0D, shown / fade);
            double alphaScale = CinematicCameraController.overlayWeight() * appear * appear;

            double now = System.nanoTime() / 1_000_000_000.0D;
            int count = (int) Math.round(Math.min(MAX, CinematicViewConfig.firefliesCount()));
            if (count <= 0) {
                return;
            }
            if (!spawned) {
                spawn(eye, count, now);
                spawned = true;
            }

            // 只画在黑边之间的画面区域里（给后期弹幕留出干净的黑条）
            double aspect = CinematicViewConfig.letterboxAspect();
            double barRatio = 0.0D;
            if (CinematicViewConfig.letterbox() && aspect > 1.0D) {
                double screenAspect = (double) width / (double) height;
                barRatio = 0.5D * (1.0D - screenAspect / aspect);
            }
            int top = (int) Math.round(height * Math.max(0.0D, barRatio)) + 2;
            int bottom = height - top;

            Vec3 fwd = forward(cam);
            double yawRad = Math.toRadians(cam.yaw());
            double pitchRad = Math.toRadians(cam.pitch());
            double cp = Math.cos(pitchRad), sp = Math.sin(pitchRad);
            double fx = -Math.sin(yawRad) * cp, fy = -sp, fz = Math.cos(yawRad) * cp;
            double rx = -Math.cos(yawRad), ry = 0.0D, rz = -Math.sin(yawRad);
            double ux = ry * fz - rz * fy;
            double uy = rz * fx - rx * fz;
            double uz = rx * fy - ry * fx;

            double halfH = height * 0.5D;
            double tanHalfFov = Math.tan(Math.toRadians(Math.max(1.0F, cam.fov())) * 0.5D);

            double sizeScale = CinematicViewConfig.firefliesSizeScale();
            int maxOnScreen = Math.max(1, (int) Math.round(CinematicViewConfig.firefliesMaxOnScreen()));
            // 只保留最近的几只：按深度排序插入（数量很小，直接数组就够）
            int[] slotIndex = new int[maxOnScreen];
            double[] slotDepth = new double[maxOnScreen];
            double[] slotX = new double[maxOnScreen];
            double[] slotY = new double[maxOnScreen];
            double[] slotR = new double[maxOnScreen];
            int[] slotAlpha = new int[maxOnScreen];
            int picked = 0;

            for (int i = 0; i < count; i++) {
                // 缓慢漂浮：每只按自己的相位晃，看不出规律
                double wobX = 0.42D * Math.sin(now * 0.21D + FPHASE[i] * 4.1D);
                double wobY = 0.22D * Math.sin(now * 0.17D + FPHASE[i] * 2.7D);
                double wobZ = 0.42D * Math.cos(now * 0.24D + FPHASE[i] * 5.3D);
                double px = FX[i] + wobX;
                double py = FY[i] + wobY;
                double pz = FZ[i] + wobZ;

                double dx = px - cam.x();
                double dy = py - cam.y();
                double dz = pz - cam.z();
                double depth = dx * fx + dy * fy + dz * fz;

                // 在机位背后 / 太贴近镜头：不画
                if (depth < 0.6D) {
                    if (now - FSEEN[i] > 3.0D) {
                        respawn(i, cam, fwd, now);
                    }
                    continue;
                }
                double sx = dx * rx + dy * ry + dz * rz;
                double sy = dx * ux + dy * uy + dz * uz;
                double scale = halfH / (tanHalfFov * depth);
                double screenX = width * 0.5D + sx * scale;
                double screenY = height * 0.5D - sy * scale;

                // 出画：自然离开视野，等它绕回来
                if (screenX < -30.0D || screenX > width + 30.0D
                        || screenY < top - 30.0D || screenY > bottom + 30.0D) {
                    if (now - FSEEN[i] > 3.0D) {
                        respawn(i, cam, fwd, now);
                    }
                    continue;
                }
                if (screenY < top || screenY > bottom) {
                    continue;
                }

                FSEEN[i] = now;

                // 近大远小：世界半径直接换算成像素半径
                double radius = FSIZE[i] * sizeScale * scale;
                radius = Math.max(0.55D, Math.min(9.0D, radius));

                // 呼吸：大多数时间暗，周期性亮一下
                double pulse = 0.28D + 0.72D * Math.pow(Math.max(0.0D, Math.sin(now * 0.75D + FPHASE[i] * 6.3D)), 6.0D);
                // 太远就淡下去，避免远处一堆亮点糊在画面上
                double farFade = Math.max(0.22D, Math.min(1.0D, 1.0D - (depth - 7.0D) / 16.0D));
                int alpha = (int) Math.round(64.0D * alphaScale * pulse * farFade);
                if (alpha <= 2) {
                    continue;
                }
                alpha = Math.min(190, alpha);

                int slot = -1;
                for (int k = 0; k < picked; k++) {
                    if (depth < slotDepth[k]) {
                        slot = k;
                        break;
                    }
                }
                if (picked < maxOnScreen) {
                    slot = picked;
                    picked++;
                }
                if (slot < 0) {
                    continue;
                }
                for (int k = picked - 1; k > slot; k--) {
                    slotIndex[k] = slotIndex[k - 1];
                    slotDepth[k] = slotDepth[k - 1];
                    slotX[k] = slotX[k - 1];
                    slotY[k] = slotY[k - 1];
                    slotR[k] = slotR[k - 1];
                    slotAlpha[k] = slotAlpha[k - 1];
                }
                slotIndex[slot] = i;
                slotDepth[slot] = depth;
                slotX[slot] = screenX;
                slotY[slot] = screenY;
                slotR[slot] = radius;
                slotAlpha[slot] = alpha;
            }

            if (picked <= 0) {
                return;
            }
            GuiGraphicsExtractor extractor = new GuiGraphicsExtractor(mc, renderState, width, height);
            for (int k = 0; k < picked; k++) {
                drawGlow(extractor, (int) Math.round(slotX[k]), (int) Math.round(slotY[k]),
                        slotR[k], slotAlpha[k]);
            }
        } catch (Throwable throwable) {
            broken = true;
            LOGGER.warn("[cinematicview] 萤火虫渲染失败，本次游戏内已自动禁用该效果。", throwable);
        }
    }

    private static Vec3 forward(CameraSnapshot cam) {
        double yawRad = Math.toRadians(cam.yaw());
        double pitchRad = Math.toRadians(cam.pitch());
        double cp = Math.cos(pitchRad);
        return new Vec3(-Math.sin(yawRad) * cp, -Math.sin(pitchRad), Math.cos(yawRad) * cp);
    }

    private static void spawn(Vec3 eye, int count, double now) {
        double minD = CinematicViewConfig.firefliesDistanceMin();
        double maxD = Math.max(minD + 1.0D, CinematicViewConfig.firefliesDistanceMax());
        for (int i = 0; i < MAX; i++) {
            if (i < count) {
                double ang = RANDOM.nextDouble() * Math.PI * 2.0D;
                double dist = minD + RANDOM.nextDouble() * (maxD - minD);
                FX[i] = eye.x + Math.cos(ang) * dist;
                FZ[i] = eye.z + Math.sin(ang) * dist;
                FY[i] = eye.y - 1.4D + RANDOM.nextDouble() * 3.4D;
                FSIZE[i] = 0.035D + RANDOM.nextDouble() * 0.045D;
                FPHASE[i] = RANDOM.nextDouble() * 100.0D;
                FSEEN[i] = now;
            } else {
                FSEEN[i] = -1000.0D;
            }
        }
    }

    /** 长时间看不到，就把它重新丢到镜头前方，保证画面里一直有虫子在进出。 */
    private static void respawn(int i, CameraSnapshot cam, Vec3 fwd, double now) {
        double minD = CinematicViewConfig.firefliesDistanceMin();
        double maxD = Math.max(minD + 1.0D, CinematicViewConfig.firefliesDistanceMax());
        double dist = minD + RANDOM.nextDouble() * (maxD - minD);
        // 在镜头前方 ±55° 的锥形里随机挑一个方向
        double yawOff = Math.toRadians((RANDOM.nextDouble() - 0.5D) * 110.0D);
        double pitchOff = Math.toRadians((RANDOM.nextDouble() - 0.5D) * 30.0D);
        double baseYaw = Math.atan2(-fwd.x, fwd.z);
        double basePitch = Math.asin(-fwd.y);
        double yaw = baseYaw + yawOff;
        double pitch = basePitch + pitchOff;
        double cp = Math.cos(pitch);
        Vec3 dir = new Vec3(-Math.sin(yaw) * cp, -Math.sin(pitch), Math.cos(yaw) * cp);
        FX[i] = cam.x() + dir.x * dist;
        FY[i] = cam.y() + dir.y * dist;
        FZ[i] = cam.z() + dir.z * dist;
        FSIZE[i] = 0.035D + RANDOM.nextDouble() * 0.045D;
        FPHASE[i] = RANDOM.nextDouble() * 100.0D;
        FSEEN[i] = now;
    }

    /** 三层由大到小的柔光叠加，半径跟着距离变，近的大远的小。 */
    private static void drawGlow(GuiGraphicsExtractor extractor, int cx, int cy, double radius, int alpha) {
        int outer = (int) Math.round(radius * 1.9D);
        int mid = (int) Math.round(radius * 1.15D);
        int core = Math.max(1, (int) Math.round(radius * 0.5D));
        fill(extractor, cx, cy, outer, (alpha / 4) & 0xFF);
        fill(extractor, cx, cy, mid, (alpha / 2) & 0xFF);
        fill(extractor, cx, cy, core, alpha);
    }

    private static void fill(GuiGraphicsExtractor extractor, int cx, int cy, int radius, int alpha) {
        int color = (alpha << 24) | 0x00FFD46E;
        extractor.fill(cx - radius, cy - radius, cx + radius + 1, cy + radius + 1, color);
    }
}

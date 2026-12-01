package com.cinematicview;

import com.cinematicview.mixin.CameraAccessor;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.BlastFurnaceMenu;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.SmokerMenu;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.util.Mth;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 挂机计时 + 电影机位状态的唯一持有者。
 * 由 ClientTickEvent.Post 驱动状态，由 CameraMixin 每帧把计算结果写回 Camera。
 */
public final class CinematicCameraController {

    private static final Logger LOGGER = LoggerFactory.getLogger("cinematicview");

    /** 每个分镜持续 12 秒（20 tps）。 */
    private static final int SHOT_TICKS = 240;
    /** 分镜之间 2 秒平滑过渡（镜头移动本身，不是停留）。 */
    private static final double SHOT_BLEND_SECONDS = 2.0D;
    /** 环绕生物时的半径与抬高量。 */
    private static final double SHOT_ENTITY_RADIUS = 6.0D;
    private static final double SHOT_ENTITY_HEIGHT = 1.4D;
    /** 参与分镜的生物 / 其他玩家的搜索半径。 */
    private static final double SHOT_ENTITY_RANGE = 18.0D;
    /** 工作方块模式：机位相对玩家头部向右、向后、向上的偏移（格）。 */
    private static final double WS_RIGHT = 2.0D;
    private static final double WS_BACK = 0.6D;
    private static final double WS_UP = 0.35D;
    /** 打开容器界面后先等这么多 tick（约 6 秒）再切第三人称，不打断玩家正常取放。 */
    private static final int WS_DELAY_TICKS = 120;

    /** 当前是否处于电影视角（含过渡期）。 */
    private static boolean active;
    /** 本次电影视角是否由「睡觉」触发（决定是否画头顶 ZZZZ）。 */
    private static boolean sleepMode;
    /** 本次电影视角是否由「和工作方块交互」触发。 */
    private static boolean workstationMode;
    /** 交互的工作方块位置，机位以它为参照点构图。 */
    private static BlockPos workstationPos;
    /** 容器界面已连续打开的 tick 数，用于延迟起镜。 */
    private static int workstationScreenTicks;
    /** 进入/退出权重，0 = 正常第一人称，1 = 完全电影机位。 */
    private static float weight;
    /** 环绕角度（度）。 */
    private static float orbitDegrees;
    /** 连续无操作 tick 数。 */
    private static int idleTicks;
    /** 进入电影视角后经过的 tick 数，用来排「凝视角色 / 环顾环境」的轮次。 */
    private static int activeTicks;
    /** 环顾环境的混合权重：0 = 看角色，1 = 看环境。 */
    private static float environmentBlend;
    /** 「眼前」段的混合权重：1 = 站在角色肩后看他正在看的方向。 */
    private static float frontBlend;

    private static double lastMouseX = Double.NaN;
    private static double lastMouseY = Double.NaN;
    private static float lastYaw = Float.NaN;
    private static float lastPitch = Float.NaN;

    private static boolean unfocusPauseApplied;
    private static boolean wakeKeyWasDown;
    private static boolean hudHiddenByMod;
    private static CameraType savedCameraType;
    /** 当前这一帧的淡入淡出权重（含 partial tick 细分，用于黑边跟上镜头）。 */
    private static float renderWeight;
    /** 进入动画进度，0 = 刚切到面部特写，1 = 已退到常规机位。 */
    private static float entryBlend;
    /** 本次电影视角是否开启萤火虫（挂机前 1 秒的头顶方块 + 黑夜判定）。 */
    private static boolean firefliesOn;
    /** 挂机计时到点前是否已做过预判。 */
    private static boolean preChecked;
    /** 分镜：0 = 环绕玩家，1 = 环绕附近的一只生物（含其他玩家）。 */
    private static int shotType;
    /** 当前分镜已经持续的 tick 数。 */
    private static int shotTicks;
    /** 分镜 1 的中心点：切镜那一刻生物所在的位置，之后固定不动（不跟随生物移动）。 */
    private static Vec3 shotCenter;
    /** 分镜切换时长与起点（毫秒与冻结的机位/视线），用来做平滑过渡而非硬切。 */
    private static long shotStartMillis;
    private static Vec3 shotBlendFrom;
    private static Vec3 shotBlendFromLook;

    /** 每帧写回 Camera 后的机位快照，供头顶文字做屏幕投影。 */
    private static CameraSnapshot lastCamera;
    /** 退出动画的固定起点（按下操作那一刻的机位），整段从它直线收回眼部。 */
    private static Vec3 exitFrom;

    private CinematicCameraController() {
    }

    /** 一帧的机位数据：位置 + 最终应用的朝向 + 垂直视场角。 */
    public record CameraSnapshot(double x, double y, double z, float yaw, float pitch, float fov) {
    }

    public static CameraSnapshot lastCamera() {
        return lastCamera;
    }

    // ------------------------------------------------------------------
    // 每 tick 状态机
    // ------------------------------------------------------------------

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        if (player == null || mc.level == null) {
            resetAll(mc);
            return;
        }

        if (mc.isPaused()) {
            idleTicks = 0;
            return;
        }

        Screen screen = mc.gui.screen();
        boolean sleeping = player.isSleeping();

        // 窗口切到别的程序：原版默认会弹暂停界面冻结世界，这里按配置关掉，
        // 让「失焦」变成另一种挂机触发条件，而不是暂停。
        if (CinematicViewConfig.triggerOnUnfocus()) {
            if (!unfocusPauseApplied) {
                unfocusPauseApplied = true;
                mc.options.pauseOnLostFocus = false;
            }
            if (mc.options.pauseOnLostFocus) {
                mc.options.pauseOnLostFocus = false;
            }
        }

        boolean unfocused = CinematicViewConfig.triggerOnUnfocus() && !mc.isWindowActive();

        // 从床上起来（自然醒 / 被打断）：退出睡觉触发的电影视角
        if (sleepMode && !sleeping && active) {
            beginExit(mc);
        }

        boolean workstationScreen = screen != null && isWorkstationScreen(screen);

        if (sleeping) {
            // 睡觉期间不因为「按了键」而退出，只保留受击/致死/关配置等强制退出
            idleTicks = 0;
            if (!active && weight <= 0.0F && CinematicViewConfig.enabled()
                    && CinematicViewConfig.sleepCinematic() && canEnter(mc, player, true)) {
                beginEnter(mc, player, true);
            }
            // 电影视角下原版「起床」界面不显示，改用 Shift / 空格 起床
            if (sleepMode && active) {
                boolean wakeKey = mc.options.keyShift.isDown() || mc.options.keyJump.isDown();
                if (wakeKey && !wakeKeyWasDown) {
                    requestWakeUp(player);
                }
                wakeKeyWasDown = wakeKey;
            }
        } else if (workstationScreen) {
            // 打开容器界面：先让玩家正常操作，界面积满约 6 秒后再弹到第三人称，
            // 围着「玩家 + 方块」构图；提前关掉界面则不会起镜。
            idleTicks = 0;
            if (workstationScreenTicks < Integer.MAX_VALUE) {
                workstationScreenTicks++;
            }
            if ((!active || !workstationMode) && workstationScreenTicks >= WS_DELAY_TICKS) {
                if (CinematicViewConfig.enabled() && CinematicViewConfig.workstationCinematic()
                        && canEnter(mc, player, true)) {
                    beginEnter(mc, player, false, true);
                }
            }
        } else {
            workstationScreenTicks = 0;
            if (workstationMode && (active || weight > 0.0F)) {
                beginExit(mc);
            }
            boolean screenOpen = mc.gui.screen() != null;
            // 失焦一律当“没人操作”：哪怕按键状态卡着，也不算活动
            boolean rawInput = isInputActive(mc, player);
            boolean activity = !unfocused && (rawInput || screenOpen);

            if (activity) {
                idleTicks = 0;
                preChecked = false;
                firefliesOn = false;
                if (active || weight > 0.0F) {
                    beginExit(mc);
                }
            } else if (idleTicks < Integer.MAX_VALUE) {
                idleTicks++;
                // 距离进入还有 1 秒时先做一次预判：头顶是否有方块、是不是黑夜
                if (!preChecked && idleTicks >= Math.max(0, idleThresholdTicks() - 20)) {
                    preChecked = true;
                    firefliesOn = CinematicViewConfig.firefliesEnabled() && isNightWorld(mc);
                }
            }

            if (!active && weight <= 0.0F && !activity && CinematicViewConfig.idleCinematic()
                    && idleTicks >= idleThresholdTicks() && canEnter(mc, player)) {
                beginEnter(mc, player, false);
            }
        }

        float step = transitionStep();
        if (active) {
            weight = Math.min(1.0F, weight + step);
            orbitDegrees = (orbitDegrees + (float) (CinematicViewConfig.orbitSpeed() / 20.0D)) % 360.0F;
            activeTicks++;
            updateShot(mc, player);
            advanceEntryBlend();
            updatePhaseBlends();
            CinematicRenderGuard.enforce(mc);
            CinematicEntityBoost.enforce(mc);

            if (shouldForceExit(mc, player)) {
                beginExit(mc);
            }
        } else if (weight > 0.0F) {
            weight -= step;
            if (weight <= 0.0F) {
                weight = 0.0F;
                finishExit(mc);
            }
        }
    }

    private static int idleThresholdTicks() {
        return Math.max(1, (int) (CinematicViewConfig.idleSeconds() * 20.0D));
    }

    private static float transitionStep() {
        double seconds = CinematicViewConfig.transitionSeconds();
        if (seconds <= 0.05D) {
            return 1.0F;
        }
        return (float) (1.0D / (seconds * 20.0D));
    }

    /**
     * 三段循环：眼前（frontLookSeconds）→ 高空环绕环境（environmentLookSeconds）→ 环绕角色（selfLookSeconds）。
     * 默认每段之间硬切（environmentCut），像剪辑换镜；关掉则 1 秒缓动。
     */
    private static void updatePhaseBlends() {
        // 1.7.0 起只剩「环绕玩家」一种机位，不再有眼前/环境等多段剪辑
        frontBlend = 0.0F;
        environmentBlend = 0.0F;
    }

    // ------------------------------------------------------------------
    // 分镜调度：环绕玩家 12 秒 → 随机切到「环绕某只生物」12 秒，交替进行
    // ------------------------------------------------------------------

    private static void updateShot(Minecraft mc, LocalPlayer player) {
        if (workstationMode || sleepMode) {
            return;
        }
        // 进入动画还在播的时候不计时，保证「环绕玩家」这一镜是完整 4 秒
        if (entryRunning()) {
            shotTicks = 0;
            return;
        }
        shotTicks++;
        if (shotTicks < SHOT_TICKS) {
            // 分镜 1 的中心点是固定的，生物走开 / 死亡也继续绕着那个点转完这一镜
            return;
        }
        int next = pickNextShot(mc, player);
        if (next == shotType) {
            // 附近没有可切换的生物：不要再走一次「原地过渡」——那会让机位停住约 2 秒，看得出来。
            // 直接把计时归零，环绕角继续走，画面无缝接着播。
            shotTicks = 0;
            return;
        }
        switchShot(mc, player, next);
    }

    /** 下一个分镜：在「环绕玩家」与「环绕某只生物」之间交替；附近没有生物就留在环绕玩家。 */
    private static int pickNextShot(Minecraft mc, LocalPlayer player) {
        boolean hasEntity = findShotEntity(mc, player) != null;
        if (shotType == 0 && hasEntity) {
            return 1;
        }
        return 0;
    }

    private static void switchShot(Minecraft mc, LocalPlayer player, int type) {
        shotType = type;
        shotTicks = 0;
        shotStartMillis = System.currentTimeMillis();
        shotCenter = null;
        if (type == 1) {
            Entity target = findShotEntity(mc, player);
            if (target == null) {
                shotType = 0;
                return;
            }
            // 只取这一刻的位置，作为固定中心点
            shotCenter = shotEntityCenter(target);
        }
        snapshotShotBlendFrom();
    }

    /** 记录切换瞬间的机位与视线，作为平滑过渡的起点。 */
    private static void snapshotShotBlendFrom() {
        if (lastCamera == null) {
            shotBlendFrom = null;
            shotBlendFromLook = null;
            return;
        }
        shotBlendFrom = new Vec3(lastCamera.x(), lastCamera.y(), lastCamera.z());
        double yawRad = Math.toRadians(lastCamera.yaw());
        double pitchRad = Math.toRadians(lastCamera.pitch());
        double hx = -Math.sin(yawRad) * Math.cos(pitchRad);
        double hy = -Math.sin(pitchRad);
        double hz = Math.cos(yawRad) * Math.cos(pitchRad);
        shotBlendFromLook = shotBlendFrom.add(hx * 8.0D, hy * 8.0D, hz * 8.0D);
    }

    private static double shotBlendProgress() {
        if (shotBlendFrom == null || shotStartMillis == 0L) {
            return 1.0D;
        }
        double seconds = (System.currentTimeMillis() - shotStartMillis) / 1000.0D;
        double p = seconds / SHOT_BLEND_SECONDS;
        return Math.min(1.0D, Math.max(0.0D, p));
    }

    private static Vec3 shotEntityCenter(Entity entity) {
        double h = entity.getBbHeight();
        return new Vec3(entity.getX(), entity.getY() + h * 0.55D, entity.getZ());
    }

    /** 工作方块机位：玩家头部向右、向后、向上偏移，返回机位坐标。 */
    private static Vec3 workstationRig(LocalPlayer player, Vec3 eye, BlockPos block) {
        float yawRad = (float) Math.toRadians(player.getViewYRot(1.0F));
        // 玩家朝向（水平）：x = -sin(yaw), z = cos(yaw)
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        // 右手方向 = 朝向 × 上方向
        double rx = -fz;
        double rz = fx;
        return new Vec3(
                eye.x + rx * WS_RIGHT - fx * WS_BACK,
                eye.y + WS_UP,
                eye.z + rz * WS_RIGHT - fz * WS_BACK);
    }

    /** 找附近最近的一只活体（生物或其他玩家，排除挂机者自己、隐形、已移除）。 */
    private static Entity findShotEntity(Minecraft mc, LocalPlayer player) {
        if (mc.level == null) {
            return null;
        }
        AABB box = player.getBoundingBox().inflate(SHOT_ENTITY_RANGE, 8.0D, SHOT_ENTITY_RANGE);
        Entity best = null;
        double bestDist = Double.MAX_VALUE;
        for (Entity e : mc.level.getEntities((Entity) null, box, e -> e instanceof LivingEntity
                && e != player && e.isAlive() && !e.isRemoved() && !e.isInvisible())) {
            double d = e.distanceToSqr(player);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    /** 进入动画（从脸部特写退到环绕机位）是否还没播完；entryPullSeconds=0 则关闭。 */
    private static boolean entryRunning() {
        return active && !workstationMode && !sleepMode
                && CinematicViewConfig.entryPullSeconds() > 0.05D
                && entryBlend < 0.999F;
    }

    private static void advanceEntryBlend() {
        double seconds = CinematicViewConfig.entryPullSeconds();
        if (seconds <= 0.05D) {
            entryBlend = 1.0F;
            return;
        }
        entryBlend = Math.min(1.0F, entryBlend + entryStep());
    }

    /** 进入动画每个 tick 前进的进度。 */
    private static float entryStep() {
        double seconds = CinematicViewConfig.entryPullSeconds();
        if (seconds <= 0.05D) {
            return 1.0F;
        }
        return (float) (1.0D / (seconds * 20.0D));
    }

    /**
     * 进入动画这一「帧」的进度：tick 进度 + partialTick 细分。
     * 位置必须按帧插值，否则机位只有 20Hz 的步子，60/144 帧下看起来就是一抖一抖的。
     */
    private static float entryProgress(float partialTick) {
        return Mth.clamp(entryBlend + entryStep() * partialTick, 0.0F, 1.0F);
    }

    /**
     * 进入动画的曲线：起步就往外退（前段快），末端减速贴到环绕位。
     * 用 1-(1-x)^1.5 的 ease-out，比 smoothstep 的起手更快一点。
     */
    private static double entryEase(float progress) {
        double x = Mth.clamp(progress, 0.0F, 1.0F);
        return 1.0D - Math.pow(1.0D - x, 1.5D);
    }

    private static float approach(float value, float target, float step) {
        if (value < target) {
            return Math.min(target, value + step);
        }
        if (value > target) {
            return Math.max(target, value - step);
        }
        return value;
    }

    /** 0 = 眼前，1 = 环境，2 = 环绕角色。 */
    private static int currentPhase() {
        double frontTicks = CinematicViewConfig.frontLookEnabled()
                ? CinematicViewConfig.frontLookSeconds() * 20.0D
                : 0.0D;
        double envTicks = CinematicViewConfig.environmentLook() ? CinematicViewConfig.environmentLookSeconds() * 20.0D : 0.0D;
        double selfTicks = CinematicViewConfig.selfLookSeconds() * 20.0D;
        double cycle = frontTicks + envTicks + selfTicks;
        if (cycle <= 0.0D) {
            return 2;
        }
        double phase = activeTicks % cycle;
        if (phase < frontTicks) {
            return 0;
        }
        if (phase < frontTicks + envTicks) {
            return 1;
        }
        return 2;
    }

    /** 键位按下、鼠标位移、视角变化都算“有人在操作”。 */
    private static boolean isInputActive(Minecraft mc, LocalPlayer player) {
        KeyMapping[] mappings = mc.options.keyMappings;
        if (mappings != null) {
            for (KeyMapping mapping : mappings) {
                if (mapping != null && mapping.isDown()) {
                    rememberView(player);
                    rememberMouse(mc);
                    return true;
                }
            }
        }

        double mouseX = mc.mouseHandler.xpos();
        double mouseY = mc.mouseHandler.ypos();
        boolean mouseMoved = !Double.isNaN(lastMouseX)
                && (Math.abs(mouseX - lastMouseX) > 0.5D || Math.abs(mouseY - lastMouseY) > 0.5D);

        float yaw = player.getYRot();
        float pitch = player.getXRot();
        boolean viewMoved = !Float.isNaN(lastYaw)
                && (Math.abs(Mth.wrapDegrees(yaw - lastYaw)) > 0.05F || Math.abs(pitch - lastPitch) > 0.05F);

        lastMouseX = mouseX;
        lastMouseY = mouseY;
        lastYaw = yaw;
        lastPitch = pitch;

        return mouseMoved || viewMoved;
    }

    private static void rememberView(LocalPlayer player) {
        lastYaw = player.getYRot();
        lastPitch = player.getXRot();
    }

    private static void rememberMouse(Minecraft mc) {
        lastMouseX = mc.mouseHandler.xpos();
        lastMouseY = mc.mouseHandler.ypos();
    }

    private static boolean canEnter(Minecraft mc, LocalPlayer player) {
        return canEnter(mc, player, false);
    }

    private static boolean canEnter(Minecraft mc, LocalPlayer player, boolean allowInBedScreen) {
        if (!CinematicViewConfig.enabled()) {
            return false;
        }
        if (player.isSpectator() || player.isDeadOrDying()) {
            return false;
        }
        Screen screen = mc.gui.screen();
        if (screen != null
                && !(allowInBedScreen
                        && (screen instanceof InBedChatScreen || isWorkstationScreen(screen)))) {
            return false;
        }
        if (CinematicViewConfig.exitOnDamage() && player.hurtTime > 0) {
            return false;
        }
        if (CinematicViewConfig.safeMode() && player.getHealth() <= 8.0F) {
            return false;
        }
        return true;
    }

    private static boolean shouldForceExit(Minecraft mc, LocalPlayer player) {
        if (!CinematicViewConfig.enabled()) {
            return true;
        }
        if (player.isSpectator() || player.isDeadOrDying()) {
            return true;
        }
        if (CinematicViewConfig.exitOnDamage() && player.hurtTime > 0) {
            return true;
        }
        if (CinematicViewConfig.safeMode() && player.getHealth() <= 8.0F) {
            return true;
        }
        return false;
    }

    private static void beginEnter(Minecraft mc, LocalPlayer player) {
        beginEnter(mc, player, false, false);
    }

    private static void beginEnter(Minecraft mc, LocalPlayer player, boolean fromSleep) {
        beginEnter(mc, player, fromSleep, false);
    }

    private static void beginEnter(Minecraft mc, LocalPlayer player, boolean fromSleep, boolean fromWorkstation) {
        active = true;
        MuoniumWorldLyrics.hide();
        sleepMode = fromSleep;
        workstationMode = fromWorkstation;
        workstationPos = fromWorkstation ? currentBlockTarget(mc, player) : null;
        CinematicEntityBoost.pin(mc);
        if (!fromSleep && !fromWorkstation) {
            // 正式切镜那一刻再确认一次，避免预判后这一秒内环境变了
            boolean night = isNightWorld(mc);
            firefliesOn = CinematicViewConfig.firefliesEnabled() && night;
            LOGGER.info("[cinematicview] 萤火虫判定：黑夜={} 时刻={} 启用={}",
                    night, mc.level == null ? -1L : mc.level.getOverworldClockTime() % 24000L, firefliesOn);
        } else {
            firefliesOn = false;
        }
        if (!fromWorkstation) {
            // 工作方块界面是玩家自己开的，不锁渲染距离，免得改设置后没生效
            CinematicRenderGuard.pin(mc);
        }
        weight = Math.max(weight, 0.001F);
        orbitDegrees = initialOrbitAngle(player);
        activeTicks = 0;
        // 每次进入都从「环绕玩家」开始，4 秒后再随机切到其他分镜
        shotType = 0;
        shotTicks = 0;
        shotCenter = null;
        shotStartMillis = 0L;
        shotBlendFrom = null;
        shotBlendFromLook = null;
        entryBlend = !fromWorkstation ? 0.0F : 1.0F;
        environmentBlend = 0.0F;
        frontBlend = 0.0F;

        if (fromSleep) {
            // 睡觉时原版会弹「起床」界面，电影视角里把它收掉，改用 Shift 起床
            if (mc.gui.screen() instanceof InBedChatScreen) {
                mc.gui.setScreen(null);
            }
        }

        if (!mc.gui.hud.isHidden()) {
            mc.gui.hud.toggle();
            hudHiddenByMod = true;
        }

        if (CinematicViewConfig.showPlayerModel()) {
            CameraType current = mc.options.getCameraType();
            if (current != CameraType.THIRD_PERSON_BACK) {
                savedCameraType = current;
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
        }
    }

    /**
     * 起始机位放在玩家正前方（顺着视线的方向），不再从背后起镜：
     * 进入动画就不必绕到脑后，退出时也不会出现「后脑勺」那一镜。
     */
    private static float initialOrbitAngle(LocalPlayer player) {
        float yawRad = (float) Math.toRadians(player.getYRot());
        double dx = -Math.sin(yawRad);
        double dz = Math.cos(yawRad);
        return (float) (Math.toDegrees(Math.atan2(dz, dx)));
    }

    /**
     * 这些原版菜单就是「工作方块」：合成台、熔炉系、铁砧、附魔台、酿造台、锻造台、制图台、织布机、切石机、砂轮。
     * 必须按菜单类判断，不能用 getType()：玩家背包 InventoryMenu 这类没有注册类型的菜单，
     * getType() 会直接抛 UnsupportedOperationException（曾因此在开背包时崩游戏）。
     */
    private static boolean isWorkstationMenu(AbstractContainerMenu menu) {
        return menu instanceof CraftingMenu
                || menu instanceof ChestMenu
                || menu instanceof ShulkerBoxMenu
                || menu instanceof HopperMenu
                || menu instanceof DispenserMenu
                || menu instanceof FurnaceMenu
                || menu instanceof BlastFurnaceMenu
                || menu instanceof SmokerMenu
                || menu instanceof AnvilMenu
                || menu instanceof EnchantmentMenu
                || menu instanceof BrewingStandMenu
                || menu instanceof SmithingMenu
                || menu instanceof CartographyTableMenu
                || menu instanceof LoomMenu
                || menu instanceof StonecutterMenu
                || menu instanceof GrindstoneMenu;
    }

    private static boolean isWorkstationScreen(Screen screen) {
        try {
            if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
                return false;
            }
            return isWorkstationMenu(containerScreen.getMenu());
        } catch (Throwable throwable) {
            return false;
        }
    }

    /** 刚交互过的方块（工作方块）位置，取不到就退回玩家面前的点。 */
    private static BlockPos currentBlockTarget(Minecraft mc, LocalPlayer player) {
        HitResult hit = mc.hitResult;
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos();
        }
        double reach = 3.0D;
        float yawRad = (float) Math.toRadians(player.getYRot());
        Vec3 eye = player.getEyePosition(1.0F);
        BlockPos fallback = BlockPos.containing(
                eye.x - Math.sin(yawRad) * reach,
                eye.y - 0.6D,
                eye.z + Math.cos(yawRad) * reach);
        return fallback;
    }

    /** 本次电影视角是否由工作方块界面触发（黑边不叠在 UI 上）。 */
    public static boolean workstationCinematic() {
        return workstationMode;
    }

    /** 客户端主动发送「停止睡觉」，等价于原版起床按钮。 */
    private static void requestWakeUp(LocalPlayer player) {
        if (player.connection == null) {
            return;
        }
        player.connection.send(new ServerboundPlayerCommandPacket(
                player, ServerboundPlayerCommandPacket.Action.STOP_SLEEPING));
    }

    private static void beginExit(Minecraft mc) {
        if (active) {
            exitFrom = lastCamera != null
                    ? new Vec3(lastCamera.x(), lastCamera.y(), lastCamera.z())
                    : (mc.player == null ? null : mc.player.getEyePosition(1.0F));
        }
        active = false;
    }

    private static void finishExit(Minecraft mc) {
        MuoniumWorldLyrics.restore();
        CinematicRenderGuard.release(mc);
        CinematicEntityBoost.release(mc);
        if (hudHiddenByMod) {
            if (mc.gui.hud.isHidden()) {
                mc.gui.hud.toggle();
            }
            hudHiddenByMod = false;
        }
        if (savedCameraType != null) {
            mc.options.setCameraType(savedCameraType);
            savedCameraType = null;
        }
        sleepMode = false;
        workstationMode = false;
        workstationPos = null;
        workstationScreenTicks = 0;
        wakeKeyWasDown = false;
        lastCamera = null;
        exitFrom = null;
        firefliesOn = false;
        preChecked = false;
    }

    private static void resetAll(Minecraft mc) {
        if (weight > 0.0F || active) {
            weight = 0.0F;
            active = false;
            finishExit(mc);
        }
        renderWeight = 0.0F;
        idleTicks = 0;
        lastMouseX = Double.NaN;
        lastMouseY = Double.NaN;
        lastYaw = Float.NaN;
        lastPitch = Float.NaN;
        lastCamera = null;
        shotType = 0;
        shotTicks = 0;
        shotCenter = null;
        shotStartMillis = 0L;
        shotBlendFrom = null;
        shotBlendFromLook = null;
    }

    // ------------------------------------------------------------------
    // 每帧写入 Camera
    // ------------------------------------------------------------------

    public static void applyCamera(Camera camera, CameraAccessor accessor, float partialTick) {
        float step = transitionStep();
        float frameWeight = weight;
        if (active) {
            frameWeight = Math.min(1.0F, frameWeight + step * partialTick);
        } else if (frameWeight > 0.0F) {
            frameWeight = Math.max(0.0F, frameWeight - step * partialTick);
        }
        renderWeight = frameWeight;

        if (frameWeight <= 0.0001F) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) {
            return;
        }

        float t = smoothstep(frameWeight);
        Vec3 eye = player.getEyePosition(partialTick);

        float viewYawRad = (float) Math.toRadians(player.getViewYRot(partialTick));
        double fx = -Math.sin(viewYawRad);
        double fz = Math.cos(viewYawRad);

        double radius = CinematicViewConfig.orbitRadius();
        double height = CinematicViewConfig.cameraHeight();
        if (sleepMode) {
            // 睡觉时人躺在床上，四周多是床头/墙，机位收近一点避免钻墙
            radius = Math.min(radius, CinematicViewConfig.sleepOrbitRadius());
            height = Math.min(height, 0.6D);
        }

        double angle = Math.toRadians(orbitDegrees
                + CinematicViewConfig.orbitSpeed() * 0.05D * partialTick);
        double drift = CinematicViewConfig.sway() * Math.sin((player.tickCount + partialTick) / 38.0D);

        // 不做方块规避：机位严格按配置的半径绕圈，允许镜头穿过方块，
        // 这样绕着墙角、走廊转的时候画面是连续顺滑的，不会为了躲墙来回抽。
        // 唯一机位：绕玩家转圈，视线始终对着玩家
        Vec3 orbitPos = new Vec3(
                eye.x + Math.cos(angle) * radius,
                eye.y + height + drift,
                eye.z + Math.sin(angle) * radius);
        Vec3 faceTarget = eye.add(0.0D, 0.25D, 0.0D);

        Vec3 position = eye;
        Vec3 lookAt = faceTarget;
        float aimWeight = t;

        // 分镜目标机位：默认环绕玩家，切到生物分镜时换中心点
        Vec3 shotPos = orbitPos;
        Vec3 shotLook = faceTarget;
        if (active && !entryRunning() && !workstationMode && !sleepMode
                && shotType == 1 && shotCenter != null) {
            Vec3 center = shotCenter;
            shotPos = new Vec3(
                    center.x + Math.cos(angle) * SHOT_ENTITY_RADIUS,
                    center.y + SHOT_ENTITY_HEIGHT + drift,
                    center.z + Math.sin(angle) * SHOT_ENTITY_RADIUS);
            shotLook = center;
        } else if (active && !entryRunning() && workstationMode && workstationPos != null) {
            // 工作方块模式：机位贴在头部右后方，画面里同时有玩家和工作方块
            Vec3 ws = workstationRig(player, eye, workstationPos);
            shotPos = ws;
            shotLook = new Vec3(
                    (eye.x + workstationPos.getX() + 0.5D) * 0.5D,
                    (eye.y + 0.35D + (workstationPos.getY() + 0.5D)) * 0.5D,
                    (eye.z + workstationPos.getZ() + 0.5D) * 0.5D);
        }

        if (entryRunning()) {
            // 进入动画：正对脸部起镜，沿外推弧线退到环绕机位，全程看脸
            double p = entryEase(entryProgress(partialTick));
            Vec3 faceStart = new Vec3(
                    eye.x + fx * CinematicViewConfig.entryFaceDistance(),
                    eye.y + 0.10D,
                    eye.z + fz * CinematicViewConfig.entryFaceDistance());
            Vec3 ctrl = new Vec3(
                    faceStart.x + fx * 1.8D,
                    faceStart.y + 0.75D,
                    faceStart.z + fz * 1.8D);
            double u = 1.0D - p;
            position = new Vec3(
                    u * u * faceStart.x + 2.0D * u * p * ctrl.x + p * p * orbitPos.x,
                    u * u * faceStart.y + 2.0D * u * p * ctrl.y + p * p * orbitPos.y,
                    u * u * faceStart.z + 2.0D * u * p * ctrl.z + p * p * orbitPos.z);
            aimWeight = 1.0F;
        } else if (!active) {
            Vec3 from = exitFrom != null ? exitFrom : orbitPos;
            // 退出动画：从当前机位沿直线收回眼部，速度是进入时的两倍，
            // 视线同时从脸部平滑交还给玩家自己的朝向，最后一帧正好落在眼睛上，不跳变。
            float exitT = Math.min(1.0F, t * 2.0F);
            position = eye.lerp(from, exitT);
            aimWeight = exitT;
        } else {
            if (workstationMode && workstationPos != null && t < 0.999F) {
                // 工作方块切镜：机位先贴着右侧横向移出，从右耳擦身而过，
                // 不从脸部/眼位直接后退，避免镜头穿过头部模型。
                float e = smoothstep(t);
                Vec3 ctrl = new Vec3(
                        eye.x - fz * 1.35D,
                        eye.y - 0.05D,
                        eye.z + fx * 1.35D);
                double u = 1.0D - e;
                position = new Vec3(
                        u * u * eye.x + 2.0D * u * e * ctrl.x + e * e * shotPos.x,
                        u * u * eye.y + 2.0D * u * e * ctrl.y + e * e * shotPos.y,
                        u * u * eye.z + 2.0D * u * e * ctrl.z + e * e * shotPos.z);
                Vec3 ownLook = new Vec3(eye.x + fx * 8.0D, eye.y + 0.2D, eye.z + fz * 8.0D);
                lookAt = ownLook.lerp(shotLook, e);
            } else {
                Vec3 base = eye.lerp(shotPos, t);
                double blend = shotBlendProgress();
                if (blend < 1.0D && shotBlendFrom != null) {
                    float e = smoothstep((float) blend);
                    position = shotBlendFrom.lerp(base, e);
                    lookAt = shotBlendFromLook.lerp(shotLook, e);
                } else {
                    position = base;
                    lookAt = shotLook;
                }
            }
        }

        double dx = lookAt.x - position.x;
        double dy = lookAt.y - position.y;
        double dz = lookAt.z - position.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);

        float targetYaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float targetPitch = (float) (-Math.toDegrees(Math.atan2(dy, Math.max(horizontal, 0.0001D))));
        targetPitch = Math.max(-89.0F, Math.min(89.0F, targetPitch));

        float playerYaw = player.getViewYRot(partialTick);
        float playerPitch = player.getViewXRot(partialTick);

        float yaw = playerYaw + Mth.wrapDegrees(targetYaw - playerYaw) * aimWeight;
        float pitch = Mth.lerp(aimWeight, playerPitch, targetPitch);

        accessor.cinematicview$setPosition(position);
        accessor.cinematicview$setRotation(yaw, pitch);

        lastCamera = new CameraSnapshot(position.x, position.y, position.z, yaw, pitch, camera.getFov());
    }

    /** 供黑边渲染使用的淡入淡出系数。 */
    public static float overlayWeight() {
        return smoothstep(renderWeight);
    }

    /** 聊天字幕是否应该出现（挂机 / 睡觉的电影视角，工作方块界面除外）。 */
    public static boolean subtitlesActive() {
        return active && weight > 0.0F && !workstationMode;
    }

    /** 萤火虫是否应该出现在画面上。 */
    public static boolean firefliesActive() {
        return active && firefliesOn && weight > 0.0F;
    }

    /** 进入电影视角后在频道里持续显示的时间（tick），供萤火虫做延迟淡入。 */
    public static int cinematicTicks() {
        return activeTicks;
    }

    /** 世界是否处在黑夜：直接用世界时钟 13000–23000（日落之后到日出之前）。 */
    private static boolean isNightWorld(Minecraft mc) {
        if (mc.level == null) {
            return false;
        }
        long time = mc.level.getOverworldClockTime() % 24000L;
        if (time < 0L) {
            time += 24000L;
        }
        return time >= 13000L && time <= 23000L;
    }

    /** 本次电影视角是否由睡觉触发（供头顶 ZZZ 与「起床」界面抑制使用）。 */
    public static boolean sleepCinematic() {
        return sleepMode;
    }

    /** 角度插值，按最短路径走，避免 359°→0° 时整圈甩过去。 */
    private static float lerpAngle(float from, float to, float delta) {
        return from + Mth.wrapDegrees(to - from) * delta;
    }

    private static float smoothstep(float value) {
        float x = Mth.clamp(value, 0.0F, 1.0F);
        return x * x * (3.0F - 2.0F * x);
    }
}

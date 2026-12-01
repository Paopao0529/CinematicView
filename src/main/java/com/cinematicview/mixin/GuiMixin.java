package com.cinematicview.mixin;

import com.cinematicview.CinematicCameraController;
import com.cinematicview.CinematicLetterbox;
import com.cinematicview.CinematicFireflies;
import com.cinematicview.CinematicSleepText;
import com.cinematicview.CinematicSubtitles;
import com.cinematicview.CinematicLyrics;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在整块 GUI 渲染状态提取完之后再叠加电影黑边与头顶 ZZZ。
 * 另外在睡觉电影视角期间，拦掉原版每 tick 自动弹出的「起床」界面（InBedChatScreen）。
 */
@Mixin(Gui.class)
public abstract class GuiMixin {

    @Shadow
    @Final
    private GuiRenderState guiRenderState;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "extractRenderState(Lnet/minecraft/client/DeltaTracker;ZZ)V", at = @At("RETURN"))
    private void cinematicview$renderLetterbox(DeltaTracker deltaTracker, boolean renderHud, boolean renderDebug,
                                               CallbackInfo ci) {
        CinematicLetterbox.render(this.guiRenderState, this.minecraft);
        CinematicSleepText.render(this.guiRenderState, this.minecraft);
        CinematicFireflies.render(this.guiRenderState, this.minecraft);
        CinematicSubtitles.render(this.guiRenderState, this.minecraft);
        CinematicLyrics.render(this.guiRenderState, this.minecraft);
    }

    @Redirect(method = "tick()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/ChatComponent;openScreen("
                            + "Lnet/minecraft/client/gui/components/ChatComponent$ChatMethod;"
                            + "Lnet/minecraft/client/gui/screens/ChatScreen$ChatConstructor;)V"))
    private static void cinematicview$skipInBedScreen(ChatComponent chat, ChatComponent.ChatMethod method,
                                                      ChatScreen.ChatConstructor<?> constructor) {
        if (CinematicCameraController.sleepCinematic()) {
            return;
        }
        chat.openScreen(method, constructor);
    }
}

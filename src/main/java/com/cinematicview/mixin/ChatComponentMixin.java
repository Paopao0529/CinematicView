package com.cinematicview.mixin;

import com.cinematicview.CinematicSubtitles;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 只截玩家发言（GuiMessageSource.PLAYER）给电影字幕用，系统消息与公告一律跳过。
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"))
    private void cinematicview$capture(Component content, MessageSignature signature, GuiMessageSource source,
                                       GuiMessageTag tag, CallbackInfo ci) {
        if (source == GuiMessageSource.PLAYER) {
            CinematicSubtitles.push(content);
        }
    }
}

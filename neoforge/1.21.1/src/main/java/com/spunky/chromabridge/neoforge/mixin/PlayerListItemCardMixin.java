package com.spunky.chromabridge.neoforge.mixin;

import com.spunky.chromabridge.neoforge.ChromaBridgeNeoForge;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class PlayerListItemCardMixin {
    @Inject(method = "broadcastChatMessage(Lnet/minecraft/network/chat/PlayerChatMessage;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/network/chat/ChatType$Bound;)V",
        at = @At("TAIL"), require = 1)
    private void chromabridge$relayLinkedItems(PlayerChatMessage message, ServerPlayer player,
                                                ChatType.Bound bound, CallbackInfo callback) {
        ChromaBridgeNeoForge.relayChatItemCards(player, message.decoratedContent());
    }
}

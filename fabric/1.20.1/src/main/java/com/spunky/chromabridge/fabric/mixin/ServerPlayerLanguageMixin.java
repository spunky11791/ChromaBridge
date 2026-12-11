package com.spunky.chromabridge.fabric.mixin;

import com.spunky.chromabridge.fabric.PlayerLanguages;
import net.minecraft.network.protocol.game.ServerboundClientInformationPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class ServerPlayerLanguageMixin {
    @Inject(method = "updateOptions", at = @At("HEAD"))
    private void chromabridge$rememberLanguage(ServerboundClientInformationPacket packet, CallbackInfo callback) {
        PlayerLanguages.remember(((ServerPlayer) (Object) this).getUUID(), packet.language());
    }
}

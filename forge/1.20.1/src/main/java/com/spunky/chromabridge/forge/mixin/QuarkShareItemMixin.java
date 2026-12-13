package com.spunky.chromabridge.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.spunky.chromabridge.forge.ChromaBridgeForge;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

@Pseudo
@Mixin(targets = "org.violetmoon.quark.base.network.message.ShareItemC2SMessage", remap = false)
abstract class QuarkShareItemMixin {
    @Shadow
    public ItemStack toShare;

    @Inject(
        method = "lambda$receive$0",
        at = @At(
            value = "INVOKE",
            target = "Lorg/violetmoon/zeta/network/ZetaNetworkHandler;sendToAllPlayers(Lorg/violetmoon/zeta/network/IZetaMessage;Lnet/minecraft/server/MinecraftServer;)V",
            shift = At.Shift.BEFORE,
            remap = false
        ),
        remap = false,
        require = 1
    )
    private void chromabridge$relaySharedItem(ServerPlayer player, CallbackInfo callback) {
        ChromaBridgeForge.relayQuarkItem(player, toShare);
    }
}

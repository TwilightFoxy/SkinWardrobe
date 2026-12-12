package com.twily.skinwardrobe.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.authlib.GameProfile;
import com.twily.skinwardrobe.skin.PlayerSkinService;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

// Vanilla builds these entries for both sides of a join, including late observers.
@Mixin(ClientboundPlayerInfoUpdatePacket.Entry.class)
public abstract class PlayerInfoEntryMixin {
    @ModifyExpressionValue(method = "<init>(Lnet/minecraft/server/level/ServerPlayer;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getGameProfile()Lcom/mojang/authlib/GameProfile;"))
    private static GameProfile skinwardrobe$visibleProfile(GameProfile original, ServerPlayer player) {
        return PlayerSkinService.displayProfile(player, original);
    }
}

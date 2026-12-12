package com.twily.skinwardrobe.network;

import com.mojang.authlib.GameProfile;
import com.twily.skinwardrobe.SkinWardrobe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record SkinUpdatePayload(GameProfile profile) implements CustomPacketPayload {
    public static final Type<SkinUpdatePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(SkinWardrobe.MOD_ID, "skin_update"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkinUpdatePayload> CODEC =
            StreamCodec.composite(ByteBufCodecs.GAME_PROFILE, SkinUpdatePayload::profile, SkinUpdatePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

package com.twily.skinwardrobe.mixin.client;

import java.util.function.Supplier;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(PlayerInfo.class)
public interface PlayerInfoAccessor {
    @Accessor("skinLookup")
    void skinwardrobe$setSkinLookup(Supplier<PlayerSkin> lookup);
}

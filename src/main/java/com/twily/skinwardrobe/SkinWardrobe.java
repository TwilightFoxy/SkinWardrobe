package com.twily.skinwardrobe;

import com.twily.skinwardrobe.command.SkinWardrobeCommands;
import com.twily.skinwardrobe.network.SkinWardrobeNetwork;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SkinWardrobe implements ModInitializer {
    public static final String MOD_ID = "skinwardrobe";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        SkinWardrobeNetwork.registerPayloads();
        SkinWardrobeCommands.registerEvents();
    }
}

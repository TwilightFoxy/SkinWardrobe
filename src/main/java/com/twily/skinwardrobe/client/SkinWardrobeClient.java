package com.twily.skinwardrobe.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.twily.skinwardrobe.SkinWardrobe;
import com.twily.skinwardrobe.network.WardrobeSyncPayload;
import com.twily.skinwardrobe.mixin.client.PlayerInfoAccessor;
import com.twily.skinwardrobe.network.SkinUpdatePayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public final class SkinWardrobeClient implements ClientModInitializer {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(SkinWardrobe.MOD_ID, "main"));
    private static final KeyMapping OPEN_WARDROBE = new KeyMapping(
            "key.skinwardrobe.open",
            InputConstants.KEY_K,
            CATEGORY);
    private static boolean localFolderChecked;

    public SkinWardrobeClient() {
    }

    @Override
    public void onInitializeClient() {
        KeyMappingHelper.registerKeyMapping(OPEN_WARDROBE);
        ClientPlayNetworking.registerGlobalReceiver(WardrobeSyncPayload.TYPE, (payload, context) -> context.client().execute(() -> {
            ClientWardrobeState.update(payload.json(), payload.message());
            if (Minecraft.getInstance().gui.screen() instanceof WardrobeScreen screen) {
                screen.refreshFromServer();
            }
        }));

        ClientPlayNetworking.registerGlobalReceiver(SkinUpdatePayload.TYPE, (payload, context) -> {
            var client = context.client();
            var profile = payload.profile();
            var info = context.player().connection.getPlayerInfo(profile.id());
            if (info != null) {
                // Both the in-world player and the tab list reference this PlayerInfo.
                var lookup = client.getSkinManager().createLookup(profile, !client.isLocalPlayer(profile.id()));
                ((PlayerInfoAccessor) info).skinwardrobe$setSkinLookup(lookup);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientWardrobeState.update("{}", ""));
        ClientTickEvents.END_CLIENT_TICK.register(client -> onClientTick());
    }

    private static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!localFolderChecked) {
            localFolderChecked = true;
            LocalSkinScanner.ensureSkinsDirectory();
            // Migrate only the old O default when vanilla has claimed it for Friends.
            if (minecraft.options.keyFriends.isDefault() && OPEN_WARDROBE.same(minecraft.options.keyFriends)
                    && "key.keyboard.o".equals(OPEN_WARDROBE.saveString())) {
                OPEN_WARDROBE.setKey(OPEN_WARDROBE.getDefaultKey());
                KeyMapping.resetMapping();
            }
        }
        while (OPEN_WARDROBE.consumeClick()) {
            if (minecraft.player != null && minecraft.gui.screen() == null) {
                minecraft.gui.setScreen(new WardrobeScreen(null));
            }
        }
    }
}

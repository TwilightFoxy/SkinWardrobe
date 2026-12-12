package com.twily.skinwardrobe.skin;

import com.google.common.collect.ArrayListMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.twily.skinwardrobe.network.SkinWardrobeNetwork;
import com.twily.skinwardrobe.storage.PlayerWardrobe;
import com.twily.skinwardrobe.storage.WardrobeEntry;
import com.twily.skinwardrobe.storage.WardrobeStorage;
import com.mojang.authlib.SignatureState;
import com.twily.skinwardrobe.network.SkinUpdatePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

public final class PlayerSkinService {
    // All access is on the server thread. New connections never inherit pending requests.
    private static final Map<ServerPlayer, Long> LAST_SIGNED_APPLY = new WeakHashMap<>();
    private static final Map<ServerPlayer, Object> PENDING = new WeakHashMap<>();
    private static final long RATE_LIMIT_MILLIS = 3_000L;

    private PlayerSkinService() {
    }

    public static void setUrl(ServerPlayer player, String url, SkinModel model, boolean save, String requestedName) {
        if (!checkRateLimit(player)) {
            return;
        }

        player.sendSystemMessage(Component.translatable("skinwardrobe.status.working"));
        UUID playerId = player.getUUID();
        MinecraftServer server = player.level().getServer();
        Object request = new Object();
        PENDING.put(player, request);
        SkinDownloader.downloadPng(url)
                .thenCompose(bytes -> MineSkinClient.sign(bytes, model))
                .whenComplete((signedSkin, throwable) -> server.execute(() -> {
                    ServerPlayer onlinePlayer = server.getPlayerList().getPlayer(playerId);
                    if (onlinePlayer != player || !PENDING.remove(player, request)) {
                        return;
                    }
                    if (throwable != null) {
                        onlinePlayer.sendSystemMessage(Component.translatable("skinwardrobe.error.request", MineSkinClient.unwrap(throwable).getMessage()));
                        return;
                    }
                    String name = save ? safeName(requestedName) : "URL skin";
                    WardrobeEntry entry = new WardrobeEntry(name, model, "url", url, signedSkin);
                    applyEntry(onlinePlayer, entry, save);
                    onlinePlayer.sendSystemMessage(Component.translatable("skinwardrobe.status.applied"));
                }));
    }

    public static void setSigned(ServerPlayer player, WardrobeEntry entry, boolean save) {
        if (!checkRateLimit(player)) {
            return;
        }
        SignedSkin skin = entry.signedSkin();
        if (!skin.isComplete() || skin.value().length() > 8192 || skin.signature().length() > 1024) {
            throw new IllegalArgumentException("Invalid skin data");
        }
        var textures = player.level().getServer().services().sessionService()
                .unpackTextures(new Property("textures", skin.value(), skin.signature()));
        if (textures.skin() == null || textures.signatureState() != SignatureState.SIGNED) {
            throw new IllegalArgumentException("Invalid skin signature");
        }
        applyEntry(player, entry, save);
        player.sendSystemMessage(Component.translatable("skinwardrobe.status.applied"));
    }

    public static void useSaved(ServerPlayer player, String name) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        WardrobeEntry entry = wardrobe.entries.get(WardrobeStorage.key(name));
        if (entry == null) {
            player.sendSystemMessage(Component.translatable("skinwardrobe.error.not_found", name));
            return;
        }
        applyEntry(player, entry.copyAsActive(), false);
        player.sendSystemMessage(Component.translatable("skinwardrobe.status.applied"));
    }

    public static void deleteSaved(ServerPlayer player, String name) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        WardrobeEntry removed = wardrobe.entries.remove(WardrobeStorage.key(name));
        if (removed == null) {
            player.sendSystemMessage(Component.translatable("skinwardrobe.error.not_found", name));
            return;
        }
        WardrobeStorage.save(player.level().getServer());
        SkinWardrobeNetwork.sync(player);
        player.sendSystemMessage(Component.translatable("skinwardrobe.status.deleted", removed.name));
    }

    public static void reset(ServerPlayer player) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        PENDING.remove(player);
        wardrobe.active = null;
        WardrobeStorage.save(player.level().getServer());
        refreshPlayer(player);
        SkinWardrobeNetwork.sync(player);
        player.sendSystemMessage(Component.translatable("skinwardrobe.status.reset"));
    }

    public static void sendCurrent(ServerPlayer player) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        if (wardrobe.active == null) {
            player.sendSystemMessage(Component.translatable("skinwardrobe.current.none"));
        } else {
            player.sendSystemMessage(Component.translatable(
                    "skinwardrobe.current.active",
                    wardrobe.active.name,
                    wardrobe.active.model,
                    wardrobe.entries.size()));
        }
    }

    public static void sendList(ServerPlayer player) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        if (wardrobe.entries.isEmpty()) {
            player.sendSystemMessage(Component.translatable("skinwardrobe.list.empty"));
            return;
        }
        player.sendSystemMessage(Component.translatable("skinwardrobe.list.header", wardrobe.entries.size()));
        for (WardrobeEntry entry : wardrobe.entries.values()) {
            player.sendSystemMessage(Component.literal("- " + entry.name + " [" + entry.model + "]"));
        }
    }

    private static void applyEntry(ServerPlayer player, WardrobeEntry entry, boolean save) {
        PlayerWardrobe wardrobe = WardrobeStorage.get(player.level().getServer(), player.getUUID());
        PENDING.remove(player);
        WardrobeEntry active = entry.copyAsActive();
        wardrobe.active = active;
        if (save) {
            String validated = WardrobeStorage.validateName(entry.name);
            entry.name = validated;
            entry.updatedAt = System.currentTimeMillis();
            wardrobe.entries.put(WardrobeStorage.key(validated), entry);
        }
        WardrobeStorage.save(player.level().getServer());
        refreshPlayer(player);
        SkinWardrobeNetwork.sync(player);
    }

    // Change the visible texture only. The login profile stays intact for reset and respawn.
    public static GameProfile displayProfile(ServerPlayer player, GameProfile original) {
        WardrobeEntry active = WardrobeStorage.get(player.level().getServer(), original.id()).active;
        if (active == null || !active.signedSkin().isComplete()) {
            return original;
        }
        var properties = ArrayListMultimap.create(original.properties());
        properties.removeAll("textures");
        properties.put("textures", new Property("textures", active.value, active.signature));
        return new GameProfile(original.id(), original.name(), new PropertyMap(properties));
    }

    private static void refreshPlayer(ServerPlayer player) {
        var update = new SkinUpdatePayload(displayProfile(player, player.getGameProfile()));
        for (ServerPlayer viewer : player.level().getServer().getPlayerList().getPlayers()) {
            if (ServerPlayNetworking.canSend(viewer, SkinUpdatePayload.TYPE)) {
                ServerPlayNetworking.send(viewer, update);
            } else {
                viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(player.getUUID())));
                viewer.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(player)));
            }
        }
    }

    private static boolean checkRateLimit(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long previous = LAST_SIGNED_APPLY.get(player);
        if (previous != null && now - previous < RATE_LIMIT_MILLIS) {
            long seconds = Math.max(1L, (RATE_LIMIT_MILLIS - (now - previous) + 999L) / 1000L);
            player.sendSystemMessage(Component.translatable("skinwardrobe.error.rate_limit", seconds));
            return false;
        }
        LAST_SIGNED_APPLY.put(player, now);
        return true;
    }

    private static String safeName(String requestedName) {
        try {
            return WardrobeStorage.validateName(requestedName == null || requestedName.isBlank() ? "Saved skin" : requestedName);
        } catch (IllegalArgumentException e) {
            return "Saved skin";
        }
    }

}

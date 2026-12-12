package com.twily.skinwardrobe.network;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.twily.skinwardrobe.skin.PlayerSkinService;
import com.twily.skinwardrobe.skin.SignedSkin;
import com.twily.skinwardrobe.skin.SkinModel;
import com.twily.skinwardrobe.storage.WardrobeEntry;
import com.twily.skinwardrobe.storage.WardrobeStorage;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class SkinWardrobeNetwork {
    private static final Gson GSON = new Gson();

    private SkinWardrobeNetwork() {
    }

    public static void registerPayloads() {
        PayloadTypeRegistry.serverboundPlay().register(SkinWardrobeCommandPayload.TYPE, SkinWardrobeCommandPayload.STREAM_CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SkinUpdatePayload.TYPE, SkinUpdatePayload.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(WardrobeSyncPayload.TYPE, WardrobeSyncPayload.STREAM_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SkinWardrobeCommandPayload.TYPE, (payload, context) ->
                context.server().execute(() -> handleCommand(payload, context.player())));
    }

    public static void sync(ServerPlayer player) {
        if (player.connection == null || !ServerPlayNetworking.canSend(player, WardrobeSyncPayload.TYPE)) {
            return;
        }
        ServerPlayNetworking.send(player, new WardrobeSyncPayload(WardrobeStorage.toClientJson(player.level().getServer(), player.getUUID()), ""));
    }

    private static void handleCommand(SkinWardrobeCommandPayload payload, ServerPlayer player) {
        try {
            switch (payload.action()) {
                case "request_sync" -> sync(player);
                case "set_url" -> {
                    JsonObject json = parse(payload.json());
                    PlayerSkinService.setUrl(
                            player,
                            string(json, "url"),
                            SkinModel.parseOrClassic(string(json, "model", "classic")),
                            bool(json, "save"),
                            string(json, "name", "Saved skin"));
                }
                case "set_signed" -> {
                    JsonObject json = parse(payload.json());
                    String name = WardrobeStorage.validateName(string(json, "name", "Local skin"));
                    SkinModel model = SkinModel.parseOrClassic(string(json, "model", "classic"));
                    SignedSkin signedSkin = new SignedSkin(string(json, "value"), string(json, "signature"));
                    WardrobeEntry entry = new WardrobeEntry(name, model, string(json, "sourceType", "local"), string(json, "source", name), signedSkin);
                    PlayerSkinService.setSigned(player, entry, bool(json, "save"));
                }
                case "use" -> PlayerSkinService.useSaved(player, string(parse(payload.json()), "name"));
                case "delete" -> PlayerSkinService.deleteSaved(player, string(parse(payload.json()), "name"));
                case "reset" -> PlayerSkinService.reset(player);
                default -> player.sendSystemMessage(Component.translatable("skinwardrobe.error.bad_action"));
            }
        } catch (IllegalArgumentException | IllegalStateException | com.google.gson.JsonParseException e) {
            player.sendSystemMessage(Component.translatable("skinwardrobe.error.request", e.getMessage()));
        }
    }

    public static String json(Object object) {
        return GSON.toJson(object);
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json == null || json.isBlank() ? "{}" : json).getAsJsonObject();
    }

    private static String string(JsonObject json, String key) {
        return string(json, key, "");
    }

    private static String string(JsonObject json, String key, String fallback) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
    }

    private static boolean bool(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() && json.get(key).getAsBoolean();
    }
}

package com.twily.skinwardrobe.qa;

import com.google.gson.Gson;
import com.google.common.collect.ArrayListMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.blaze3d.platform.InputConstants;
import com.twily.skinwardrobe.client.*;
import com.twily.skinwardrobe.skin.*;
import com.twily.skinwardrobe.storage.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

public final class WardrobeTest implements FabricClientGameTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("WARDROBE PASS " + label);
    }

    private static SignedSkin fixture(String name) throws Exception {
        return new Gson().fromJson(Files.readString(Path.of(name + ".json")), SignedSkin.class);
    }

    @Override public void runTest(ClientGameTestContext c) {
        try {
            if (System.getProperty("skinwardrobe.port") != null) {
                PairTest.guest(c, fixture("61699b2ed3274a019f1e0ea8c3f06bc6"));
                return;
            }
            var a = fixture("069a79f444e94726a5befca90e38aaf5");
            var b = fixture("61699b2ed3274a019f1e0ea8c3f06bc6");
            c.runOnClient(mc -> {
                mc.options.pauseOnLostFocus = false;
                Files.createDirectories(LocalSkinScanner.skinsDirectory());
                for (String id : List.of("alex", "steve", "zuri")) {
                    try (var stream = mc.getResourceManager().open(net.minecraft.resources.Identifier.withDefaultNamespace(
                            "textures/entity/player/wide/" + id + ".png"))) {
                        Files.write(LocalSkinScanner.skinsDirectory().resolve(id + ".png"), stream.readAllBytes());
                    }
                }
            });
            try (var world = c.worldBuilder().adjustSettings(s -> s.setName("SkinWardrobe-QA")).create()) {
                c.waitFor(mc -> mc.player != null && mc.gui.screen() == null, 1200);
                c.waitTicks(15);
                c.getInput().pressKey(InputConstants.KEY_K);
                c.waitForScreen(WardrobeScreen.class);
                check(true, "K opens wardrobe");
                c.waitTicks(15);
                c.takeScreenshot("wardrobe");
                c.runOnClient(mc -> mc.gui.screen().resize(320, 240));
                c.waitTicks(4);
                c.takeScreenshot("compact");
                c.runOnClient(mc -> mc.gui.screen().resize(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()));
                c.waitTicks(3);
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitForScreen(ConfirmScreen.class);
                c.waitTicks(5);
                c.takeScreenshot("confirm");
                c.clickScreenButton("gui.cancel");
                c.waitForScreen(WardrobeScreen.class);
                check(Files.exists(Path.of("skinwardrobe/alex.png")), "cancel keeps PNG");
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitForScreen(ConfirmScreen.class);
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitForScreen(WardrobeScreen.class);
                check(!Files.exists(Path.of("skinwardrobe/alex.png")) && Files.exists(Path.of("skinwardrobe/.trash/alex.png")), "confirm archives PNG");
                c.getInput().pressKey(InputConstants.KEY_ESCAPE);
                c.waitForScreen(null);
                for (boolean signed : new boolean[]{false, true}) {
                    testRemote(c, world.getServer(), signed, a, b);
                }
                world.getServer().runOnServer(s -> {
                    var self = s.getPlayerList().getPlayers().getFirst();
                    PlayerSkinService.setSigned(self, new WardrobeEntry("Saved QA", SkinModel.CLASSIC, "url", "QA", b), true);
                });
                c.waitFor(mc -> ClientWardrobeState.wardrobe().entries.containsKey("saved qa") && mc.player.getSkin().secure()
                        && !mc.player.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(mc.player.getUUID()).body().texturePath()), 1200);
                c.getInput().pressKey(InputConstants.KEY_K);
                c.waitForScreen(WardrobeScreen.class);
                c.waitTicks(8);
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitForScreen(ConfirmScreen.class);
                c.getInput().pressKey(InputConstants.KEY_ESCAPE);
                c.waitForScreen(WardrobeScreen.class);
                check(c.computeOnClient(mc -> ClientWardrobeState.wardrobe().entries.containsKey("saved qa")), "Escape keeps server copy");
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitForScreen(ConfirmScreen.class);
                c.clickScreenButton("screen.skinwardrobe.delete");
                c.waitFor(mc -> !ClientWardrobeState.wardrobe().entries.containsKey("saved qa"));
                check(true, "confirmed server removal");
                c.clickScreenButton("screen.skinwardrobe.reset");
                c.waitFor(mc -> ClientWardrobeState.wardrobe().active == null);
                c.getInput().pressKey(InputConstants.KEY_ESCAPE);
                c.waitForScreen(null);
                if (Boolean.getBoolean("skinwardrobe.pair")) PairTest.host(c, world.getServer(), a);
                check(true, "all tests");
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void testRemote(ClientGameTestContext c, TestServerContext server, boolean signed,
                                   SignedSkin a, SignedSkin b) throws Exception {
        String name = signed ? "SignedTest" : "OfflineTest";
        UUID id = signed ? UUID.randomUUID() : UUIDUtil.createOfflinePlayerUUID(name);
        var props = ArrayListMultimap.<String, Property>create();
        if (signed) props.put("textures", new Property("textures", a.value(), a.signature()));
        GameProfile profile = new GameProfile(id, name, new PropertyMap(props));
        var remote = server.computeOnServer(s -> {
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(s, s.overworld(), profile, cookie.clientInformation());
            new ServerGamePacketListenerImpl(s, new Connection(PacketFlow.SERVERBOUND), player, cookie);
            s.getPlayerList().getPlayers().getFirst().connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(player)));
            return player;
        });
        c.waitFor(mc -> mc.getConnection().getPlayerInfo(id) != null);
        var actor = c.computeOnClient(mc -> new RemotePlayer(mc.level, profile));
        if (signed) c.waitFor(mc -> actor.getSkin().secure() && !actor.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(id).body().texturePath()), 1200);
        var initial = c.computeOnClient(mc -> actor.getSkin().body().texturePath());
        var first = new WardrobeEntry("First", SkinModel.CLASSIC, "local", "first.png", b);
        server.runOnServer(s -> PlayerSkinService.setSigned(remote, first, true));
        c.waitFor(mc -> actor.getSkin().secure() && !actor.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(id).body().texturePath()) && !initial.equals(actor.getSkin().body().texturePath()), 1200);
        var changed = c.computeOnClient(mc -> actor.getSkin().body().texturePath());
        check(c.computeOnClient(mc -> mc.getConnection().getPlayerInfo(id).getSkin().body().texturePath().equals(changed)), name + " tab and model");
        server.runOnServer(s -> {
            var packet = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(remote));
            check(packet.entries().getFirst().profile().properties().get("textures").iterator().next().value().equals(b.value()), name + " late join");
            WardrobeStorage.get(s, id).entries.put("second", new WardrobeEntry("Second", SkinModel.CLASSIC, "local", "second.png", a));
            PlayerSkinService.useSaved(remote, "Second");
        });
        c.waitFor(mc -> actor.getSkin().secure() && !actor.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(id).body().texturePath()) && !changed.equals(actor.getSkin().body().texturePath()), 1200);
        check(true, name + " second change");
        server.runOnServer(s -> PlayerSkinService.reset(remote));
        c.waitFor(mc -> initial.equals(actor.getSkin().body().texturePath()), 1200);
        check(c.computeOnClient(mc -> actor.getSkin().body().texturePath().equals(initial)), name + " reset");
    }
}

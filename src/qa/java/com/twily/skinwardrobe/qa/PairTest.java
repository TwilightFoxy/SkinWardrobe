package com.twily.skinwardrobe.qa;

import com.google.gson.JsonObject;
import com.twily.skinwardrobe.network.SkinWardrobeCommandPayload;
import com.twily.skinwardrobe.skin.SignedSkin;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;

final class PairTest {
    private static void send(SignedSkin skin) {
        JsonObject json = new JsonObject();
        json.addProperty("name", "PairTest");
        json.addProperty("value", skin.value());
        json.addProperty("signature", skin.signature());
        ClientPlayNetworking.send(new SkinWardrobeCommandPayload("set_signed", json.toString()));
    }

    private static AbstractClientPlayer other(ClientGameTestContext c) {
        c.waitFor(mc -> mc.level != null && mc.player != null && mc.level.players().size() == 2, 2400);
        return c.computeOnClient(mc -> mc.level.players().stream().filter(p -> p != mc.player).findFirst().orElseThrow());
    }

    private static void changed(ClientGameTestContext c, AbstractClientPlayer actor, String label) {
        var original = DefaultPlayerSkin.get(actor.getUUID()).body().texturePath();
        c.waitFor(mc -> actor.getSkin().secure() && !actor.getSkin().body().texturePath().equals(original)
                && mc.getConnection().getPlayerInfo(actor.getUUID()).getSkin().body().texturePath().equals(actor.getSkin().body().texturePath()), 1200);
        System.out.println("WARDROBE PASS " + label);
    }

    static void guest(ClientGameTestContext c, SignedSkin skin) {
        int port = Integer.getInteger("skinwardrobe.port");
        c.runOnClient(mc -> {
            mc.options.pauseOnLostFocus = false;
            ConnectScreen.startConnecting(new TitleScreen(), mc, new ServerAddress("127.0.0.1", port),
                    new ServerData("Skin Wardrobe QA", "127.0.0.1:" + port, ServerData.Type.LAN), false, null);
        });
        var host = other(c);
        changed(c, host, "TCP guest sees host skin on join");
        c.runOnClient(mc -> send(skin));
        c.waitFor(mc -> host.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(host.getUUID()).body().texturePath()), 1200);
        System.out.println("WARDROBE PASS TCP guest sees host reset");
        c.runOnClient(mc -> ClientPlayNetworking.send(new SkinWardrobeCommandPayload("reset", "{}")));
        c.waitTicks(25);
        c.runOnClient(mc -> {
            mc.disconnectFromWorld(Component.literal("QA complete"));
            mc.gui.setScreen(new TitleScreen());
        });
        c.waitForScreen(TitleScreen.class);
    }

    static void host(ClientGameTestContext c, TestServerContext server, SignedSkin skin) throws Exception {
        var loopback = InetAddress.getByName("127.0.0.1");
        int port;
        try (var socket = new ServerSocket(0, 1, loopback)) { port = socket.getLocalPort(); }
        server.runOnServer(s -> {
            s.setUsesAuthentication(false);
            s.getConnection().startTcpServerListener(loopback, port);
        });
        // Use the same development classpath but a separate game directory and fresh test identity.
        Path peer = Files.createDirectories(Path.of("../peer").toAbsolutePath().normalize());
        String fixture = "61699b2ed3274a019f1e0ea8c3f06bc6.json";
        Files.copy(Path.of(fixture), peer.resolve(fixture), StandardCopyOption.REPLACE_EXISTING);
        var command = new ArrayList<>(List.of(ProcessHandle.current().info().command().orElseThrow(), "-Xmx2G", "-XX:StackShadowPages=32", "-Xss2m",
                "-Dfabric.client.gametest", "-Dskinwardrobe.port=" + port, "--enable-native-access=ALL-UNNAMED",
                "--sun-misc-unsafe-memory-access=allow", "-Dfile.encoding=UTF-8"));
        java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(arg -> arg.startsWith("-Dfabric.dli.")).forEach(command::add);
        command.addAll(List.of("-cp", System.getProperty("java.class.path"), "net.fabricmc.devlaunchinjector.Main",
                "--width", "854", "--height", "480", "--username", "WardrobeGuest"));
        var process = new ProcessBuilder(command).directory(peer.toFile()).redirectErrorStream(true)
                .redirectOutput(peer.resolve("guest.log").toFile()).start();
        try {
            c.waitTicks(80);
            c.runOnClient(mc -> send(skin));
            c.waitFor(mc -> !process.isAlive() || mc.level.players().size() == 2, 2400);
            if (!process.isAlive()) throw new AssertionError("Guest failed to join, exit " + process.exitValue());
            var guest = other(c);
            changed(c, guest, "TCP host sees guest change");
            c.runOnClient(mc -> ClientPlayNetworking.send(new SkinWardrobeCommandPayload("reset", "{}")));
            c.waitFor(mc -> guest.getSkin().body().texturePath().equals(DefaultPlayerSkin.get(guest.getUUID()).body().texturePath()), 1200);
            System.out.println("WARDROBE PASS TCP host sees guest reset");
            c.waitFor(mc -> !process.isAlive(), 1200);
            if (process.exitValue() != 0) throw new AssertionError("Guest test failed, exit " + process.exitValue());
        } finally {
            if (process.isAlive()) process.destroy();
            server.runOnServer(s -> s.getConnection().stopTcpServerListener());
        }
    }
}

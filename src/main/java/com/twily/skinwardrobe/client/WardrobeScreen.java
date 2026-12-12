package com.twily.skinwardrobe.client;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.Blaze3D;
import com.twily.skinwardrobe.SkinWardrobe;
import com.twily.skinwardrobe.network.SkinWardrobeCommandPayload;
import com.twily.skinwardrobe.skin.MineSkinClient;
import com.twily.skinwardrobe.skin.SignedSkin;
import com.twily.skinwardrobe.skin.SkinDownloader;
import com.twily.skinwardrobe.skin.SkinModel;
import com.twily.skinwardrobe.storage.WardrobeEntry;
import com.twily.skinwardrobe.storage.WardrobeStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

public final class WardrobeScreen extends Screen {
    private static final Component TITLE = label("title");
    private static final int INK = 0xff363538;
    private static final int GOLD = 0xffffdc91;
    private final @Nullable Screen parent;
    private final List<GallerySkin> gallerySkins = new ArrayList<>();
    private final List<PreviewWidget> previews = new ArrayList<>();
    private List<LocalSkinScanner.LocalSkin> localSkins = List.of();
    private SkinModel model = ClientWardrobeSettings.model();
    private EditBox urlBox;
    private EditBox nameBox;
    private Button apply, delete, save;
    private final List<FaceButton> faces = new ArrayList<>();
    private Layout layout;
    private String status = "";
    // A newer selection or reset supersedes a pending MineSkin response, even across screens.
    private static long selectionVersion;
    private int selectedIndex;
    private int direction;
    private long started;
    private boolean syncRequested, userChangedSelection, windowActive = true, busy;

    public WardrobeScreen(@Nullable Screen parent) {
        super(TITLE);
        this.parent = parent;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.skinwardrobe." + key, args);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        releaseTextures();
    }

    private void releaseTextures() {
        for (var skin : localSkins) minecraft.getTextureManager().release(skin.textureId());
        localSkins = List.of();
    }

    @Override
    public void tick() {
        boolean focused = minecraft.isWindowActive();
        if (focused && !windowActive) rebuildWidgets();
        windowActive = focused;
    }

    @Override
    protected void init() {
        String oldUrl = urlBox == null ? "" : urlBox.getValue();
        String oldName = nameBox == null ? "" : nameBox.getValue();
        GallerySkin previous = selected();
        releaseTextures();
        localSkins = LocalSkinScanner.scan();
        rebuildGallery();
        if (previous != null) {
            for (int i = 0; i < gallerySkins.size(); i++) {
                if (gallerySkins.get(i).key().equals(previous.key())) selectedIndex = i;
            }
        }
        applyInitialActiveSelection();
        clampSelection();
        direction = 0;
        layout = Layout.fit(width, height);
        Layout l = layout;
        int x = l.controls(), w = l.controlsWidth(), step = l.step();
        int half = (w - 4) / 2;
        previews.clear();
        // Keep the models inside the recessed display, even at the largest GUI scale.
        boolean neighbors = gallerySkins.size() >= 3 && l.stageWidth() >= 236;
        for (int offset : neighbors ? new int[]{-1, 1, 0} : new int[]{0}) {
            var widget = new PlayerSkinWidget(1, 1, minecraft.getEntityModels(), () -> previewSkinAtOffset(offset));
            previews.add(new PreviewWidget(offset, addRenderableWidget(widget)));
        }
        int navY = l.floor() - 3;
        button(Component.literal("<"), l.stage() + 6, navY, 20, () -> turn(-1)).active = gallerySkins.size() > 1;
        button(Component.literal(">"), l.stage() + l.stageWidth() - 26, navY, 20, () -> turn(1)).active = gallerySkins.size() > 1;
        int y = l.top() + 29;
        addRenderableWidget(CycleButton.builder(value -> label("model." + value.id()), model)
                .withValues(SkinModel.CLASSIC, SkinModel.SLIM)
                .create(x, y, w, 20, label("model"), (button, value) -> {
                    model = value;
                    ClientWardrobeSettings.setModel(value);
                }));
        apply = button(label("install"), x, y + step, half, this::applySelected);
        delete = button(label("delete"), x + half + 4, y + step, w - half - 4, this::confirmDelete);

        int importY = l.floor() - 3 - step * 2;
        faces.clear();
        int slot = l.slotSize();
        for (int i = 0; i < l.columns(); i++) {
            int left = x + (w - slot * l.columns()) / 2 + i * slot;
            faces.add(addRenderableWidget(new FaceButton(left, l.slotY(), slot)));
        }
        updateFaces();
        urlBox = field(x, importY, w, "url", oldUrl, 2048);
        nameBox = field(x, importY + step, w, "name", oldName, 32);
        save = button(label("save_url"), x, importY + step * 2, w, () -> applyUrl(true));
        urlBox.setResponder(value -> updateButtons());
        addRenderableWidget(Button.builder(label("folder"), b -> openFolder())
                .bounds(l.stage(), l.bottom() - 29, l.stageWidth(), 20)
                .tooltip(Tooltip.create(Component.literal(LocalSkinScanner.skinsDirectory().toString()))).build());
        button(label("reset"), x, l.bottom() - 29, half, () -> {
            selectionVersion++;
            send("reset", "{}");
        });
        button(CommonComponents.GUI_DONE, x + half + 4, l.bottom() - 29, w - half - 4, this::onClose);
        updateButtons();
        if (!syncRequested) {
            syncRequested = true;
            send("request_sync", "{}");
        }
    }

    private EditBox field(int x, int y, int width, String key, String value, int limit) {
        var box = addRenderableWidget(new EditBox(font, x, y, width, 20, label(key)));
        box.setMaxLength(limit);
        box.setValue(value);
        box.setHint(label(key + ".hint"));
        return box;
    }

    private Button button(Component text, int x, int y, int width, Runnable action) {
        return addRenderableWidget(Button.builder(text, b -> action.run()).bounds(x, y, width, 20).build());
    }

    private void updateButtons() {
        apply.active = delete.active = !busy && selected() != null;
        save.active = !busy && !urlBox.getValue().isBlank();
    }

    private void openFolder() {
        try {
            Path folder = Files.createDirectories(LocalSkinScanner.skinsDirectory());
            Blaze3D.openPath(folder);
        } catch (IOException | RuntimeException e) {
            status = label("folder_error").getString();
            SkinWardrobe.LOGGER.warn("Could not open skin folder", e);
        }
    }

    public void refreshFromServer() {
        status = ClientWardrobeState.lastMessage();
        rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy != 0 && x >= layout.stage() && x < layout.controls() && y > layout.top() + 28 && y < layout.floor() + 20) {
            turn(dy > 0 ? -1 : 1);
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    private void turn(int delta) {
        if (gallerySkins.size() < 2) return;
        userChangedSelection = true;
        selectedIndex = Math.floorMod(selectedIndex + delta, gallerySkins.size());
        direction = Math.abs(delta) == 1 ? delta : 0;
        started = System.nanoTime();
        updateFaces();
    }

    private void updateFaces() {
        int start = selectedIndex / faces.size() * faces.size();
        for (int i = 0; i < faces.size(); i++) {
            FaceButton button = faces.get(i);
            button.index = start + i;
            button.active = button.index < gallerySkins.size();
            button.setMessage(button.active ? Component.literal(gallerySkins.get(button.index).name()) : CommonComponents.EMPTY);
            button.setTooltip(button.active ? Tooltip.create(button.getMessage()) : null);
        }
    }

    private final class FaceButton extends Button {
        private int index;

        FaceButton(int x, int y, int size) {
            super(x, y, size, size, CommonComponents.EMPTY, button -> {}, DEFAULT_NARRATION);
        }

        @Override public void onPress(net.minecraft.client.input.InputWithModifiers input) {
            if (active && index != selectedIndex) turn(index - selectedIndex);
        }

        @Override protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = getX(), y = getY(), end = getRight(), bottom = getBottom();
            g.fill(x, y, end, bottom, 0xfff8f8f8);
            g.fill(x, y, end - 1, bottom - 1, 0xff393939);
            g.fill(x + 1, y + 1, end - 1, bottom - 1, 0xff818181);
            if (!active) return;
            boolean selected = index == selectedIndex;
            if (selected || isHoveredOrFocused()) {
                g.fill(x + 1, y + 1, end - 1, bottom - 1, selected ? 0xff544837 : 0xffababab);
                g.outline(x + 1, y + 1, getWidth() - 2, getHeight() - 2, selected ? GOLD : 0xffffffff);
            }
            int pad = (getWidth() - 16) / 2;
            PlayerFaceExtractor.extractRenderState(g, gallerySkins.get(index).preview().get(), x + pad, y + pad, 16);
        }
    }

    private void positionModels() {
        float t = Math.min(1f, (System.nanoTime() - started) / 210_000_000f);
        float shift = direction * (1 - t * t * (3 - 2 * t));
        for (var preview : previews) {
            float offset = preview.offset + shift;
            float distance = Math.abs(offset);
            int main = Math.min(layout.floor() - layout.top() - 54, layout.stageWidth() - 14);
            int h = Math.round(main * (1f - .46f * Math.min(1f, distance)));
            if (distance > 1) h = Math.max(1, Math.round(h * (2 - distance)));
            int w = Math.min(h, layout.stageWidth() / 2);
            int dx = Math.round(offset * layout.stageWidth() * (previews.size() > 1 ? .33f : .07f));
            preview.widget.setSize(w, h);
            preview.widget.setPosition(layout.center() + dx - w / 2, layout.floor() - 5 - h - Math.round(12 * distance));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Layout l = layout;
        int x = l.left(), y = l.top(), r = l.right(), b = l.bottom();
        g.fill(x + 2, y + 3, r + 2, b + 3, 0x64000000);
        g.fill(x + 2, y, r - 2, b, 0xff141416);
        g.fill(x, y + 2, r, b - 2, 0xff141416);
        g.fill(x + 1, y + 1, r - 1, b - 1, 0xff565659);
        g.fill(x + 1, y + 1, r - 3, b - 3, 0xfff8f8f8);
        g.fill(x + 3, y + 3, r - 3, b - 3, 0xffc6c6c6);
        g.item(Items.ARMOR_STAND.getDefaultInstance(), x + 8, y + 7);
        g.text(font, TITLE, x + 28, y + 11, INK, false);
        WardrobeEntry active = ClientWardrobeState.wardrobe().active;
        String line = status.isBlank() ? (active == null ? label("active.none") : label("active", active.name)).getString() : status;
        String shortLine = fit(line, r - x - 49 - font.width(TITLE));
        g.text(font, shortLine, r - 11 - font.width(shortLine), y + 11, status.isBlank() ? 0xff294932 : 0xff723912, false);
        if (!shortLine.equals(line) && mouseX > r - 14 - font.width(shortLine) && mouseY >= y + 6 && mouseY < y + 23) {
            g.setTooltipForNextFrame(Component.literal(line), mouseX, mouseY);
        }
        int sx = l.stage(), ex = sx + l.stageWidth(), sy = y + 29, floor = l.floor(), cx = l.center();
        g.fill(sx - 1, sy - 1, ex + 1, floor + 18, 0xfffcfcfc);
        g.fill(sx - 1, sy - 1, ex, floor + 17, 0xff47474a);
        g.fillGradient(sx, sy, ex, floor, 0xff21242b, 0xff505760);
        g.fill(sx, floor - 6, ex, floor + 17, 0xff24262c);
        g.fill(sx, floor - 7, ex, floor - 6, 0xff17191d);
        int plinth = Math.min(48, l.stageWidth() / 4);
        g.fill(cx - plinth, floor - 10, cx + plinth, floor - 6, 0xff393739);
        g.fill(cx - plinth, floor - 11, cx + plinth, floor - 9, 0xffafa08a);
        g.fill(cx - plinth + 3, floor - 13, cx + plinth - 3, floor - 11, 0xffe6d3ac);
        g.fill(cx - plinth / 2, floor - 13, cx + plinth / 2, floor - 11, 0xff8a8072);
        GallerySkin current = selected();
        if (current != null) {
            String counter = (selectedIndex + 1) + " / " + gallerySkins.size();
            g.text(font, counter, ex - 7 - font.width(counter), sy + 7, GOLD);
            g.text(font, fit(current.sourceLabel().getString(), l.stageWidth() - 24 - font.width(counter)), sx + 7, sy + 7, 0xffc3c9cf);
        }
        String caption = current == null ? label("gallery.empty").getString() : current.name();
        g.centeredText(font, fit(caption, l.stageWidth() - 60), cx, floor + 3, 0xffffffff);
        if (l.height() >= 274) heading(g, label("collection"), l.slotY() - 16);
        heading(g, label("import"), l.importHeading());
        positionModels();
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    private void heading(GuiGraphicsExtractor g, Component title, int heading) {
        Layout l = layout;
        int r = l.right();
        g.text(font, title, l.controls(), heading, INK, false);
        int divider = l.controls() + font.width(title) + 6;
        g.fill(divider, heading + 3, r - 10, heading + 4, 0xff848484);
        g.fill(divider, heading + 4, r - 10, heading + 5, 0xffeeeeee);
    }

    private String fit(String text, int width) {
        return font.width(text) <= width ? text : font.plainSubstrByWidth(text, Math.max(0, width - font.width("..."))) + "...";
    }

    private record Layout(int left, int top, int width, int height, int controlsWidth) {
        static Layout fit(int width, int height) {
            int w = Math.min(548, width - 12);
            int h = Math.min(312, height - 12);
            return new Layout((width - w) / 2, (height - h) / 2, w, h, Math.clamp(w * 35 / 100, 130, 182));
        }
        int right() { return left + width; }
        int bottom() { return top + height; }
        int controls() { return right() - controlsWidth - 10; }
        int stage() { return left + 10; }
        int stageWidth() { return controls() - stage() - 10; }
        int center() { return stage() + stageWidth() / 2; }
        int floor() { return bottom() - 54; }
        int importHeading() { return floor() - 3 - 2 * step() - (height >= 274 ? 20 : 13); }
        int columns() { return controlsWidth / 22; }
        int slotSize() { return controlsWidth / columns(); }
        int slotY() {
            int start = top + 29 + step() + 20;
            return start + (importHeading() - start - slotSize() + (height >= 274 ? 18 : 0)) / 2;
        }
        int step() { return Math.clamp((height - 122) / 4, 22, 32); }
    }

    private record PreviewWidget(int offset, PlayerSkinWidget widget) {}

    private void rebuildGallery() {
        this.gallerySkins.clear();
        for (Map.Entry<String, WardrobeEntry> entry : ClientWardrobeState.wardrobe().entries.entrySet()) {
            WardrobeEntry value = entry.getValue();
            if (!hasLocalCopy(value)) {
                this.gallerySkins.add(GallerySkin.saved(entry.getKey(), value, ClientSkinPreview.saved(value)));
            }
        }
        for (LocalSkinScanner.LocalSkin skin : this.localSkins) {
            this.gallerySkins.add(GallerySkin.local(skin, () -> ClientSkinPreview.localSkin(skin, this.model)));
        }
    }

    private boolean hasLocalCopy(WardrobeEntry entry) {
        if (entry == null || entry.sourceType == null) {
            return false;
        }
        if (!entry.sourceType.equals("local") && !entry.sourceType.equals("url")) {
            return false;
        }
        for (LocalSkinScanner.LocalSkin local : this.localSkins) {
            String fileName = local.path().getFileName().toString();
            if (equalsText(fileName, entry.source)) {
                return true;
            }
        }
        return false;
    }

    private void applyInitialActiveSelection() {
        if (this.userChangedSelection) {
            return;
        }
        WardrobeEntry active = ClientWardrobeState.wardrobe().active;
        if (active == null) {
            return;
        }
        for (int i = 0; i < this.gallerySkins.size(); i++) {
            if (matchesActive(this.gallerySkins.get(i), active)) {
                this.selectedIndex = i;
                return;
            }
        }
    }

    private static boolean matchesActive(GallerySkin skin, WardrobeEntry active) {
        if (skin.saved() != null && equalsText(skin.saved().value, active.value) && equalsText(skin.saved().signature, active.signature)) {
            return true;
        }
        if (skin.local() != null) {
            String fileName = skin.local().path().getFileName().toString();
            return equalsText(fileName, active.source) || equalsText(skin.name(), active.name);
        }
        return false;
    }

    private static boolean equalsText(String left, String right) {
        return left != null && right != null && left.equals(right);
    }

    private void applySelected() {
        GallerySkin selected = selected();
        if (selected == null) {
            return;
        }
        if (selected.local() != null) {
            applyLocal(selected.local());
        } else if (selected.saved() != null) {
            selectionVersion++;
            send("use", nameJson(selected.saved().name));
        }
    }

    private void confirmDelete() {
        GallerySkin target = selected();
        if (target == null) return;
        var local = target.local();
        var saved = local == null ? target.saved() : findSavedForLocal(local);
        String prompt = local == null ? "saved" : saved == null ? "local" : "both";
        String file = local == null ? "" : LocalSkinScanner.skinsDirectory().relativize(local.path()).toString();
        Component message = label("confirm." + prompt, file, saved == null ? "" : saved.name);
        minecraft.gui.setScreen(new ConfirmScreen(confirmed -> {
            if (confirmed) {
                try {
                    if (saved != null) {
                        var latest = ClientWardrobeState.wardrobe().entries.get(WardrobeStorage.key(saved.name));
                        if (latest == null || latest.updatedAt != saved.updatedAt || !equalsText(latest.value, saved.value)) {
                            throw new IOException("Saved skin changed");
                        }
                    }
                    if (local != null) LocalSkinScanner.archive(local);
                    if (saved != null) send("delete", nameJson(saved.name));
                    status = Component.translatable("skinwardrobe.status.deleted", target.name()).getString();
                } catch (IOException e) {
                    status = label("delete_error").getString();
                    SkinWardrobe.LOGGER.warn("Could not remove skin", e);
                }
            }
            minecraft.gui.setScreen(this);
        }, label("confirm.title", fit(target.name(), width - 146)), message, label("delete"), CommonComponents.GUI_CANCEL) {
            @Override
            protected void setInitialFocus() {
                setInitialFocus(noButton);
            }
        });
    }

    private WardrobeEntry findSavedForLocal(LocalSkinScanner.LocalSkin skin) {
        String fileName = skin.path().getFileName().toString();
        for (WardrobeEntry entry : ClientWardrobeState.wardrobe().entries.values()) {
            if (entry.sourceType != null
                    && (entry.sourceType.equals("local") || entry.sourceType.equals("url"))
                    && equalsText(fileName, entry.source)) {
                return entry;
            }
        }
        return null;
    }

    private void applyUrl(boolean save) {
        String url = this.urlBox.getValue().trim();
        String name = this.nameBox.getValue().isBlank() ? "URL skin" : this.nameBox.getValue().trim();
        try {
            WardrobeStorage.validateName(name);
        } catch (IllegalArgumentException e) {
            status = label("name_error").getString();
            return;
        }
        SkinModel selectedModel = this.model;
        this.status = Component.translatable("skinwardrobe.status.working").getString();
        long request = ++selectionVersion;
        var connection = minecraft.getConnection();
        busy = true;
        updateButtons();
        SkinDownloader.downloadPng(url)
                .thenCompose(bytes -> MineSkinClient.sign(bytes, selectedModel).thenApply(signedSkin -> new DownloadedSkin(bytes, signedSkin)))
                .whenComplete((downloaded, throwable) -> Minecraft.getInstance().execute(() -> {
                    busy = false;
                    updateButtons();
                    if (minecraft.getConnection() != connection || selectionVersion != request) return;
                    if (throwable != null) {
                        this.status = MineSkinClient.unwrap(throwable).getMessage();
                        return;
                    }
                    try {
                        Path savedPath = LocalSkinScanner.saveDownloaded(name, downloaded.bytes());
                        sendSigned(name, selectedModel, "local", savedPath.getFileName().toString(), downloaded.signedSkin(), save);
                        if (minecraft.gui.screen() == this) {
                            urlBox.setValue("");
                            nameBox.setValue("");
                            rebuildWidgets();
                            for (int i = 0; i < gallerySkins.size(); i++) {
                                if (gallerySkins.get(i).key().equals(savedPath.toString())) {
                                    selectedIndex = i;
                                    updateFaces();
                                    break;
                                }
                            }
                        }
                    } catch (IOException | IllegalArgumentException e) {
                        this.status = e.getMessage();
                    }
                }));
    }

    private void applyLocal(LocalSkinScanner.LocalSkin skin) {
        this.status = Component.translatable("skinwardrobe.status.working").getString();
        SkinModel selectedModel = this.model;
        long request = ++selectionVersion;
        var connection = minecraft.getConnection();
        String name = skin.name().replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim();
        String localName = name.isEmpty() ? "Local skin" : name.substring(0, Math.min(32, name.length()));
        busy = true;
        updateButtons();
        MineSkinClient.sign(skin.bytes(), selectedModel).whenComplete((signedSkin, throwable) -> {
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.execute(() -> {
                busy = false;
                updateButtons();
                if (minecraft.getConnection() != connection || selectionVersion != request) return;
                if (throwable != null) {
                    this.status = MineSkinClient.unwrap(throwable).getMessage();
                    return;
                }
                sendSigned(localName, selectedModel, "local", skin.path().getFileName().toString(), signedSkin, false);
            });
        });
    }

    private void sendSigned(String name, SkinModel model, String sourceType, String source, SignedSkin signedSkin, boolean save) {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("model", model.id());
        json.addProperty("sourceType", sourceType);
        json.addProperty("source", source);
        json.addProperty("value", signedSkin.value());
        json.addProperty("signature", signedSkin.signature());
        json.addProperty("save", save);
        status = "";
        send("set_signed", json.toString());
    }

    private PlayerSkin previewSkinAtOffset(int offset) {
        GallerySkin selected = selectedAtOffset(offset);
        return selected == null ? DefaultPlayerSkin.getDefaultSkin() : selected.preview().get();
    }

    private @Nullable GallerySkin selected() {
        return selectedAtOffset(0);
    }

    private @Nullable GallerySkin selectedAtOffset(int offset) {
        return skinAtOffset(this.selectedIndex, offset);
    }

    private @Nullable GallerySkin skinAtOffset(int baseIndex, int offset) {
        if (this.gallerySkins.isEmpty()) {
            return null;
        }
        clampSelection();
        int index = Math.floorMod(baseIndex + offset, this.gallerySkins.size());
        return this.gallerySkins.get(index);
    }

    private void clampSelection() {
        if (this.gallerySkins.isEmpty()) {
            this.selectedIndex = 0;
        } else if (this.selectedIndex >= this.gallerySkins.size()) {
            this.selectedIndex = this.gallerySkins.size() - 1;
        } else if (this.selectedIndex < 0) {
            this.selectedIndex = 0;
        }
    }

    private static String nameJson(String name) {
        JsonObject json = new JsonObject();
        json.addProperty("name", name);
        return json.toString();
    }

    private void send(String action, String json) {
        if (Minecraft.getInstance().getConnection() != null && ClientPlayNetworking.canSend(SkinWardrobeCommandPayload.TYPE)) {
            try {
                ClientPlayNetworking.send(new SkinWardrobeCommandPayload(action, json));
                return;
            } catch (UnsupportedOperationException e) {
                SkinWardrobe.LOGGER.warn("Skin Wardrobe server channel is not available for action {}", action);
            }
        }
        status = label("no_server").getString();
    }

    private record DownloadedSkin(byte[] bytes, SignedSkin signedSkin) {
    }

    private record GallerySkin(
            String key,
            String name,
            @Nullable WardrobeEntry saved,
            @Nullable LocalSkinScanner.LocalSkin local,
            Supplier<PlayerSkin> preview) {
        private static GallerySkin saved(String key, WardrobeEntry entry, Supplier<PlayerSkin> preview) {
            return new GallerySkin(key, entry.name, entry, null, preview);
        }

        private static GallerySkin local(LocalSkinScanner.LocalSkin skin, Supplier<PlayerSkin> preview) {
            return new GallerySkin(skin.path().toString(), skin.name(), null, skin, preview);
        }

        private Component sourceLabel() {
            if (this.local != null) {
                return Component.translatable("screen.skinwardrobe.source.local");
            }
            return Component.translatable("screen.skinwardrobe.source.saved");
        }
    }
}

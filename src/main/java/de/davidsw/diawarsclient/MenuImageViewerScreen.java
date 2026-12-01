package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Large view of one gallery image, opened from the image table's "Ansehen" button. */
public class MenuImageViewerScreen extends MenuBaseScreen {
    private final String file;
    private final int mapId;
    private final String[][] parts;
    private final boolean[] selected;
    private EditBox countBox;
    private String countValue = "1";

    public MenuImageViewerScreen(String file, int mapId, String[][] parts, Screen parent) {
        super(file.length() > 40 ? file.substring(0, 37) + "..." : file, parent);
        this.file = file;
        this.mapId = mapId;
        this.parts = parts == null || parts.length == 0
                ? new String[][]{{file, String.valueOf(mapId)}} : parts;
        this.selected = new boolean[this.parts.length];
        java.util.Arrays.fill(this.selected, true);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        // Full-resolution images use the same disk cache as the maps/admin viewer.
        if (this.mapId >= 0 && this.minecraft != null) {
            ImageDownloader.ensureMap(this.minecraft, this.mapId);
        }
        MenuPreviewCache.request(this.minecraft, this.parts[0][0]);

        int fieldW = 60;
        int buttonW = 94;
        int center = this.width / 2;
        int controlsX = center - (fieldW + 8 + buttonW) / 2;
        int controlsY = this.height - (this.parts.length > 1 ? 92 : 86);

        if (this.parts.length > 1) {
            int perRow = Math.max(1, Math.min(8, (this.width - 40) / 24));
            for (int i = 0; i < this.parts.length && i < 16; i++) {
                int col = i % perRow;
                int row = i / perRow;
                final int index = i;
                int bx = center - (Math.min(perRow, this.parts.length - row * perRow) * 24) / 2 + col * 24;
                int by = this.height - 146 + row * 22;
                Component label = Component.literal(String.valueOf(i + 1))
                        .withStyle(this.selected[i] ? ChatFormatting.GREEN : ChatFormatting.GRAY);
                this.addRenderableWidget(Button.builder(label, b -> {
                    this.selected[index] = !this.selected[index];
                    this.init();
                }).bounds(bx, by, 20, 20).build());
            }
        }

        this.countBox = new EditBox(this.font, controlsX, controlsY, fieldW, 20, Component.literal(""));
        this.countBox.setMaxLength(2);
        this.countBox.setValue(this.countValue);
        this.countBox.setResponder(value -> {
            StringBuilder digits = new StringBuilder();
            for (char c : value.toCharArray()) {
                if (Character.isDigit(c) && digits.length() < 2) digits.append(c);
            }
            String clean;
            if (digits.length() == 0) {
                clean = ""; // allow clearing the field while editing
            } else {
                int amount = Integer.parseInt(digits.toString());
                clean = String.valueOf(Math.max(1, Math.min(64, amount)));
            }
            this.countValue = clean;
            if (!clean.equals(value)) this.countBox.setValue(clean);
        });
        this.addRenderableWidget(this.countBox);

        if (this.parts.length > 1) {
            this.addRenderableWidget(Button.builder(Component.literal("Alle Teile"), b -> {
                java.util.Arrays.fill(this.selected, true);
                giveFiles(this.parts);
            }).bounds(controlsX + fieldW + 8, controlsY, buttonW, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("Auswahl"), b -> {
                java.util.List<String[]> chosen = new java.util.ArrayList<>();
                for (int i = 0; i < this.parts.length; i++) {
                    if (this.selected[i]) chosen.add(this.parts[i]);
                }
                giveFiles(chosen.toArray(new String[0][]));
            }).bounds(controlsX + fieldW + 8 + buttonW + 6, controlsY, buttonW, 20).build());
        } else {
            this.addRenderableWidget(Button.builder(Component.literal("Bild holen"), b ->
                    giveFiles(this.parts))
                    .bounds(controlsX + fieldW + 8, controlsY, buttonW, 20).build());
        }
        addBackButton(this.height - 34);
    }

    private void giveFiles(String[][] files) {
        if (files.length == 0) return;
        int count = 1;
        try { count = Integer.parseInt(this.countValue); } catch (Exception ignored) { }
        count = Math.max(1, Math.min(64, count));
        JsonObject o = new JsonObject();
        o.addProperty("menu", "image");
        o.addProperty("action", "get");
        o.addProperty("count", count);
        JsonArray array = new JsonArray();
        for (String[] part : files) array.add(part[0]);
        o.add("files", array);
        MenuCache.action(o);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        Identifier texture = this.mapId >= 0 ? ImageDownloader.getTexture(this.mapId) : null;
        int texW = 128;
        int texH = 128;
        if (texture == null) {
            texture = MenuPreviewCache.textureOf(this.parts[0][0]);
        } else {
            int[] size = ImageDownloader.textureSize(this.mapId);
            if (size != null) {
                texW = Math.max(1, size[0]);
                texH = Math.max(1, size[1]);
            }
        }
        int areaTop = 32;
        int areaBottom = this.height - (this.parts.length > 1 ? 152 : 110);
        if (texture == null) {
            e.centeredText(this.font, Component.literal("Bild wird geladen ..."),
                    this.width / 2, areaTop + (areaBottom - areaTop) / 2, 0xFFAAAAAA);
        } else {
            int maxW = Math.max(64, this.width - 40);
            int maxH = Math.max(48, areaBottom - areaTop);
            double scale = Math.min((double) maxW / texW, (double) maxH / texH);
            int w = Math.max(1, (int) (texW * scale));
            int h = Math.max(1, (int) (texH * scale));
            int x = (this.width - w) / 2;
            int y = areaTop + (maxH - h) / 2;
            e.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF1E1E1E);
            e.blit(RenderPipelines.GUI_TEXTURED, texture,
                    x, y, 0.0F, 0.0F, w, h, texW, texH, texW, texH);
        }
        e.centeredText(this.font, Component.literal("Anzahl (1-64)"),
                this.width / 2, this.height - (this.parts.length > 1 ? 104 : 98), 0xFFAAAAAA);
    }
}

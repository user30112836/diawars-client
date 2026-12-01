package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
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
    private EditBox countBox;

    public MenuImageViewerScreen(String file, int mapId, Screen parent) {
        super(file.length() > 40 ? file.substring(0, 37) + "..." : file, parent);
        this.file = file;
        this.mapId = mapId;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        // Full-resolution images use the same disk cache as the maps/admin viewer.
        if (this.mapId >= 0 && this.minecraft != null) {
            ImageDownloader.ensureMap(this.minecraft, this.mapId);
        }
        MenuPreviewCache.request(this.minecraft, file);

        int fieldW = 60;
        int buttonW = 94;
        int center = this.width / 2;
        int controlsX = center - (fieldW + 8 + buttonW) / 2;
        this.countBox = new EditBox(this.font, controlsX, this.height - 86,
                fieldW, 20, Component.literal(""));
        this.countBox.setMaxLength(2);
        this.countBox.setValue("1");
        this.countBox.setResponder(value -> {
            StringBuilder digits = new StringBuilder();
            for (char c : value.toCharArray()) {
                if (Character.isDigit(c) && digits.length() < 2) digits.append(c);
            }
            if (!digits.toString().equals(value)) this.countBox.setValue(digits.toString());
        });
        this.addRenderableWidget(this.countBox);

        this.addRenderableWidget(Button.builder(Component.literal("Bilder holen"), b -> {
            int count = 1;
            try { count = Integer.parseInt(this.countBox.getValue()); } catch (Exception ignored) { }
            count = Math.max(1, Math.min(64, count));
            JsonObject o = new JsonObject();
            o.addProperty("menu", "image");
            o.addProperty("action", "get");
            o.addProperty("file", file);
            o.addProperty("count", count);
            MenuCache.action(o);
        }).bounds(controlsX + fieldW + 8, this.height - 86, buttonW, 20).build());
        addBackButton(this.height - 34);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        Identifier texture = this.mapId >= 0 ? ImageDownloader.getTexture(this.mapId) : null;
        int texW = 128;
        int texH = 128;
        if (texture == null) {
            texture = MenuPreviewCache.textureOf(file);
        } else {
            int[] size = ImageDownloader.textureSize(this.mapId);
            if (size != null) {
                texW = Math.max(1, size[0]);
                texH = Math.max(1, size[1]);
            }
        }
        if (texture == null) {
            e.centeredText(this.font, Component.literal("Bild wird geladen ..."),
                    this.width / 2, this.height / 2, 0xFFAAAAAA);
        } else {
            int areaTop = 32;
            int areaBottom = this.height - 110;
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
                this.width / 2, this.height - 98, 0xFFAAAAAA);
    }
}

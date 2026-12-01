package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Large view of one gallery image, opened from the image table's "Ansehen" button. */
public class MenuImageViewerScreen extends MenuBaseScreen {
    private final String file;

    public MenuImageViewerScreen(String file, int mapId, Screen parent) {
        super(file.length() > 40 ? file.substring(0, 37) + "..." : file, parent);
        this.file = file;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        MenuPreviewCache.request(this.minecraft, file);
        int w = 90;
        this.addRenderableWidget(Button.builder(Component.literal("Karte geben"), b -> {
            JsonObject o = new JsonObject();
            o.addProperty("menu", "image");
            o.addProperty("action", "get");
            o.addProperty("file", file);
            MenuCache.action(o);
        }).bounds((this.width - w) / 2, this.height - 58, w, 20).build());
        addBackButton(this.height - 34);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        Identifier texture = MenuPreviewCache.textureOf(file);
        if (texture == null) {
            e.centeredText(this.font, Component.literal("Bild wird geladen ..."),
                    this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        int size = Math.max(64, Math.min(this.width - 40, this.height - 100));
        int x = (this.width - size) / 2;
        int y = Math.max(32, (this.height - size) / 2 - 10);
        e.fill(x - 2, y - 2, x + size + 2, y + size + 2, 0xFF1E1E1E);
        e.blit(RenderPipelines.GUI_TEXTURED, texture,
                x, y, 0.0F, 0.0F, size, size, 128, 128, 128, 128);
    }
}

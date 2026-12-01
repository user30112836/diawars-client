package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Gallery image list: scrollable, with real thumbnail previews on the rows. */
public class MenuImageScreen extends MenuBaseScreen {
    private record PreviewRow(String file, int x, int y, int width, int height) {}

    private int page = 0;
    private JsonObject lastData;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private final List<PreviewRow> previewRows = new ArrayList<>();

    public MenuImageScreen(Screen parent) { super("Bilder", parent); }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.previewRows.clear();
        MenuCache.fetch("image", String.valueOf(page));
        render(MenuCache.get("image", String.valueOf(page)));
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch("image", String.valueOf(page));
        }
        JsonObject d = MenuCache.get("image", String.valueOf(page));
        if (d != null && d != lastData) {
            lastData = d;
            this.clearWidgets();
            this.clearIcons();
            this.previewRows.clear();
            render(d);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int) (scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject d = MenuCache.get("image", String.valueOf(page));
                if (d != null) {
                    this.clearWidgets();
                    this.clearIcons();
                    this.previewRows.clear();
                    render(d);
                }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject data) {
        if (data == null) { addBackButton(this.height - 34); return; }
        if (data.has("error") && data.get("error").isJsonPrimitive()) { addBackButton(this.height - 34); return; }
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);
        JsonArray items = data.has("items") && data.get("items").isJsonArray()
                ? data.getAsJsonArray("items") : new JsonArray();
        int btnW = Math.min(280, this.width - margin * 2);
        int x = (this.width - btnW) / 2;

        int y = 32;
        addIconButton(Button.builder(Component.literal("Bild hochladen"), b -> {
            JsonObject o = new JsonObject();
            o.addProperty("menu", "image");
            o.addProperty("action", "upload");
            MenuCache.action(o);
        }).bounds(x, y, btnW, 20).build(), "map");
        y += 30;

        List<String> files = new ArrayList<>();
        for (JsonElement el : items) if (el.isJsonPrimitive()) files.add(el.getAsString());

        int top = y;
        int bottom = this.height - 66;
        int viewH = Math.max(20, bottom - top);
        int contentH = files.isEmpty() ? 0 : files.size() * 48 - 4;
        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        for (int i = 0; i < files.size(); i++) {
            int drawY = top + i * 48 - scrollOffset;
            if (drawY + 44 < top || drawY > bottom) continue;
            String file = files.get(i);
            Button btn = Button.builder(Component.literal(""), b -> {
                JsonObject o = new JsonObject();
                o.addProperty("menu", "image");
                o.addProperty("action", "get");
                o.addProperty("file", file);
                MenuCache.action(o);
            }).bounds(x, drawY, btnW, 44).build();
            this.addRenderableWidget(btn);
            previewRows.add(new PreviewRow(file, x, drawY, btnW, 44));
            MenuPreviewCache.request(this.minecraft, file);
        }

        int navY = this.height - 58;
        int navW = 90; int gap = 8; int nx = (this.width - navW * 2 - gap) / 2;
        Button prev = Button.builder(Component.literal("◄ Zurück"), p -> changePage(-1))
                .bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal("Weiter ►"), p -> changePage(1))
                .bounds(nx + navW + gap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);
        addBackButton(this.height - 34);
    }

    private void changePage(int delta) {
        page = Math.max(0, page + delta);
        scrollOffset = 0;
        lastData = null;
        MenuCache.fetch("image", String.valueOf(page));
        this.clearWidgets();
        this.clearIcons();
        this.previewRows.clear();
        render(MenuCache.get("image", String.valueOf(page)));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        for (PreviewRow row : previewRows) {
            Identifier texture = MenuPreviewCache.textureOf(row.file());
            if (texture != null) {
                e.blit(RenderPipelines.GUI_TEXTURED, texture,
                        row.x() + 2, row.y() + 2, 0.0F, 0.0F,
                        40, 40, 128, 128, 128, 128);
            } else {
                e.text(this.font, Component.literal("▒▒"), row.x() + 9,
                        row.y() + (row.height() - this.font.lineHeight) / 2, 0xFF777777);
            }
            e.text(this.font, Component.literal(cut(row.file(), row.width() - 52)),
                    row.x() + 46, row.y() + (row.height() - this.font.lineHeight) / 2, 0xFFFFFFFF);
        }
        JsonObject data = MenuCache.get("image", String.valueOf(page));
        if (data == null) {
            e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            e.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)),
                    this.width / 2, this.height / 2, 0xFFFF5555);
            return;
        }
        int totalPages = getInt(data, "totalPages", 1);
        int count = getInt(data, "count", 0);
        int limit = getInt(data, "limit", 0);
        e.centeredText(this.font, Component.literal("Seite " + (page + 1) + "/" + totalPages + " - " + count + "/" + limit + " Bilder"),
                this.width / 2, 20, 0xFFAAAAAA);
        if (count == 0) {
            e.centeredText(this.font, Component.literal("Noch keine Bilder hochgeladen"),
                    this.width / 2, 70, 0xFFAAAAAA);
        }
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber()
                ? o.get(k).getAsInt() : d;
    }

    private String cut(String s, int mw) {
        if (this.font.width(s) <= mw) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "...";
    }
}

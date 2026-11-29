package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public class MenuImageScreen extends MenuBaseScreen {
    private int page = 0;
    private JsonObject lastData;
    private int refetchIn = 40;

    public MenuImageScreen(Screen parent) { super("Bilder", parent); }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("image", String.valueOf(page)); render(MenuCache.get("image", String.valueOf(page))); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("image", String.valueOf(page)); } JsonObject d = MenuCache.get("image", String.valueOf(page)); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    private void render(JsonObject data) {
        if (data == null) { addBackButton(this.height - 34); return; }
        if (data.has("error") && data.get("error").isJsonPrimitive()) { addBackButton(this.height - 34); return; }
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);
        JsonArray items = data.has("items") && data.get("items").isJsonArray() ? data.getAsJsonArray("items") : new JsonArray();
        int y = 34;
        int btnW = Math.min(280, this.width - margin * 2);
        int x = (this.width - btnW) / 2;

        int uploadW = Math.min(280, this.width - margin * 2);
        addIconButton(Button.builder(Component.literal("Bild hochladen"), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","image"); o.addProperty("action","upload"); MenuCache.action(o);
        }).bounds((this.width - uploadW) / 2, y, uploadW, 20).build(), "map");
        y += 28;

        List<String> files = new ArrayList<>();
        for (JsonElement el : items) if (el.isJsonPrimitive()) files.add(el.getAsString());
        if (files.isEmpty()) {
            // show nothing, extractRenderState shows hint
        } else {
            for (String file : files) {
                if (y > this.height - 80) break;
                addIconButton(Button.builder(Component.literal(cut(file, btnW - 10)), b -> {
                    JsonObject o = new JsonObject(); o.addProperty("menu","image"); o.addProperty("action","get"); o.addProperty("file", file); MenuCache.action(o);
                }).bounds(x, y, btnW, 20).build(), "filled_map");
                y += 24;
            }
        }

        int navY = this.height - 58;
        int navW = 90; int gap = 8; int nx = (this.width - navW * 2 - gap) / 2;
        Button prev = Button.builder(Component.literal("◄ Zurück"), p -> changePage(-1)).bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal("Weiter ►"), p -> changePage(1)).bounds(nx + navW + gap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev); this.addRenderableWidget(next);
        addBackButton(this.height - 34);
    }

    private void changePage(int delta) { page = Math.max(0, page + delta); lastData = null; MenuCache.fetch("image", String.valueOf(page)); this.clearWidgets(); this.clearIcons(); render(MenuCache.get("image", String.valueOf(page))); }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject data = MenuCache.get("image", String.valueOf(page));
        if (data == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        if (data.has("error") && data.get("error").isJsonPrimitive()) { e.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)), this.width / 2, this.height / 2, 0xFFFF5555); return; }
        int totalPages = getInt(data, "totalPages", 1); int count = getInt(data, "count", 0); int limit = getInt(data, "limit", 0);
        e.centeredText(this.font, Component.literal("Seite " + (page + 1) + "/" + totalPages + " - " + count + "/" + limit + " Bilder"), this.width / 2, 22, 0xFFAAAAAA);
        if (count == 0) e.centeredText(this.font, Component.literal("Noch keine Bilder hochgeladen"), this.width / 2, 70, 0xFFAAAAAA);
    }

    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

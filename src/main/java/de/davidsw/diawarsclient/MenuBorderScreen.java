package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class MenuBorderScreen extends MenuBaseScreen {
    private JsonObject lastData;
    private int refetchIn = 40;

    public MenuBorderScreen(Screen parent) { super("Border-Einstellungen", parent); }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("border", ""); render(MenuCache.get("border", "")); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("border", ""); } JsonObject d = MenuCache.get("border", ""); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        int w = Math.min(240, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int y = 36;
        boolean enabled = getBool(d, "enabled", true);
        addAction(x, y, w, (enabled ? "Border: AN" : "Border: AUS"), "toggle", null, 0); y += 24;
        addAction(x, y, w, "Partikel: " + getStr(d, "particleType", "?"), "particle", null, 0); y += 24;
        addAction(x, y, w, "Farbe: " + getStr(d, "color", "?"), "color", null, 0); y += 24;
        addStepper(x, y, w, "Sichtweite: " + getInt(d, "renderDistance", 32), "distance", -8, 8); y += 24;
        addStepper(x, y, w, "Dichte H: " + getInt(d, "densityHorizontal", 1), "density_h", -1, 1); y += 24;
        addStepper(x, y, w, "Dichte V: " + getInt(d, "densityVertical", 1), "density_v", -1, 1); y += 24;
        addStepper(x, y, w, "Menge: " + getInt(d, "amount", 1), "amount", -1, 1); y += 24;
        addAction(x, y, w, "Auf Standard zurücksetzen", "reset", null, 0); y += 24;
        addBackButton(this.height - 34);
    }

    private void addAction(int x, int y, int w, String label, String action, String key, int delta) {
        this.addRenderableWidget(Button.builder(Component.literal(cut(label, w - 10)), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu", "border"); o.addProperty("action", action);
            if (key != null) o.addProperty(key, delta);
            MenuCache.action(o);
        }).bounds(x, y, w, 20).build());
    }

    private void addStepper(int x, int y, int w, String label, String action, int minus, int plus) {
        int bw = 30;
        int mid = w - bw * 2 - 4;
        this.addRenderableWidget(Button.builder(Component.literal("-"), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu", "border"); o.addProperty("action", action); o.addProperty("delta", minus); MenuCache.action(o);
        }).bounds(x, y, bw, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal(cut(label, mid - 6)), b -> {}).bounds(x + bw + 2, y, mid, 20).build()).active = false;
        this.addRenderableWidget(Button.builder(Component.literal("+"), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu", "border"); o.addProperty("action", action); o.addProperty("delta", plus); MenuCache.action(o);
        }).bounds(x + bw + 2 + mid + 2, y, bw, 20).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        if (MenuCache.get("border", "") == null) e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
    }

    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

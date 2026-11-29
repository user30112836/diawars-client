package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class MenuScoreboardScreen extends MenuBaseScreen {
    private JsonObject lastData;
    private int refetchIn = 40;
    public MenuScoreboardScreen(Screen parent) { super("Sidebar-Einstellungen", parent); }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("scoreboard", ""); render(MenuCache.get("scoreboard", "")); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("scoreboard", ""); } JsonObject d = MenuCache.get("scoreboard", ""); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        int w = Math.min(260, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int y = 40;
        boolean sidebar = getBool(d, "sidebarEnabled", true);
        this.addRenderableWidget(Button.builder(Component.literal("Sidebar: " + (sidebar ? "AN" : "AUS")), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","scoreboard"); o.addProperty("action","toggle_sidebar"); MenuCache.action(o);
        }).bounds(x, y, w, 20).build());
        y += 28;
        JsonArray comps = d.has("components") && d.get("components").isJsonArray() ? d.getAsJsonArray("components") : new JsonArray();
        for (JsonElement el : comps) {
            if (!el.isJsonObject()) continue;
            JsonObject c = el.getAsJsonObject();
            String id = getStr(c, "id", "");
            String label = getStr(c, "label", id);
            boolean en = getBool(c, "enabled", false);
            this.addRenderableWidget(Button.builder(Component.literal((en ? "[x] " : "[ ] ") + cut(label, w - 20)), b -> {
                JsonObject o = new JsonObject(); o.addProperty("menu","scoreboard"); o.addProperty("action","toggle_component"); o.addProperty("component", id); MenuCache.action(o);
            }).bounds(x, y, w, 20).build());
            y += 24;
        }
        y += 4;
        this.addRenderableWidget(Button.builder(Component.literal("Auf Standard zurücksetzen"), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","scoreboard"); o.addProperty("action","reset"); MenuCache.action(o);
        }).bounds(x, y, w, 20).build());
        addBackButton(this.height - 34);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        if (MenuCache.get("scoreboard", "") == null) e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
    }

    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class MenuEventsScreen extends MenuBaseScreen {
    private JsonObject lastData;
    private int refetchIn = 40;
    private boolean showUpcoming = false;
    private int scrollOffset = 0;
    private int maxScroll = 0;

    public MenuEventsScreen(Screen parent) { super("Events", parent); }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("events", ""); render(MenuCache.get("events", "")); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("events", ""); } JsonObject d = MenuCache.get("events", ""); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) { scrollOffset = next; JsonObject d = MenuCache.get("events", ""); if (d != null) { this.clearWidgets(); this.clearIcons(); render(d); } }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        int w = Math.min(300, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int top = 28; int bottom = this.height - 38;
        int y = top - scrollOffset;
        String sessionMode = getStr(d, "sessionMode", "");
        boolean inBuild = "BUILD".equals(sessionMode);
        boolean inSession = !sessionMode.isEmpty();
        boolean cancelArmed = getBool(d, "cancelArmed", false);

        // Action row 1
        int hw = (w - 4) / 2;
        addActionBtn(x, y, hw, "Erstellen", inSession, "create", null);
        addActionBtn(x + hw + 4, y, hw, "Weiterbauen", inSession, "resume", null);
        y += 24;
        addActionBtn(x, y, hw, "Einreichen", !inBuild, "submit", null);
        addActionBtn(x + hw + 4, y, hw, cancelArmed ? "Wirklich abbrechen?" : "Abbrechen", !inBuild, "cancel", null);
        y += 24;
        addActionBtn(x, y, hw, "Verlassen", !inSession, "leave", null);
        addActionBtn(x + hw + 4, y, hw, "Konfigurieren", !inBuild, "config", null);
        y += 28;

        JsonArray active = arr(d, "active");
        JsonArray building = arr(d, "building");
        JsonArray upcoming = arr(d, "upcoming");

        this.addRenderableWidget(Button.builder(Component.literal(showUpcoming ? "Zeige: Bevorstehend" : "Zeige: Aktiv/Eigen"), b -> { showUpcoming = !showUpcoming; this.clearWidgets(); this.clearIcons(); render(d); }).bounds(x, y, w, 20).build());
        y += 24;

        if (showUpcoming) {
            for (JsonElement el : upcoming) {
                if (!el.isJsonObject() || y > this.height - 64) break;
                JsonObject ev = el.getAsJsonObject();
                String name = getStr(ev, "name", "?"); String id = getStr(ev, "id", "");
                String start = getStr(ev, "start", ""); String end = getStr(ev, "end", "");
                String label = cut(name + " (" + start + " - " + end + ")", w - 10);
                this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
                    JsonObject o = new JsonObject(); o.addProperty("menu","events"); o.addProperty("action","upcoming_info"); o.addProperty("id", id); MenuCache.action(o);
                }).bounds(x, y, w, 20).build());
                y += 24;
            }
        } else {
            for (JsonElement el : active) {
                if (!el.isJsonObject() || y > this.height - 88) break;
                JsonObject ev = el.getAsJsonObject();
                String name = getStr(ev, "name", "?"); String id = getStr(ev, "id", "");
                this.addRenderableWidget(Button.builder(Component.literal(cut("Beitreten: " + name, w - 10)), b -> {
                    JsonObject o = new JsonObject(); o.addProperty("menu","events"); o.addProperty("action","join"); o.addProperty("id", id); MenuCache.action(o);
                }).bounds(x, y, w, 20).build());
                y += 24;
            }
            if (active.size() > 0 && building.size() > 0 && y <= this.height - 64) { y += 2; }
            for (JsonElement el : building) {
                if (!el.isJsonObject() || y > this.height - 64) break;
                JsonObject ev = el.getAsJsonObject();
                String name = getStr(ev, "name", "?"); String id = getStr(ev, "id", "");
                this.addRenderableWidget(Button.builder(Component.literal(cut("Weiterbauen: " + name, w - 10)), b -> {
                    JsonObject o = new JsonObject(); o.addProperty("menu","events"); o.addProperty("action","resume"); o.addProperty("id", id); MenuCache.action(o);
                }).bounds(x, y, w, 20).build());
                y += 24;
            }
        }
        maxScroll = Math.max(0, (y + scrollOffset) - bottom);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        addBackButton(this.height - 34);
    }

    private void addActionBtn(int x, int y, int w, String label, boolean disabled, String action, String id) {
        Button b = Button.builder(Component.literal(cut(label, w - 10)), press -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","events"); o.addProperty("action", action);
            if (id != null) o.addProperty("id", id);
            MenuCache.action(o);
        }).bounds(x, y, w, 20).build();
        b.active = !disabled;
        this.addRenderableWidget(b);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("events", "");
        if (d == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        e.centeredText(this.font, Component.literal(cut(getStr(d, "sessionLabel", ""), this.width - 40)), this.width / 2, 16, 0xFFAAAAAA);
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

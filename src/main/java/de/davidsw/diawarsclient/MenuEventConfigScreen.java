package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class MenuEventConfigScreen extends MenuBaseScreen {
    private JsonObject lastData;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    public MenuEventConfigScreen(Screen parent) { super("Event-Konfiguration", parent); }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("event_config", ""); render(MenuCache.get("event_config", "")); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("event_config", ""); } JsonObject d = MenuCache.get("event_config", ""); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) { scrollOffset = next; JsonObject d = MenuCache.get("event_config", ""); if (d != null) { this.clearWidgets(); this.clearIcons(); render(d); } }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        if (!getBool(d, "available", false)) { addBackButton(this.height - 34); return; }
        int w = Math.min(300, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int top = 30; int bottom = this.height - 38;
        int y = top - scrollOffset;

        addAction(x, y, w, "Spielmodus: " + getStr(d, "gameMode", "?"), "gamemode"); y += 24;
        boolean adv = getBool(d, "advanceTime", true);
        addAction(x, y, w, "Zeit: " + (adv ? "Läuft normal" : "Fixiert " + getInt(d, "fixedTime", 0)), "time_mode"); y += 24;
        if (!adv) {
            int bw = 30; int mid = w - bw * 2 - 4;
            this.addRenderableWidget(Button.builder(Component.literal("-1k"), b -> sendDelta("time_delta", -1000)).bounds(x, y, bw, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal(cut("Zeit einstellen", mid - 6)), b -> {}).bounds(x+bw+2, y, mid, 20).build()).active = false;
            this.addRenderableWidget(Button.builder(Component.literal("+1k"), b -> sendDelta("time_delta", 1000)).bounds(x+bw+2+mid+2, y, bw, 20).build());
            y += 24;
        }
        addAction(x, y, w, "Inventar speichern", "inv_save"); y += 24;
        addAction(x, y, w, "Inventar leeren", "inv_clear"); y += 24;

        JsonArray rules = arr(d, "gamerules");
        for (JsonElement el : rules) {
            if (!el.isJsonObject() || y > this.height - 110) break;
            JsonObject r = el.getAsJsonObject();
            String key = getStr(r, "key", ""); boolean en = getBool(r, "enabled", true);
            this.addRenderableWidget(Button.builder(Component.literal(cut((en ? "[x] " : "[ ] ") + key, w - 10)), b -> {
                JsonObject o = new JsonObject(); o.addProperty("menu","event_config"); o.addProperty("action","gamerule"); o.addProperty("key", key); MenuCache.action(o);
            }).bounds(x, y, w, 20).build());
            y += 22;
        }

        JsonArray effects = arr(d, "effects");
        int effY = y + 2;
        int smallW = (w - 8) / 2;
        int col = 0; int rowY = effY;
        for (JsonElement el : effects) {
            if (!el.isJsonObject() || rowY > this.height - 64) break;
            JsonObject ef = el.getAsJsonObject();
            String type = getStr(ef, "type", ""); int level = getInt(ef, "level", 0);
            int bx = x + col * (smallW + 8);
            this.addRenderableWidget(Button.builder(Component.literal(cut(type + " L" + level, smallW - 10)), b -> {
                JsonObject o = new JsonObject(); o.addProperty("menu","event_config"); o.addProperty("action","effect"); o.addProperty("type", type); o.addProperty("rightClick", false); MenuCache.action(o);
            }).bounds(bx, rowY, smallW, 20).build());
            col++;
            if (col >= 2) { col = 0; rowY += 22; }
        }

        maxScroll = Math.max(0, (y + scrollOffset) - bottom);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        addBackButton(this.height - 34);
    }

    private void addAction(int x, int y, int w, String label, String action) {
        this.addRenderableWidget(Button.builder(Component.literal(cut(label, w - 10)), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","event_config"); o.addProperty("action", action); MenuCache.action(o);
        }).bounds(x, y, w, 20).build());
    }
    private void sendDelta(String action, int delta) {
        JsonObject o = new JsonObject(); o.addProperty("menu","event_config"); o.addProperty("action", action); o.addProperty("delta", delta); MenuCache.action(o);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("event_config", "");
        if (d == null) e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
        else if (!getBool(d, "available", false)) e.centeredText(this.font, Component.literal(getStr(d, "error", "Nicht verfügbar")), this.width / 2, this.height / 2, 0xFFFF5555);
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

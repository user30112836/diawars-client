package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class MenuEditorScreen extends MenuBaseScreen {
    private String menuId;
    private JsonObject lastData;
    private int refetchIn = 40;
    private String selectedButton = null;
    private int scrollOffset = 0;
    private int maxScroll = 0;

    public MenuEditorScreen(String menuId, Screen parent) {
        super("Menü bearbeiten", parent);
        this.menuId = menuId == null || menuId.isEmpty() ? "main" : menuId;
    }

    @Override protected void init() { this.clearWidgets(); this.clearIcons(); MenuCache.fetch("editor", menuId); render(MenuCache.get("editor", menuId)); }
    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("editor", menuId); } JsonObject d = MenuCache.get("editor", menuId); if (d != null && d != lastData) { lastData = d; this.clearWidgets(); this.clearIcons(); render(d); } }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) { scrollOffset = next; JsonObject d = MenuCache.get("editor", menuId); if (d != null) { this.clearWidgets(); this.clearIcons(); render(d); } }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        this.menuId = getStr(d, "menuId", menuId);
        int w = Math.min(320, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int top = 28; int bottom = this.height - 64;
        int y = top - scrollOffset;

        // Menu tabs
        JsonArray menus = arr(d, "menus");
        int tabW = Math.max(50, (w - (menus.size() - 1) * 2) / Math.max(1, menus.size()));
        int tx = x;
        for (JsonElement el : menus) {
            if (!el.isJsonObject()) continue;
            JsonObject m = el.getAsJsonObject();
            String id = getStr(m, "id", ""); String name = getStr(m, "name", id);
            Button tb = Button.builder(Component.literal(cut(name, tabW - 6)), b -> { menuId = id; selectedButton = null; lastData = null; MenuCache.fetch("editor", menuId); this.clearWidgets(); this.clearIcons(); render(MenuCache.get("editor", menuId)); })
                    .bounds(tx, y, tabW, 20).build();
            tb.active = !id.equals(this.menuId);
            this.addRenderableWidget(tb);
            tx += tabW + 2;
        }
        y += 24;

        // Preset/reset row
        int pw = (w - 6) / 4;
        addEditorAction(x, y, pw, "Standard", "preset", o -> o.addProperty("preset", "STANDARD"));
        addEditorAction(x + pw + 2, y, pw, "Einfach", "preset", o -> o.addProperty("preset", "SIMPLE"));
        addEditorAction(x + (pw + 2) * 2, y, pw, "Kompakt", "preset", o -> o.addProperty("preset", "COMPACT"));
        addEditorAction(x + (pw + 2) * 3, y, pw, "Reset", "reset_menu", o -> {});
        y += 24;

        // Buttons list
        List<JsonObject> buttons = new ArrayList<>();
        for (JsonElement el : arr(d, "buttons")) if (el.isJsonObject()) buttons.add(el.getAsJsonObject());
        buttons.sort(Comparator.comparingInt(b -> getInt(b, "slot", 0)));

        for (JsonObject b : buttons) {
            if (y > this.height - 64) break;
            String id = getStr(b, "id", "");
            String label = getStr(b, "label", id);
            int slot = getInt(b, "slot", 0);
            boolean hidden = getBool(b, "hidden", false);
            boolean sel = id.equals(selectedButton);

            int hideW = 50;
            int slotW = 54;
            int nameW = w - hideW - slotW - 4;
            String nameLabel = (sel ? "> " : "") + (hidden ? "[aus] " : "") + label + " (" + slot + ")";
            this.addRenderableWidget(Button.builder(Component.literal(cut(nameLabel, nameW - 6)), press -> {
                if (selectedButton == null) { selectedButton = id; this.clearWidgets(); this.clearIcons(); render(d); }
                else if (selectedButton.equals(id)) { selectedButton = null; this.clearWidgets(); this.clearIcons(); render(d); }
                else {
                    // swap/move selected to this button's slot
                    JsonObject o = new JsonObject(); o.addProperty("menu","editor"); o.addProperty("action","move"); o.addProperty("menuId", menuId); o.addProperty("button", selectedButton); o.addProperty("toSlot", slot);
                    MenuCache.action(o); selectedButton = null;
                }
            }).bounds(x, y, nameW, 20).build());

            this.addRenderableWidget(Button.builder(Component.literal(hidden ? "An" : "Aus"), press -> {
                JsonObject o = new JsonObject(); o.addProperty("menu","editor"); o.addProperty("action","toggle_hidden"); o.addProperty("menuId", menuId); o.addProperty("button", id); MenuCache.action(o);
            }).bounds(x + nameW + 2, y, hideW, 20).build());

            // Slot nudge: select this button, then click another row to swap positions
            Button slotButton = Button.builder(Component.literal("<>"), press -> {
                selectedButton = id.equals(selectedButton) ? null : id; this.clearWidgets(); this.clearIcons(); render(d);
            }).bounds(x + nameW + 2 + hideW + 2, y, slotW, 20).build();
            slotButton.setTooltip(Tooltip.create(Component.literal(
                    "Auswählen – dann auf einen anderen Button klicken, um die Positionen zu tauschen")));
            this.addRenderableWidget(slotButton);
            y += 22;
        }

        int bottomY = this.height - 58;
        int halfW = (w - 4) / 2;
        addEditorAction(x, bottomY, halfW, "Alles zurücksetzen", "reset_all", o -> {});
        this.addRenderableWidget(Button.builder(Component.literal("Fertig"), b -> {
            // Open the menu being edited in the client GUI
            if (this.minecraft != null) MenuScreens.openChild(this.minecraft, this.parent, menuId, "");
        }).bounds(x + halfW + 4, bottomY, halfW, 20).build());

        maxScroll = Math.max(0, (y + scrollOffset) - bottom);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        addBackButton(this.height - 34);
    }

    private void addEditorAction(int x, int y, int w, String label, String action, java.util.function.Consumer<JsonObject> extra) {
        this.addRenderableWidget(Button.builder(Component.literal(cut(label, w - 6)), b -> {
            JsonObject o = new JsonObject(); o.addProperty("menu","editor"); o.addProperty("action", action); o.addProperty("menuId", menuId);
            extra.accept(o); MenuCache.action(o);
        }).bounds(x, y, w, 20).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("editor", menuId);
        if (d == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        String preset = getStr(d, "presetLabel", "");
        String hint = selectedButton != null ? "Ausgewählt: " + selectedButton + " - klicke Ziel oder <> zum Abbrechen" : "Klick: auswählen/verschieben, An/Aus: ausblenden, <>: Auswahl";
        e.centeredText(this.font, Component.literal(cut(preset + " | " + hint, this.width - 20)), this.width / 2, 16, 0xFFAAAAAA);
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d; }
    private static boolean getBool(JsonObject o, String k, boolean d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d; }
    private String cut(String s, int mw) { if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "..."; }
}

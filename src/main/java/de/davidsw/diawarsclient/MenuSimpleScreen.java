package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Data-driven menu screen for main/settings/toggles/vault sections. */
public class MenuSimpleScreen extends MenuBaseScreen {
    private final String section;
    private final String filter;
    private JsonObject lastData;
    private final List<Button> actionButtons = new ArrayList<>();
    private final List<net.minecraft.world.item.ItemStack> actionIcons = new ArrayList<>();
    private List<String> hoveredLore = List.of();
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;

    public MenuSimpleScreen(String section, String filter, String title, Screen parent) {
        super(title, parent);
        this.section = section;
        this.filter = filter == null ? "" : filter;
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        this.actionButtons.clear();
        this.actionIcons.clear();
        MenuCache.fetch(section, filter);
        JsonObject data = MenuCache.get(section, filter);
        if (data != null) {
            renderData(data);
        } else {
            addBackButton(this.height - 34);
        }
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch(section, filter);
        }
        JsonObject data = MenuCache.get(section, filter);
        if (data != null && data != lastData) {
            lastData = data;
            rebuild(data);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = scrollOffset - (int) (scrollY * 12);
            next = Math.max(0, Math.min(maxScroll, next));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject data = MenuCache.get(section, filter);
                if (data != null) rebuild(data);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void rebuild(JsonObject data) {
        this.clearWidgets(); this.clearIcons();
        this.actionButtons.clear();
        this.actionIcons.clear();
        renderData(data);
    }

    protected void renderData(JsonObject data) {
        if (data.has("title") && data.get("title").isJsonPrimitive()) {
            // title is final in Screen; we keep the initial one, that's fine.
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            addBackButton(this.height - 34);
            return;
        }

        List<JsonObject> buttons = new ArrayList<>();
        JsonArray arr = data.has("buttons") && data.get("buttons").isJsonArray() ? data.getAsJsonArray("buttons") : null;
        if (arr != null) {
            for (JsonElement el : arr) {
                if (el.isJsonObject()) buttons.add(el.getAsJsonObject());
            }
        }
        buttons.sort(Comparator.comparingInt(b -> getInt(b, "slot", 0)));

        int buttonWidth = Math.min(220, this.width - margin * 2);
        int x = (this.width - buttonWidth) / 2;
        int total = buttons.size();
        int top = 36;
        int bottom = this.height - (isEditableSection() ? 62 : 38);
        int viewH = Math.max(20, bottom - top);
        int gap = 4;
        int btnH = 20;
        int contentH = total * btnH + Math.max(0, total - 1) * gap;
        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        int y = top - scrollOffset;
        if (maxScroll == 0 && contentH < viewH) {
            y = top + (viewH - contentH) / 2;
        }

        for (JsonObject b : buttons) {
            String id = getStr(b, "id", "");
            String label = getStr(b, "label", id);
            boolean enabled = !b.has("enabled") || !b.get("enabled").isJsonPrimitive() || b.get("enabled").getAsBoolean();
            boolean glow = b.has("glow") && b.get("glow").isJsonPrimitive() && b.get("glow").getAsBoolean();
            String text = (glow ? "✦ " : "") + label;
            int drawY = y;
            y += btnH + gap;
            if (drawY + btnH < top || drawY > bottom) {
                continue;
            }
            Button btn = Button.builder(Component.literal(cut(text, buttonWidth - 10)), press -> onButton(id))
                    .bounds(x, drawY, buttonWidth, btnH)
                    .build();
            btn.active = enabled;
            this.addRenderableWidget(btn);
            this.actionButtons.add(btn);
            this.actionIcons.add(iconOf(getStr(b, "icon", "")));
        }

        // Editor button for editable menus
        if (isEditableSection()) {
            int editY = this.height - 58;
            int editW = Math.min(220, this.width - margin * 2);
            this.addRenderableWidget(Button.builder(Component.literal("Menü anpassen"), press -> openEditor())
                    .bounds((this.width - editW) / 2, editY, editW, 20).build());
        }

        addBackButton(this.height - 34);
    }

    protected void onButton(String id) {
        JsonObject action = new JsonObject();
        action.addProperty("menu", section);
        action.addProperty("action", "click");
        action.addProperty("button", id);
        MenuCache.action(action);
        // Optimistic: navigation actions will be answered with menu_open.
        // For state-changing actions, server pushes refresh data.
    }

    private boolean isEditableSection() {
        return "main".equals(section) || "settings".equals(section) || "toggles".equals(section) || "vault".equals(section);
    }

    private void openEditor() {
        if (this.minecraft != null) {
            openChild(new MenuEditorScreen(section, this));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        this.hoveredLore = List.of();
        JsonObject data = MenuCache.get(section, filter);
        if (data != null) {
            List<JsonObject> buttons = readButtons(data);
            // find hovered button by matching y/label order is brittle; easier check widget hover
        }
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        for (int i = 0; i < actionButtons.size() && i < actionIcons.size(); i++) {
            Button btn = actionButtons.get(i);
            ItemStack icon = actionIcons.get(i);
            if (icon.isEmpty()) continue;
            extractor.item(icon, btn.getX() + 4, btn.getY() + 2);
        }

        // Render lore for hovered action button
        if (data != null) {
            List<JsonObject> buttons = readButtons(data);
            buttons.sort(Comparator.comparingInt(b -> getInt(b, "slot", 0)));
            int idx = 0;
            for (Button btn : this.actionButtons) {
                if (idx >= buttons.size()) break;
                if (btn.isHoveredOrFocused()) {
                    List<String> lore = readLore(buttons.get(idx));
                    int loreY = this.height - 78;
                    for (String line : lore) {
                        if (loreY > this.height - 40) break;
                        extractor.centeredText(this.font, Component.literal(cut(line, this.width - 40)), this.width / 2, loreY, 0xFFAAAAAA);
                        loreY += 10;
                    }
                    break;
                }
                idx++;
            }
        }

        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2 - 4, 0xFFAAAAAA);
        } else if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)), this.width / 2, this.height / 2 - 4, 0xFFFF5555);
        }
    }

    private List<JsonObject> readButtons(JsonObject data) {
        List<JsonObject> buttons = new ArrayList<>();
        JsonArray arr = data.has("buttons") && data.get("buttons").isJsonArray() ? data.getAsJsonArray("buttons") : null;
        if (arr != null) {
            for (JsonElement el : arr) {
                if (el.isJsonObject()) buttons.add(el.getAsJsonObject());
            }
        }
        return buttons;
    }

    private static List<String> readLore(JsonObject b) {
        List<String> lore = new ArrayList<>();
        if (b.has("lore") && b.get("lore").isJsonArray()) {
            for (JsonElement el : b.getAsJsonArray("lore")) {
                if (el.isJsonPrimitive()) lore.add(el.getAsString());
            }
        }
        return lore;
    }

    private static String getStr(JsonObject o, String k, String d) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d;
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}

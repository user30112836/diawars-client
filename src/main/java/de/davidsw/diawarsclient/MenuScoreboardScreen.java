package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Sidebar settings: master switch, per-component checkboxes with icons and
 * descriptions, bulk toggles, guarded reset and a live preview of the sidebar
 * (sent by the server in the {@code preview} field of the scoreboard section;
 * older servers without it show a placeholder line).
 *
 * <p>Layout: two columns (controls + preview) when the GUI is wide enough,
 * or when a stacked strip would not fit the height; stacked (preview pinned
 * as a fixed strip at the top) on narrow, tall GUIs where both fit without
 * scrolling. The stacked preview keeps the sidebar's own width instead of
 * spanning the whole GUI. The preview never scrolls away; only the controls
 * scroll, clipped to the area below/beside it, when they do not fit the
 * height. All widths derive from {@code this.width}.
 */
public class MenuScoreboardScreen extends MenuBaseScreen {
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_STRIDE = 24;
    private static final int HEADER_HEIGHT = 14;
    private static final int PREVIEW_LINE_HEIGHT = 11;
    private static final int RESET_ARM_TICKS = 100;

    private record IconRow(ItemStack icon, int x, int y) {
    }

    private JsonObject lastData;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private boolean resetArmed = false;
    private int resetArmTicks = 0;

    private final List<IconRow> iconRows = new ArrayList<>();
    private int previewX = -1;
    private int previewY = -1;
    private int previewW = 0;
    private int previewH = 0;

    public MenuScoreboardScreen(Screen parent) {
        super("Sidebar-Einstellungen", parent);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.iconRows.clear();
        MenuCache.fetch("scoreboard", "");
        render(MenuCache.get("scoreboard", ""));
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch("scoreboard", "");
        }
        if (resetArmed && --resetArmTicks <= 0) {
            resetArmed = false;
            JsonObject d = MenuCache.get("scoreboard", "");
            if (d != null) {
                render(d);
            }
        }
        JsonObject d = MenuCache.get("scoreboard", "");
        if (d != null && !d.equals(lastData)) {
            lastData = d;
            if (isDefault(d)) {
                resetArmed = false;
            }
            render(d);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = scrollOffset - (int) (scrollY * 12);
            next = Math.max(0, Math.min(maxScroll, next));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject data = MenuCache.get("scoreboard", "");
                if (data != null) {
                    render(data);
                }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        this.clearWidgets();
        this.clearIcons();
        this.iconRows.clear();
        this.previewX = -1;
        this.previewY = -1;
        if (d == null) {
            addBackButton(this.height - 34);
            return;
        }
        lastData = d;
        if (d.has("error") && d.get("error").isJsonPrimitive()) {
            String error = cut(getStr(d, "error", "Unbekannter Fehler"), Math.max(20, this.width - 40));
            this.addRenderableWidget(new StringWidget(
                    (this.width - this.font.width(error)) / 2, this.height / 2 - 4,
                    this.font.width(error), 10,
                    Component.literal(error).withStyle(ChatFormatting.RED), this.font));
            addBackButton(this.height - 34);
            return;
        }

        boolean sidebar = getBool(d, "sidebarEnabled", true);
        List<JsonObject> comps = readComponents(d);
        int enabledCount = 0;
        boolean anyHint = false;
        for (JsonObject c : comps) {
            if (getBool(c, "enabled", false)) {
                enabledCount++;
            }
            if (!getBool(c, "available", true) && !getStr(c, "hint", "").isBlank()) {
                anyHint = true;
            }
        }
        boolean isDefault = isDefault(d, sidebar, enabledCount, comps.size());

        int availW = Math.max(1, this.width - margin * 2);
        int top = 34;
        int contentH = HEADER_HEIGHT + 26
                + HEADER_HEIGHT
                + comps.size() * ROW_STRIDE
                + (anyHint ? 12 : 0)
                + 26 + ROW_HEIGHT;
        int fullPreviewH = previewHeight(d, sidebar);
        // Stacked only when the preview strip plus the controls fit the
        // height (tall, narrow GUIs); on short GUIs a squeezed two-column
        // layout keeps the controls on screen instead of pushing them
        // into/behind a full-width preview strip.
        boolean stackedFits = top + fullPreviewH + 8 + contentH <= this.height - 12;
        boolean twoCol = availW >= 430 || (!stackedFits && availW >= 300);
        int previewWidth = twoCol
                ? Math.min(164, Math.max(124, availW * 2 / 5))
                : Math.min(184, availW);
        int controlW = twoCol ? Math.min(252, availW - previewWidth - 14) : Math.min(280, availW);
        int totalW = twoCol ? controlW + 14 + previewWidth : controlW;
        int controlX = (this.width - totalW) / 2;
        int previewColumnX = twoCol ? controlX + controlW + 14
                : controlX + Math.max(0, (controlW - previewWidth) / 2);
        this.previewW = previewWidth;
        int usableH = Math.max(40, this.height - 12 - top);
        // Stacked on a short screen: cap the strip (preview lines truncate
        // at the box) so the controls keep a usable area below it.
        this.previewH = twoCol
                ? Math.min(fullPreviewH, Math.max(48, usableH))
                : Math.min(fullPreviewH, stackedFits ? fullPreviewH : Math.max(48, usableH * 2 / 5));

        // The preview is pinned and never scrolls away: two-column it sits
        // beside the controls, stacked it occupies a fixed strip at the top
        // and the controls scroll in the area below it.
        this.previewX = previewColumnX;
        this.previewY = top;
        int controlTop = twoCol ? top : top + this.previewH + 8;
        int bottom = Math.max(controlTop + 20, this.height - 12);
        int viewH = bottom - controlTop;
        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        int y = maxScroll == 0 ? controlTop + (viewH - contentH) / 2 : controlTop - scrollOffset;

        // --- Master switch ---
        if (visible(y, HEADER_HEIGHT, controlTop, bottom)) {
            addHeader(controlX, y, controlW, "Anzeige");
        }
        y += HEADER_HEIGHT;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addCheckbox(controlX, y, controlW, "Sidebar anzeigen",
                    sidebar ? "lime_wool" : "red_wool",
                    "Gesamte Sidebar ein- oder ausblenden",
                    sidebar, true,
                    (box, selected) -> sendSidebar(selected));
        }
        y += 26;

        // --- Components ---
        if (visible(y, HEADER_HEIGHT, controlTop, bottom)) {
            addHeader(controlX, y, controlW, "Inhalte (" + enabledCount + "/" + comps.size() + ")");
        }
        y += HEADER_HEIGHT;
        for (JsonObject c : comps) {
            String id = getStr(c, "id", "");
            String label = getStr(c, "label", id);
            String description = getStr(c, "description", "");
            String hint = getStr(c, "hint", "");
            boolean available = getBool(c, "available", true);
            boolean enabled = getBool(c, "enabled", false);
            String tooltip = description;
            if (!available && !hint.isBlank()) {
                tooltip = tooltip.isBlank() ? hint : tooltip + "\n" + hint;
            }
            if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
                addCheckbox(controlX, y, controlW, label,
                        getStr(c, "icon", ""),
                        tooltip,
                        enabled, sidebar && available,
                        (box, selected) -> sendComponent(id, selected));
            }
            y += ROW_STRIDE;
        }

        if (anyHint) {
            if (visible(y, 10, controlTop, bottom)) {
                String note = "Hinweis: ";
                for (JsonObject c : comps) {
                    if (!getBool(c, "available", true) && !getStr(c, "hint", "").isBlank()) {
                        note += getStr(c, "hint", "");
                        break;
                    }
                }
                this.addRenderableWidget(new StringWidget(controlX, y, controlW, 10,
                        Component.literal(cut(note, controlW)).withStyle(ChatFormatting.YELLOW), this.font));
            }
            y += 12;
        }

        // --- Bulk toggles + reset ---
        int bulkGap = 4;
        int bulkW = Math.max(20, (controlW - bulkGap) / 2);
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            Button allOn = Button.builder(Component.literal(cut("Alle an", bulkW - 10)), b -> sendSetAll(true))
                    .bounds(controlX, y, bulkW, ROW_HEIGHT).build();
            allOn.active = sidebar;
            this.addRenderableWidget(allOn);
            Button allOff = Button.builder(Component.literal(cut("Alle aus", bulkW - 10)), b -> sendSetAll(false))
                    .bounds(controlX + bulkW + bulkGap, y, bulkW, ROW_HEIGHT).build();
            allOff.active = sidebar;
            this.addRenderableWidget(allOff);
        }
        y += 26;

        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            String resetText = resetArmed ? "Wirklich zurücksetzen?" : "Auf Standard zurücksetzen";
            MutableComponent resetLabel = Component.literal(cut(resetText, controlW - 10));
            if (resetArmed) {
                resetLabel.withStyle(ChatFormatting.RED);
            }
            Button reset = Button.builder(resetLabel, b -> {
                if (!resetArmed) {
                    resetArmed = true;
                    resetArmTicks = RESET_ARM_TICKS;
                    render(d);
                } else {
                    resetArmed = false;
                    sendReset();
                }
            }).bounds(controlX, y, controlW, ROW_HEIGHT).build();
            reset.active = resetArmed || !isDefault;
            reset.setTooltip(Tooltip.create(Component.literal("Setzt alle Sidebar-Einstellungen zurück")));
            this.addRenderableWidget(reset);
        }

        addBackButton(this.height - 34);
    }

    private void addHeader(int x, int y, int w, String text) {
        this.addRenderableWidget(new StringWidget(x, y, w, 10,
                Component.literal(cut(text, w)).withStyle(ChatFormatting.AQUA), this.font));
    }

    private void addCheckbox(int x, int y, int w, String label, String icon, String tooltip,
                             boolean selected, boolean active, Checkbox.OnValueChange onChange) {
        int boxX = x + 22;
        Checkbox box = Checkbox.builder(Component.literal(cut(label, Math.max(0, w - 26))), this.font)
                .pos(boxX, y)
                .selected(selected)
                .maxWidth(Math.max(20, w - 22))
                .onValueChange(onChange)
                .build();
        box.active = active;
        if (tooltip != null && !tooltip.isBlank()) {
            box.setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        this.addRenderableWidget(box);
        ItemStack stack = iconOf(icon);
        if (!stack.isEmpty()) {
            this.iconRows.add(new IconRow(stack, x + 2, y + 2));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("scoreboard", "");
        if (d == null) {
            e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        drawPreview(e, d);
        for (IconRow row : iconRows) {
            e.item(row.icon(), row.x(), row.y());
        }
    }

    private void drawPreview(GuiGraphicsExtractor e, JsonObject d) {
        if (this.previewX < 0 || this.previewY < 34 || this.previewY > this.height) {
            return;
        }
        int x1 = this.previewX;
        int y1 = this.previewY;
        int x2 = x1 + this.previewW;
        int y2 = y1 + this.previewH;
        e.fill(x1, y1, x2, y2, 0xB0000000);
        e.fill(x1, y1, x2, y1 + 1, 0xFF555555);
        e.fill(x1, y2 - 1, x2, y2, 0xFF555555);
        e.fill(x1, y1, x1 + 1, y2, 0xFF555555);
        e.fill(x2 - 1, y1, x2, y2, 0xFF555555);
        e.centeredText(this.font,
                Component.literal("Vorschau").withStyle(ChatFormatting.GRAY),
                x1 + this.previewW / 2, y1 + 5, 0xFFFFFFFF);

        boolean sidebar = getBool(d, "sidebarEnabled", true);
        JsonArray preview = d.has("preview") && d.get("preview").isJsonArray()
                ? d.getAsJsonArray("preview") : null;
        int lineY = y1 + 18;
        if (preview == null || preview.isEmpty()) {
            String text = sidebar ? "Keine Vorschau verfügbar" : "Sidebar ist deaktiviert";
            e.text(this.font, Component.literal(cut(text, this.previewW - 16))
                    .withStyle(ChatFormatting.GRAY), x1 + 8, lineY, 0xFFAAAAAA);
            return;
        }
        int maxW = this.previewW - 16;
        for (JsonElement el : preview) {
            if (lineY + 9 > y2 - 4) {
                break;
            }
            if (!el.isJsonArray()) {
                continue;
            }
            e.text(this.font, previewLine(el.getAsJsonArray(), maxW), x1 + 8, lineY, 0xFFFFFFFF);
            lineY += PREVIEW_LINE_HEIGHT;
        }
    }

    private Component previewLine(JsonArray segments, int maxW) {
        StringBuilder plain = new StringBuilder();
        for (JsonElement seg : segments) {
            if (seg.isJsonObject()) {
                plain.append(getStr(seg.getAsJsonObject(), "text", ""));
            }
        }
        if (this.font.width(plain.toString()) > maxW) {
            String color = "white";
            if (segments.size() > 0 && segments.get(0).isJsonObject()) {
                color = getStr(segments.get(0).getAsJsonObject(), "color", "white");
            }
            int argb = parseColor(color);
            return Component.literal(cut(plain.toString(), maxW)).withStyle(style -> style.withColor(argb));
        }
        MutableComponent line = Component.empty();
        for (JsonElement seg : segments) {
            if (!seg.isJsonObject()) {
                continue;
            }
            JsonObject s = seg.getAsJsonObject();
            String color = getStr(s, "color", "white");
            boolean bold = getBool(s, "bold", false);
            line.append(Component.literal(getStr(s, "text", ""))
                    .withStyle(style -> style.withColor(parseColor(color)).withBold(bold)));
        }
        return line;
    }

    private int previewHeight(JsonObject d, boolean sidebar) {
        int lines = 1;
        if (d.has("preview") && d.get("preview").isJsonArray()) {
            lines = Math.max(1, d.getAsJsonArray("preview").size());
        }
        return 18 + lines * PREVIEW_LINE_HEIGHT + 6;
    }

    private List<JsonObject> readComponents(JsonObject d) {
        List<JsonObject> comps = new ArrayList<>();
        if (d.has("components") && d.get("components").isJsonArray()) {
            for (JsonElement el : d.getAsJsonArray("components")) {
                if (el.isJsonObject()) {
                    comps.add(el.getAsJsonObject());
                }
            }
        }
        return comps;
    }

    private boolean isDefault(JsonObject d) {
        return isDefault(d, getBool(d, "sidebarEnabled", true), previewEnabledCount(d), readComponents(d).size());
    }

    private int previewEnabledCount(JsonObject d) {
        int count = 0;
        for (JsonObject c : readComponents(d)) {
            if (getBool(c, "enabled", false)) {
                count++;
            }
        }
        return count;
    }

    private boolean isDefault(JsonObject d, boolean sidebar, int enabledCount, int total) {
        if (d.has("isDefault") && d.get("isDefault").isJsonPrimitive()) {
            return d.get("isDefault").getAsBoolean();
        }
        return sidebar && enabledCount == total;
    }

    /** Only fully-inside rows become widgets: partially scrolled-out rows
     *  must not slide under the pinned preview (or off the bottom edge)
     *  where they would peek out beside it and stay clickable while hidden. */
    private static boolean visible(int y, int h, int top, int bottom) {
        return y >= top && y + h <= bottom;
    }

    private static int parseColor(String name) {
        if (name == null) {
            return 0xFFFFFF;
        }
        return switch (name.toLowerCase(java.util.Locale.ROOT)) {
            case "black" -> 0x000000;
            case "dark_blue" -> 0x0000AA;
            case "dark_green" -> 0x00AA00;
            case "dark_aqua" -> 0x00AAAA;
            case "dark_red" -> 0xAA0000;
            case "dark_purple" -> 0xAA00AA;
            case "gold" -> 0xFFAA00;
            case "gray" -> 0xAAAAAA;
            case "dark_gray" -> 0x555555;
            case "blue" -> 0x5555FF;
            case "green" -> 0x55FF55;
            case "aqua" -> 0x55FFFF;
            case "red" -> 0xFF5555;
            case "light_purple" -> 0xFF55FF;
            case "yellow" -> 0xFFFF55;
            default -> 0xFFFFFF;
        };
    }

    private void sendSidebar(boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "scoreboard");
        o.addProperty("action", "set_sidebar");
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendComponent(String id, boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "scoreboard");
        o.addProperty("action", "set_component");
        o.addProperty("component", id);
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendSetAll(boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "scoreboard");
        o.addProperty("action", "set_all");
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendReset() {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "scoreboard");
        o.addProperty("action", "reset");
        MenuCache.action(o);
    }

    private static String getStr(JsonObject o, String k, String d) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d;
    }

    private static boolean getBool(JsonObject o, String k, boolean d) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : d;
    }

    private String cut(String s, int mw) {
        if (s == null) return "";
        if (mw <= 0) return "";
        if (this.font.width(s) <= mw) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("…"))) + "…";
    }
}

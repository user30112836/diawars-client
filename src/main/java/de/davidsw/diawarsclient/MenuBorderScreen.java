package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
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
import java.util.Locale;

/**
 * Border settings: master switch, particle/colour cyclers with a picker,
 * a render-distance slider, steppers for the spacing ("Abstand") and the
 * particle amount, a guarded reset and a schematic wall preview.
 *
 * <p>Colour and amount only take effect with the REDSTONE particle (the
 * server spawns them as dust with options; every other particle ignores
 * both), so those rows are disabled with an explanatory hint otherwise.
 * "Abstand" is the step width in blocks: 1 = solid wall, 8 = sparse.
 *
 * <p>Layout mirrors {@link MenuScoreboardScreen}: two columns (controls +
 * preview) when the GUI is wide enough, or when a stacked strip would not
 * fit the height; stacked (preview pinned as a fixed strip at the top) on
 * narrow, tall GUIs where both fit without scrolling. The stacked preview
 * is narrower than the controls and centred over them instead of spanning
 * the whole GUI. The preview never scrolls away; only the controls scroll,
 * clipped to the area below/beside it, when the height is short. All widths
 * derive from {@code this.width}.
 */
public class MenuBorderScreen extends MenuBaseScreen {
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_STRIDE = 24;
    private static final int HEADER_HEIGHT = 14;
    private static final int PREVIEW_H = 104;
    private static final int RESET_ARM_TICKS = 100;

    private static final String[] FALLBACK_PARTICLES = {"REDSTONE", "FLAME", "GLOW", "END_ROD", "SOUL", "ENCHANT", "PORTAL", "HEART"};
    private static final String[] FALLBACK_COLORS = {"YELLOW", "RED", "BLUE", "GREEN", "ORANGE", "PURPLE", "WHITE", "AQUA"};

    private record IconRow(ItemStack icon, int x, int y) {
    }

    private record Swatch(int x, int y, int w, int h, int argb) {
    }

    private JsonObject currentData;
    private String lastDataStr;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private boolean resetArmed = false;
    private int resetArmTicks = 0;
    /** {@code null} = settings view, {@code "particle"}/{@code "color"} = picker. */
    private String picker;

    private final List<IconRow> iconRows = new ArrayList<>();
    private final List<Swatch> swatches = new ArrayList<>();
    private int previewX = -1;
    private int previewY = -1;
    private int previewW = 0;
    private int previewH = PREVIEW_H;

    public MenuBorderScreen(Screen parent) {
        super("Border-Einstellungen", parent);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.iconRows.clear();
        this.swatches.clear();
        MenuCache.fetch("border", "");
        render(MenuCache.get("border", ""));
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch("border", "");
        }
        JsonObject d = MenuCache.get("border", "");
        if (resetArmed && --resetArmTicks <= 0) {
            resetArmed = false;
            if (d != null) {
                render(d);
            }
        }
        // Compare by value, not identity: fetches arrive every 40 ticks even
        // when nothing changed, and rebuilding then would drop hover/focus
        // (and interrupt a slider drag).
        if (d != null && !d.toString().equals(lastDataStr)) {
            if (isDefault(d)) {
                resetArmed = false;
            }
            render(d);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (picker == null && maxScroll > 0) {
            int next = scrollOffset - (int) (scrollY * 12);
            next = Math.max(0, Math.min(maxScroll, next));
            if (next != scrollOffset) {
                scrollOffset = next;
                if (currentData != null) {
                    render(currentData);
                }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Drops the particle/colour picker sub-view (used when resuming this screen, see {@link MenuStartLocation}). */
    void closePicker() {
        picker = null;
    }

    @Override
    public void onClose() {
        if (picker != null) {
            picker = null;
            if (currentData != null) {
                render(currentData);
            }
            return;
        }
        super.onClose();
    }

    private void render(JsonObject d) {
        this.clearWidgets();
        this.clearIcons();
        this.iconRows.clear();
        this.swatches.clear();
        this.previewX = -1;
        this.previewY = -1;
        if (d == null) {
            addBackButton(0);
            return;
        }
        currentData = d;
        lastDataStr = d.toString();
        if (picker != null) {
            renderPicker(d);
            return;
        }
        if (d.has("error") && d.get("error").isJsonPrimitive()) {
            String error = cut(getStr(d, "error", "Unbekannter Fehler"), Math.max(20, this.width - 40));
            this.addRenderableWidget(new StringWidget(
                    (this.width - this.font.width(error)) / 2, this.height / 2 - 4,
                    this.font.width(error), 10,
                    Component.literal(error).withStyle(ChatFormatting.RED), this.font));
            addBackButton(0);
            return;
        }

        boolean enabled = getBool(d, "enabled", true);
        String particle = getStr(d, "particleType", "REDSTONE");
        String color = getStr(d, "color", "YELLOW");
        boolean isRedstone = particle.equalsIgnoreCase("REDSTONE");
        boolean redstoneOnlyActive = enabled && isRedstone;
        boolean anyDefault = isDefault(d);
        int[] limits = readLimits(d); // [distMin, distMax, densityMin, densityMax, amountMin, amountMax]

        int availW = Math.max(1, this.width - margin * 2);
        int top = 34;
        int contentH = HEADER_HEIGHT + 26
                + HEADER_HEIGHT + ROW_STRIDE * 3
                + (enabled && !isRedstone ? 12 : 0)
                + HEADER_HEIGHT + ROW_STRIDE * 3
                + 26 + ROW_HEIGHT;
        // Stacked only when the preview strip plus the controls fit the
        // height (tall, narrow GUIs); on short GUIs a squeezed two-column
        // layout keeps the controls on screen instead of pushing them
        // into/behind a full-width preview strip.
        boolean stackedFits = top + PREVIEW_H + 8 + contentH <= this.height - 12;
        boolean twoCol = availW >= 430 || (!stackedFits && availW >= 300);
        // Stacked keeps a narrower-than-controls width (220 rather than the
        // scoreboard screen's 184: the border preview lines are longer).
        int previewWidth = twoCol
                ? Math.min(164, Math.max(124, availW * 2 / 5))
                : Math.min(220, availW);
        int controlW = twoCol ? Math.max(140, Math.min(280, availW - previewWidth - 14)) : Math.min(280, availW);
        int totalW = twoCol ? controlW + 14 + previewWidth : controlW;
        int controlX = (this.width - totalW) / 2;
        int previewColumnX = twoCol ? controlX + controlW + 14
                : controlX + Math.max(0, (controlW - previewWidth) / 2);
        this.previewW = previewWidth;
        int usableH = Math.max(40, this.height - 12 - top);
        // Stacked on a short screen: cap the strip (the schematic wall
        // shrinks, the text lines drop) so the controls keep a usable
        // area below it.
        this.previewH = twoCol
                ? Math.min(PREVIEW_H, Math.max(48, usableH))
                : Math.min(PREVIEW_H, stackedFits ? PREVIEW_H : Math.max(48, usableH * 2 / 5));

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
            addHeader(controlX, y, controlW, "Allgemein");
        }
        y += HEADER_HEIGHT;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addCheckbox(controlX, y, controlW, "Border anzeigen",
                    enabled ? "lime_wool" : "red_wool",
                    "Gesamte Border ein- oder ausblenden",
                    enabled,
                    (box, selected) -> {
                        sendSetEnabled(selected);
                        d.addProperty("enabled", selected);
                        render(d);
                    });
        }
        y += 26;

        // --- Appearance ---
        if (visible(y, HEADER_HEIGHT, controlTop, bottom)) {
            addHeader(controlX, y, controlW, "Darstellung");
        }
        y += HEADER_HEIGHT;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addCycler(controlX, y, controlW, "Partikel",
                    readStringArray(d, "particleTypes", FALLBACK_PARTICLES), particle,
                    "particleType", "particle_set", enabled,
                    "Art der Partikel, aus denen die Wand besteht.\nKlick auf den Wert öffnet die Auswahl.",
                    false);
        }
        y += ROW_STRIDE;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addCycler(controlX, y, controlW, "Farbe",
                    readStringArray(d, "colors", FALLBACK_COLORS), color,
                    "color", "color_set", redstoneOnlyActive,
                    isRedstone ? "Farbe der Partikel.\nKlick auf den Wert öffnet die Auswahl."
                            : "Farbe wirkt nur mit dem Partikel-Typ Redstone.",
                    true);
        }
        y += ROW_STRIDE;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addStepper(controlX, y, controlW, "Menge",
                    String.valueOf(getInt(d, "amount", 1)),
                    isRedstone ? "Anzahl der Partikel pro Punkt (1–"
                            + limits[5] + ")"
                            : "Menge wirkt nur mit dem Partikel-Typ Redstone.",
                    "amount", "amount", getInt(d, "amount", 1),
                    limits[4], limits[5], redstoneOnlyActive);
        }
        y += ROW_STRIDE;
        if (enabled && !isRedstone && visible(y, 10, controlTop, bottom)) {
            String note = cut("Hinweis: Farbe & Menge wirken nur mit Redstone", controlW);
            this.addRenderableWidget(new StringWidget(controlX, y, controlW, 10,
                    Component.literal(note).withStyle(ChatFormatting.YELLOW), this.font));
        }
        if (enabled && !isRedstone) {
            y += 12;
        }

        // --- Visibility ---
        if (visible(y, HEADER_HEIGHT, controlTop, bottom)) {
            addHeader(controlX, y, controlW, "Sichtbarkeit");
        }
        y += HEADER_HEIGHT;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addDistanceSlider(controlX, y, controlW, getInt(d, "renderDistance", 32),
                    limits[0], limits[1], enabled);
        }
        y += ROW_STRIDE;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addStepper(controlX, y, controlW, "Abstand horizontal",
                    String.valueOf(getInt(d, "densityHorizontal", 2)),
                    "Schrittweite in Blöcken entlang der Wand:\n1 = dichte Wand, 8 = lückenhaft.",
                    "density_h", "densityHorizontal", getInt(d, "densityHorizontal", 2),
                    limits[2], limits[3], enabled);
        }
        y += ROW_STRIDE;
        if (visible(y, ROW_HEIGHT, controlTop, bottom)) {
            addStepper(controlX, y, controlW, "Abstand vertikal",
                    String.valueOf(getInt(d, "densityVertical", 3)),
                    "Schrittweite in Blöcken in der Höhe:\n1 = dichte Wand, 8 = lückenhaft.",
                    "density_v", "densityVertical", getInt(d, "densityVertical", 3),
                    limits[2], limits[3], enabled);
        }
        y += ROW_STRIDE;

        // --- Reset ---
        y += 6;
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
                    sendPlain("reset");
                    render(d);
                }
            }).bounds(controlX, y, controlW, ROW_HEIGHT).build();
            reset.active = resetArmed || !anyDefault;
            reset.setTooltip(Tooltip.create(Component.literal("Setzt alle Border-Einstellungen zurück")));
            this.addRenderableWidget(reset);
        }

        addBackButton(0);
    }

    // --- Picker (particle / colour selection grid) --------------------------

    private void renderPicker(JsonObject d) {
        boolean isColor = "color".equals(picker);
        String[] options = isColor
                ? readStringArray(d, "colors", FALLBACK_COLORS)
                : readStringArray(d, "particleTypes", FALLBACK_PARTICLES);
        String current = isColor ? getStr(d, "color", "YELLOW") : getStr(d, "particleType", "REDSTONE");
        String field = isColor ? "color" : "particleType";
        String setAction = isColor ? "color_set" : "particle_set";

        int availW = Math.max(1, this.width - margin * 2);
        int gridW = Math.min(300, availW);
        int gx = (this.width - gridW) / 2;
        int[] fit = UiFit.fit(new int[]{118, 118}, 4, gridW, 60, 2);
        int bw = fit[0];
        int gap = Math.max(0, fit[2]);

        int y = 40;
        String heading = isColor ? "Farbe wählen" : "Partikel wählen";
        this.addRenderableWidget(new StringWidget(gx, y, gridW, 10,
                Component.literal(cut(heading, gridW)).withStyle(ChatFormatting.AQUA), this.font));
        y += 16;
        for (int i = 0; i < options.length; i++) {
            String value = options[i];
            int col = i % 2;
            int row = i / 2;
            int bx = gx + col * (bw + gap);
            int by = y + row * ROW_STRIDE;
            String label = isColor ? colorLabel(value) : particleLabel(value);
            Button btn = Button.builder(Component.literal(cut(label, bw - 10)), b -> {
                sendSetString(setAction, value);
                d.addProperty(field, value);
                picker = null;
                render(d);
            }).bounds(bx, by, bw, ROW_HEIGHT).build();
            btn.active = !value.equalsIgnoreCase(current);
            btn.setTooltip(Tooltip.create(Component.literal(
                    value.equalsIgnoreCase(current) ? label + " (aktuell)" : label)));
            this.addRenderableWidget(btn);
            if (isColor) {
                this.swatches.add(new Swatch(bx + 4, by + 6, 8, 8, colorArgb(value)));
            }
        }

        this.addRenderableWidget(CloseButton.createBack(b -> {
            picker = null;
            render(d);
        }));
        addCloseButton();
    }

    // --- Row helpers ---------------------------------------------------------

    private void addHeader(int x, int y, int w, String text) {
        this.addRenderableWidget(new StringWidget(x, y, w, 10,
                Component.literal(cut(text, w)).withStyle(ChatFormatting.AQUA), this.font));
    }

    private void addCheckbox(int x, int y, int w, String label, String icon, String tooltip,
                             boolean selected, Checkbox.OnValueChange onChange) {
        int boxX = x + 22;
        Checkbox box = Checkbox.builder(Component.literal(cut(label, Math.max(0, w - 26))), this.font)
                .pos(boxX, y)
                .selected(selected)
                .maxWidth(Math.max(20, w - 22))
                .onValueChange(onChange)
                .build();
        if (tooltip != null && !tooltip.isBlank()) {
            box.setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        this.addRenderableWidget(box);
        ItemStack stack = iconOf(icon);
        if (!stack.isEmpty()) {
            this.iconRows.add(new IconRow(stack, x + 2, y + 2));
        }
    }

    /** Row: label | ‹ | value (opens the picker) | ›. */
    private void addCycler(int x, int y, int w, String label, String[] options, String currentValue,
                           String field, String setAction, boolean active, String tooltip, boolean isColor) {
        JsonObject d = currentData;
        int idx = indexOf(options, currentValue);
        String shown = idx >= 0 ? options[idx] : currentValue;
        String display = isColor ? colorLabel(shown) : particleLabel(shown);
        String valueText = display + " · " + (idx + 1) + "/" + options.length;

        int labelW = Math.min(64, Math.max(30, w / 4));
        int avail = Math.max(60, w - labelW - 4);
        int midW = Math.max(44, avail - 24 - 2 - 24 - 2);
        int[] fit = UiFit.fit(new int[]{24, midW, 24}, 2, avail, 18, 1);
        int bwPrev = fit[0];
        int bwMid = fit[1];
        int bwNext = fit[2];
        int gap = Math.max(0, fit[3]);
        int rowX = x + labelW + 4;

        StringWidget labelWidget = new StringWidget(x, y + 5, labelW, 10,
                Component.literal(cut(label, labelW)), this.font);
        if (tooltip != null && !tooltip.isBlank()) {
            labelWidget.setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        this.addRenderableWidget(labelWidget);

        String prev = options[(idx - 1 + options.length) % options.length];
        String next = options[(idx + 1) % options.length];

        Button prevBtn = Button.builder(Component.literal("<"), b -> {
            sendSetString(setAction, prev);
            if (d != null) {
                d.addProperty(field, prev);
                render(d);
            }
        }).bounds(rowX, y, bwPrev, ROW_HEIGHT).build();
        prevBtn.active = active;
        this.addRenderableWidget(prevBtn);

        Button midBtn = Button.builder(Component.literal(cut(valueText, bwMid - 10)), b -> {
            picker = isColor ? "color" : "particle";
            if (d != null) {
                render(d);
            }
        }).bounds(rowX + bwPrev + gap, y, bwMid, ROW_HEIGHT).build();
        midBtn.active = active;
        if (tooltip != null && !tooltip.isBlank()) {
            midBtn.setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        this.addRenderableWidget(midBtn);
        if (isColor) {
            this.swatches.add(new Swatch(rowX + bwPrev + gap + bwMid - 13, y + 6, 8, 8, colorArgb(shown)));
        }

        Button nextBtn = Button.builder(Component.literal(">"), b -> {
            sendSetString(setAction, next);
            if (d != null) {
                d.addProperty(field, next);
                render(d);
            }
        }).bounds(rowX + bwPrev + gap + bwMid + gap, y, bwNext, ROW_HEIGHT).build();
        nextBtn.active = active;
        this.addRenderableWidget(nextBtn);
    }

    /** Row: label | − | value | +. Minus/plus are disabled at the bounds. */
    private void addStepper(int x, int y, int w, String label, String valueText, String tooltip,
                            String deltaAction, String field, int current, int min, int max, boolean active) {
        JsonObject d = currentData;
        int labelW = Math.min(104, Math.max(44, w * 2 / 5));
        int avail = Math.max(60, w - labelW - 4);
        int[] fit = UiFit.fit(new int[]{24, 64, 24}, 2, avail, 18, 1);
        int bwMinus = fit[0];
        int bwVal = fit[1];
        int bwPlus = fit[2];
        int gap = Math.max(0, fit[3]);
        int rowX = x + labelW + 4;

        StringWidget labelWidget = new StringWidget(x, y + 5, labelW, 10,
                Component.literal(cut(label, labelW)), this.font);
        if (tooltip != null && !tooltip.isBlank()) {
            labelWidget.setTooltip(Tooltip.create(Component.literal(tooltip)));
        }
        this.addRenderableWidget(labelWidget);

        Button minusBtn = Button.builder(Component.literal("−"), b -> {
            int v = Math.max(min, current - 1);
            sendDelta(deltaAction, -1);
            if (d != null) {
                d.addProperty(field, v);
                render(d);
            }
        }).bounds(rowX, y, bwMinus, ROW_HEIGHT).build();
        minusBtn.active = active && current > min;
        this.addRenderableWidget(minusBtn);

        int valX = rowX + bwMinus + gap;
        int textW = this.font.width(valueText);
        MutableComponent valueComp = Component.literal(valueText);
        if (!active) {
            valueComp.withStyle(ChatFormatting.GRAY);
        }
        this.addRenderableWidget(new StringWidget(
                valX + Math.max(0, (bwVal - textW) / 2), y + 5, Math.min(bwVal, textW), 10,
                valueComp, this.font));

        Button plusBtn = Button.builder(Component.literal("+"), b -> {
            int v = Math.min(max, current + 1);
            sendDelta(deltaAction, 1);
            if (d != null) {
                d.addProperty(field, v);
                render(d);
            }
        }).bounds(valX + bwVal + gap, y, bwPlus, ROW_HEIGHT).build();
        plusBtn.active = active && current < max;
        this.addRenderableWidget(plusBtn);
    }

    private void addDistanceSlider(int x, int y, int w, int current, int min, int max, boolean active) {
        double fraction = max > min ? (double) (current - min) / (max - min) : 0.0;
        AbstractSliderButton slider = new AbstractSliderButton(x, y, w, ROW_HEIGHT,
                Component.literal("Sichtweite: " + current + " Blöcke"), fraction) {
            @Override
            protected void updateMessage() {
                this.setMessage(Component.literal("Sichtweite: " + sliderValue(this.value, min, max) + " Blöcke"));
            }

            @Override
            protected void applyValue() {
                int v = sliderValue(this.value, min, max);
                JsonObject dd = currentData;
                if (dd != null && v != getInt(dd, "renderDistance", 32)) {
                    dd.addProperty("renderDistance", v);
                    sendSetInt("set_distance", v);
                    render(dd);
                }
            }
        };
        slider.active = active;
        slider.setTooltip(Tooltip.create(Component.literal(
                "Wie weit die Border um dich herum angezeigt wird (" + min + "–" + max + " Blöcke)")));
        this.addRenderableWidget(slider);
    }

    private static int sliderValue(double fraction, int min, int max) {
        double f = Math.max(0.0, Math.min(1.0, fraction));
        return min + (int) Math.round(f * (max - min));
    }

    // --- Preview -------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("border", "");
        if (d == null) {
            e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        drawPreview(e, d);
        for (IconRow row : iconRows) {
            e.item(row.icon(), row.x(), row.y());
        }
        for (Swatch s : swatches) {
            e.fill(s.x(), s.y(), s.x() + s.w(), s.y() + s.h(), s.argb());
            e.fill(s.x(), s.y(), s.x() + s.w(), s.y() + 1, 0xFFFFFFFF);
            e.fill(s.x(), s.y() + s.h() - 1, s.x() + s.w(), s.y() + s.h(), 0xFF555555);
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

        boolean enabled = getBool(d, "enabled", true);
        if (!enabled) {
            e.text(this.font, Component.literal(cut("Border ist deaktiviert", this.previewW - 16))
                    .withStyle(ChatFormatting.GRAY), x1 + 8, y1 + 22, 0xFFAAAAAA);
            return;
        }

        String particle = getStr(d, "particleType", "REDSTONE");
        String color = getStr(d, "color", "YELLOW");
        boolean isRedstone = particle.equalsIgnoreCase("REDSTONE");
        int dh = Math.max(1, getInt(d, "densityHorizontal", 2));
        int dv = Math.max(1, getInt(d, "densityVertical", 3));
        int amount = Math.max(1, getInt(d, "amount", 1));

        int wallX = x1 + 8;
        int wallY = y1 + 20;
        int wallW = this.previewW - 16;
        // Full height: 52px wall + both text lines. Shorter (capped) boxes
        // shrink the wall; below 60px the text lines are dropped entirely.
        int wallH = this.previewH >= 60
                ? Math.max(8, Math.min(52, this.previewH - 52))
                : Math.max(4, this.previewH - 24);
        e.fill(wallX, wallY, wallX + wallW, wallY + wallH, 0xFF1A1A1A);
        int argb = isRedstone ? colorArgb(color) : particleArgb(particle);
        int dot = amount <= 1 ? 2 : amount <= 3 ? 3 : 4;
        int stepX = 3 + dh * 2;
        int stepY = 3 + dv * 2;
        for (int yy = wallY + 2; yy + dot <= wallY + wallH - 2; yy += stepY) {
            for (int xx = wallX + 2; xx + dot <= wallX + wallW - 2; xx += stepX) {
                e.fill(xx, yy, xx + dot, yy + dot, argb);
            }
        }

        if (this.previewH < 60) {
            return;
        }
        int maxW = this.previewW - 16;
        String line1 = "Partikel: " + particleLabel(particle)
                + (isRedstone ? " · " + colorLabel(color) : "");
        String line2 = "Abstand horiz./vert.: " + dh + "/" + dv + " · Menge: " + amount
                + " · Sichtweite: " + getInt(d, "renderDistance", 32);
        e.text(this.font, Component.literal(cut(line1, maxW)).withStyle(ChatFormatting.GRAY),
                x1 + 8, y2 - 26, 0xFFAAAAAA);
        e.text(this.font, Component.literal(cut(line2, maxW)).withStyle(ChatFormatting.GRAY),
                x1 + 8, y2 - 15, 0xFFAAAAAA);
    }

    // --- Sending -------------------------------------------------------------

    private void sendPlain(String action) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "border");
        o.addProperty("action", action);
        MenuCache.action(o);
    }

    private void sendSetEnabled(boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "border");
        o.addProperty("action", "set_enabled");
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendSetString(String action, String value) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "border");
        o.addProperty("action", action);
        o.addProperty("value", value);
        MenuCache.action(o);
    }

    private void sendSetInt(String action, int value) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "border");
        o.addProperty("action", action);
        o.addProperty("value", value);
        MenuCache.action(o);
    }

    private void sendDelta(String action, int delta) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "border");
        o.addProperty("action", action);
        o.addProperty("delta", delta);
        MenuCache.action(o);
    }

    // --- Data helpers --------------------------------------------------------

    private boolean isDefault(JsonObject d) {
        if (d.has("isDefault") && d.get("isDefault").isJsonPrimitive()) {
            return d.get("isDefault").getAsBoolean();
        }
        return getBool(d, "enabled", true)
                && getStr(d, "particleType", "REDSTONE").equalsIgnoreCase("REDSTONE")
                && getStr(d, "color", "YELLOW").equalsIgnoreCase("YELLOW")
                && getInt(d, "renderDistance", 32) == 32
                && getInt(d, "densityHorizontal", 2) == 2
                && getInt(d, "densityVertical", 3) == 3
                && getInt(d, "amount", 1) == 1;
    }

    private static int[] readLimits(JsonObject d) {
        int[] fallback = {8, 64, 1, 8, 1, 10};
        if (!(d.has("limits") && d.get("limits").isJsonObject())) {
            return fallback;
        }
        JsonObject l = d.getAsJsonObject("limits");
        return new int[]{
                getInt(l, "renderDistanceMin", fallback[0]),
                getInt(l, "renderDistanceMax", fallback[1]),
                getInt(l, "densityMin", fallback[2]),
                getInt(l, "densityMax", fallback[3]),
                getInt(l, "amountMin", fallback[4]),
                getInt(l, "amountMax", fallback[5])
        };
    }

    private static String[] readStringArray(JsonObject d, String key, String[] fallback) {
        if (d.has(key) && d.get(key).isJsonArray()) {
            JsonArray arr = d.getAsJsonArray(key);
            List<String> out = new ArrayList<>();
            for (JsonElement el : arr) {
                if (el.isJsonPrimitive()) {
                    out.add(el.getAsString());
                }
            }
            if (!out.isEmpty()) {
                return out.toArray(new String[0]);
            }
        }
        return fallback;
    }

    private static int indexOf(String[] options, String value) {
        for (int i = 0; i < options.length; i++) {
            if (options[i].equalsIgnoreCase(value)) {
                return i;
            }
        }
        return 0;
    }

    /** Only fully-inside rows become widgets: partially scrolled-out rows
     *  must not slide under the pinned preview (or off the bottom edge)
     *  where they would peek out beside it and stay clickable while hidden. */
    private static boolean visible(int y, int h, int top, int bottom) {
        return y >= top && y + h <= bottom;
    }

    private static String particleLabel(String type) {
        return switch (type.toUpperCase(Locale.ROOT)) {
            case "REDSTONE" -> "Redstone";
            case "FLAME" -> "Flamme";
            case "GLOW" -> "Glühen";
            case "END_ROD" -> "End";
            case "SOUL" -> "Seelenfeuer";
            case "ENCHANT" -> "Verzauberung";
            case "PORTAL" -> "Portal";
            case "HEART" -> "Herz";
            default -> type;
        };
    }

    private static String colorLabel(String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "YELLOW" -> "Gelb";
            case "RED" -> "Rot";
            case "BLUE" -> "Blau";
            case "GREEN" -> "Grün";
            case "ORANGE" -> "Orange";
            case "PURPLE" -> "Lila";
            case "WHITE" -> "Weiß";
            case "AQUA" -> "Aqua";
            default -> name;
        };
    }

    /** Bukkit colour values for the named border colours. */
    private static int colorArgb(String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "YELLOW" -> 0xFFFFFF00;
            case "RED" -> 0xFFFF0000;
            case "BLUE" -> 0xFF0000FF;
            case "GREEN" -> 0xFF00FF00;
            case "ORANGE" -> 0xFFFFA500;
            case "PURPLE" -> 0xFF800080;
            case "WHITE" -> 0xFFFFFFFF;
            case "AQUA" -> 0xFF00FFFF;
            default -> 0xFFFFFFFF;
        };
    }

    /** Representative preview colour per particle type. */
    private static int particleArgb(String type) {
        return switch (type.toUpperCase(Locale.ROOT)) {
            case "FLAME" -> 0xFFFF8C00;
            case "GLOW" -> 0xFFFFE0A0;
            case "END_ROD" -> 0xFFFFFFFF;
            case "SOUL" -> 0xFF7DE8E0;
            case "ENCHANT" -> 0xFFC080FF;
            case "PORTAL" -> 0xFFFF40C0;
            case "HEART" -> 0xFFFF6080;
            default -> 0xFFFFFFFF;
        };
    }

    private static String getStr(JsonObject o, String k, String d) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d;
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d;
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

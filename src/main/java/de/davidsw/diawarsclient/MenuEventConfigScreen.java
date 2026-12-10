package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Map;

/**
 * Event configuration in three tabs (Allgemein / Spielregeln / Effekte),
 * like the tabbed vault screen. Only the tab content scrolls; every row is
 * always laid out and clipped by the viewport, so nothing is unreachable on
 * short screens. Labels come from the server ({@code label} fields, gameMode
 * label); effects have explicit -/+ steppers (the server also understands
 * right-click decrease, see handleEventConfigAction). Clearing the starting
 * inventory asks for confirmation (MenuVaultConfirmScreen pattern).
 */
public class MenuEventConfigScreen extends MenuBaseScreen {
    private static final int TAB_GENERAL = 0;
    private static final int TAB_GAMERULES = 1;
    private static final int TAB_EFFECTS = 2;

    private static final Map<String, String> GAMERULE_ICONS = Map.of(
            "keep-inventory", "totem_of_undying",
            "mob-griefing", "creeper_head",
            "mob-drops", "rotten_flesh",
            "advance-weather", "water_bucket",
            "block-drops", "cobblestone");
    private static final Map<String, String> EFFECT_ICONS = Map.of(
            "SPEED", "sugar",
            "JUMP_BOOST", "rabbit_foot",
            "NIGHT_VISION", "golden_carrot",
            "FIRE_RESISTANCE", "magma_cream",
            "RESISTANCE", "shield",
            "STRENGTH", "blaze_powder",
            "SATURATION", "cooked_beef");

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_GENERAL;
    private int scrollOffset = 0;
    private int maxScroll = 0;

    public MenuEventConfigScreen(Screen parent) { super("Event-Konfiguration", parent); }

    @Override protected void init() {
        this.clearWidgets(); this.clearIcons();
        MenuCache.fetch("event_config", "");
        JsonObject d = MenuCache.get("event_config", "");
        lastData = d;
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    @Override public void tick() {
        if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("event_config", ""); }
        JsonObject d = MenuCache.get("event_config", "");
        if (d == null || (lastData != null && d.toString().equals(lastData.toString()))) return;
        lastData = d;
        this.clearWidgets(); this.clearIcons();
        render(d);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject d = MenuCache.get("event_config", "");
                if (d != null) { this.clearWidgets(); this.clearIcons(); render(d); }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void selectTab(int target) {
        if (tab == target) return;
        tab = target;
        scrollOffset = 0;
        maxScroll = 0;
        JsonObject d = MenuCache.get("event_config", "");
        this.clearWidgets(); this.clearIcons();
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        if (!getBool(d, "available", false)) { addBackButton(this.height - 34); return; }
        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;

        // ---- Tab row ----
        String[] tabLabels = {"Allgemein", "Spielregeln", "Effekte"};
        int[] fit = UiFit.fit(new int[]{110, 120, 110}, 8, w, 60, 4);
        int gap = fit[fit.length - 1];
        int totalW = fit[0] + fit[1] + fit[2] + gap * 2;
        int tx = x + (w - totalW) / 2;
        int y = 32;
        for (int i = 0; i < tabLabels.length; i++) {
            final int target = i;
            Button tabButton = Button.builder(Component.literal(cut(tabLabels[i], fit[i] - 8)),
                    b -> selectTab(target)).bounds(tx, y, fit[i], 20).build();
            tabButton.active = tab != i;
            this.addRenderableWidget(tabButton);
            tx += fit[i] + gap;
        }

        int top = 62;
        int bottom = this.height - 38;
        int viewportH = Math.max(20, bottom - top);
        int cy = 0;
        if (tab == TAB_GENERAL) {
            cy = renderGeneral(d, x, cy, w, top, bottom);
        } else if (tab == TAB_GAMERULES) {
            cy = renderGamerules(d, x, cy, w, top, bottom);
        } else {
            cy = renderEffects(d, x, cy, w, top, bottom);
        }

        maxScroll = Math.max(0, cy - viewportH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        addBackButton(this.height - 34);
    }

    private int renderGeneral(JsonObject d, int x, int cy, int w, int top, int bottom) {
        String modeLabel = getStr(d, "gameModeLabel", "");
        if (modeLabel.isEmpty()) modeLabel = gameModeName(getStr(d, "gameMode", "?"));
        cy = addHeader(x, cy, w, top, bottom, "Spielmodus");
        cy = addFullButton(x, cy, w, top, bottom, "Spielmodus: " + modeLabel, "iron_sword",
                "Gilt f\u00fcr Beitretende \u2013 klicken zum Wechseln", true,
                () -> sendAction("gamemode"));

        boolean adv = getBool(d, "advanceTime", true);
        int fixedTime = getInt(d, "fixedTime", 0);
        cy = addHeader(x, cy, w, top, bottom, "Tageszeit");
        cy = addFullButton(x, cy, w, top, bottom,
                "Zeit: " + (adv ? "L\u00e4uft normal" : "Fixiert (" + fixedTime + " Ticks)"),
                adv ? "clock" : "sunflower",
                adv ? "Die Tageszeit l\u00e4uft normal weiter \u2013 klicken zum Fixieren"
                    : "Die Tageszeit ist fixiert \u2013 klicken zum Laufenlassen",
                true, () -> sendAction("time_mode"));
        if (!adv) {
            String clock = clockLabel(fixedTime);
            int stepW = 64;
            int midW = w - stepW * 2 - 8;
            cy = addStepperRow(x, cy, w, top, bottom,
                    new StepperSpec("-1000", () -> sendDelta(-1000), "1000 Ticks zur\u00fcck"),
                    new StepperSpec(clock, null, "Fixierte Tageszeit: " + fixedTime + " Ticks (" + clock + ")"),
                    new StepperSpec("+1000", () -> sendDelta(1000), "1000 Ticks vor"),
                    stepW, midW);
        }

        boolean hasCustomInv = getBool(d, "hasCustomInventory", false);
        cy = addHeader(x, cy, w, top, bottom, "Start-Inventar");
        cy = addNote(x, cy, w, top, bottom,
                hasCustomInv
                        ? "Konfiguriert: Beitretende starten mit deinem gespeicherten Inventar."
                        : "Standard: Beitretende starten mit leerem Inventar.");
        cy = addFullButton(x, cy, w, top, bottom, "Aktuelles Inventar speichern", "chest",
                "Speichert dein jetziges Inventar als Start-Inventar f\u00fcr Beitretende",
                true, () -> sendAction("inv_save"));
        String eventName = getStr(d, "eventName", "");
        String confirmText = "Start-Inventar" + (eventName.isEmpty() ? "" : " von \u201e" + eventName + "\u201c")
                + " wirklich leeren?\nBeitretende starten dann wieder mit leerem Inventar.";
        cy = addFullButton(x, cy, w, top, bottom, "Start-Inventar leeren", "barrier",
                "Setzt das Start-Inventar zur\u00fcck auf leer", hasCustomInv,
                () -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("menu", "event_config");
                    o.addProperty("action", "inv_clear");
                    openChild(new MenuVaultConfirmScreen(this, "Start-Inventar leeren", confirmText, "Leeren", o));
                });
        return cy;
    }

    private int renderGamerules(JsonObject d, int x, int cy, int w, int top, int bottom) {
        cy = addHeader(x, cy, w, top, bottom, "Spielregeln");
        JsonArray rules = arr(d, "gamerules");
        if (rules.isEmpty()) {
            cy = addNote(x, cy, w, top, bottom, "Keine Spielregeln verf\u00fcgbar.");
        }
        for (JsonElement el : rules) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            String key = getStr(r, "key", "");
            String label = getStr(r, "label", key);
            boolean en = getBool(r, "enabled", true);
            String icon = GAMERULE_ICONS.getOrDefault(key, "paper");
            cy = addFullButton(x, cy, w, top, bottom,
                    label + ": " + (en ? "An" : "Aus"), icon,
                    "Klicken zum Umschalten", true,
                    () -> {
                        JsonObject o = new JsonObject();
                        o.addProperty("menu", "event_config");
                        o.addProperty("action", "gamerule");
                        o.addProperty("key", key);
                        MenuCache.action(o);
                    });
        }
        return cy;
    }

    private int renderEffects(JsonObject d, int x, int cy, int w, int top, int bottom) {
        cy = addHeader(x, cy, w, top, bottom, "Effekte");
        cy = addNote(x, cy, w, top, bottom, "Dauereffekte f\u00fcr Beitretende \u2013 Stufe 0 bis 5 (\u2013/+).");
        JsonArray effects = arr(d, "effects");
        for (JsonElement el : effects) {
            if (!el.isJsonObject()) continue;
            JsonObject ef = el.getAsJsonObject();
            String type = getStr(ef, "type", "");
            String label = getStr(ef, "label", type);
            int level = getInt(ef, "level", 0);
            String pips = "\u25cf".repeat(Math.max(0, Math.min(5, level))) + "\u25cb".repeat(Math.max(0, 5 - Math.max(0, Math.min(5, level))));
            String midLabel = label + " \u2013 " + (level == 0 ? "Aus" : "Stufe " + level + " " + pips);
            int stepW = 36;
            int midW = w - stepW * 2 - 8;
            String icon = EFFECT_ICONS.getOrDefault(type, "potion");
            cy = addStepperRow(x, cy, w, top, bottom,
                    new StepperSpec("\u2013", () -> sendEffect(type, true), "Stufe verringern"),
                    new StepperSpec(midLabel, null, type + ": Stufe " + level + " von 5"),
                    new StepperSpec("+", () -> sendEffect(type, false), "Stufe erh\u00f6hen (max. 5)"),
                    stepW, midW, icon);
        }
        return cy;
    }

    private record StepperSpec(String label, Runnable press, String tooltip) {}

    /** One [-][display][+] row; press == null renders the middle as a disabled display button. */
    private int addStepperRow(int x, int cy, int w, int top, int bottom,
                              StepperSpec left, StepperSpec mid, StepperSpec right,
                              int stepW, int midW) {
        return addStepperRow(x, cy, w, top, bottom, left, mid, right, stepW, midW, null);
    }

    private int addStepperRow(int x, int cy, int w, int top, int bottom,
                              StepperSpec left, StepperSpec mid, StepperSpec right,
                              int stepW, int midW, String midIcon) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 20 <= bottom) {
            Button lb = Button.builder(Component.literal(cut(left.label(), stepW - 6)), p -> left.press().run())
                    .bounds(x, drawY, stepW, 20).build();
            if (left.tooltip() != null) lb.setTooltip(Tooltip.create(Component.literal(left.tooltip())));
            this.addRenderableWidget(lb);

            Button mb = Button.builder(Component.literal(cut(mid.label(), Math.max(0, midW - 26))), p -> {})
                    .bounds(x + stepW + 4, drawY, midW, 20).build();
            mb.active = false;
            if (mid.tooltip() != null) mb.setTooltip(Tooltip.create(Component.literal(mid.tooltip())));
            if (midIcon != null && !midIcon.isEmpty()) this.addIconButton(mb, midIcon);
            else this.addRenderableWidget(mb);

            Button rb = Button.builder(Component.literal(cut(right.label(), stepW - 6)), p -> right.press().run())
                    .bounds(x + stepW + 4 + midW + 4, drawY, stepW, 20).build();
            if (right.tooltip() != null) rb.setTooltip(Tooltip.create(Component.literal(right.tooltip())));
            this.addRenderableWidget(rb);
        }
        return cy + 24;
    }

    private int addHeader(int x, int cy, int w, int top, int bottom, String text) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 12 <= bottom) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.AQUA), this.font));
        }
        return cy + 16;
    }

    private int addNote(int x, int cy, int w, int top, int bottom, String text) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 12 <= bottom) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.GRAY), this.font));
        }
        return cy + 16;
    }

    private int addFullButton(int x, int cy, int w, int top, int bottom, String label, String icon,
                              String tooltip, boolean enabled, Runnable press) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 20 <= bottom) {
            Button b = Button.builder(Component.literal(cut(label, Math.max(0, w - 26))), p -> press.run())
                    .bounds(x, drawY, w, 20).build();
            b.active = enabled;
            if (tooltip != null && !tooltip.isBlank()) {
                b.setTooltip(Tooltip.create(Component.literal(tooltip)));
            }
            if (icon != null && !icon.isEmpty()) this.addIconButton(b, icon);
            else this.addRenderableWidget(b);
        }
        return cy + 24;
    }

    private void sendAction(String action) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", action);
        MenuCache.action(o);
    }

    private void sendDelta(int delta) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "time_delta");
        o.addProperty("delta", delta);
        MenuCache.action(o);
    }

    private void sendEffect(String type, boolean rightClick) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "effect");
        o.addProperty("type", type);
        o.addProperty("rightClick", rightClick);
        MenuCache.action(o);
    }

    /** Minecraft ticks -> clock time (0 ticks = 06:00). */
    private static String clockLabel(int ticks) {
        int t = ((ticks % 24000) + 24000) % 24000;
        int hour = (t / 1000 + 6) % 24;
        int minute = (t % 1000) * 60 / 1000;
        return t + " Ticks \u00b7 " + String.format("%02d:%02d", hour, minute);
    }

    private static String gameModeName(String mode) {
        return switch (mode) {
            case "CREATIVE" -> "Kreativ";
            case "ADVENTURE" -> "Abenteuer";
            case "SPECTATOR" -> "Zuschauen";
            default -> "Überleben";
        };
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("event_config", "");
        if (d == null) e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
        else if (!getBool(d, "available", false)) e.centeredText(this.font, Component.literal(getStr(d, "error", "Nicht verf\u00fcgbar")), this.width / 2, this.height / 2, 0xFFFF5555);
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : dflt; }
    private static int getInt(JsonObject o, String k, int dflt) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : dflt; }
    private static boolean getBool(JsonObject o, String k, boolean dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : dflt; }
    private String cut(String s, int mw) { if (s == null) return ""; if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("\u2026"))) + "\u2026"; }
}

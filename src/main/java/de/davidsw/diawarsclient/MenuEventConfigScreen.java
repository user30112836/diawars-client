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
import java.util.Map;

/**
 * Event configuration in three tabs (Allgemein / Spielregeln / Effekte),
 * like the tabbed vault screen. Only the tab content scrolls; every row is
 * always laid out and clipped by the viewport, so nothing is unreachable on
 * short screens. Labels come from the server ({@code label} fields, gameMode
 * label); the Spielregeln tab follows the border/sidebar settings (280px
 * column, checkbox rows with icons/tooltips, Alle an/aus, guarded reset);
 * effects have explicit -/+ steppers (the server also understands
 * right-click decrease, see handleEventConfigAction). Clearing the starting
 * inventory asks for confirmation (MenuVaultConfirmScreen pattern).
 */
public class MenuEventConfigScreen extends MenuBaseScreen {
    private static final int TAB_GENERAL = 0;
    private static final int TAB_GAMERULES = 1;
    private static final int TAB_EFFECTS = 2;

    private static final Map<String, String> GAMERULE_ICONS = Map.ofEntries(
            Map.entry("keep-inventory", "totem_of_undying"),
            Map.entry("mob-griefing", "creeper_head"),
            Map.entry("mob-drops", "rotten_flesh"),
            Map.entry("advance-weather", "water_bucket"),
            Map.entry("block-drops", "cobblestone"),
            Map.entry("immediate-respawn", "respawn_anchor"),
            Map.entry("natural-regeneration", "golden_carrot"),
            Map.entry("fall-damage", "feather"),
            Map.entry("fire-damage", "fire_charge"),
            Map.entry("drowning-damage", "pufferfish"),
            Map.entry("freeze-damage", "powder_snow_bucket"),
            Map.entry("tnt-explodes", "tnt"),
            Map.entry("projectiles-can-break-blocks", "arrow"),
            Map.entry("spawn-monsters", "zombie_head"),
            Map.entry("locator-bar", "compass"),
            Map.entry("show-death-messages", "skeleton_skull"),
            Map.entry("spawn-phantoms", "phantom_membrane"),
            Map.entry("spawn-wardens", "sculk"),
            Map.entry("raids", "ominous_bottle"),
            Map.entry("spawner-blocks-work", "spawner"),
            Map.entry("lava-source-conversion", "lava_bucket"),
            Map.entry("water-source-conversion", "water_bucket"));
    private static final Map<String, String> EFFECT_ICONS = Map.ofEntries(
            Map.entry("SPEED", "sugar"),
            Map.entry("JUMP_BOOST", "rabbit_foot"),
            Map.entry("NIGHT_VISION", "golden_carrot"),
            Map.entry("FIRE_RESISTANCE", "magma_cream"),
            Map.entry("RESISTANCE", "shield"),
            Map.entry("STRENGTH", "blaze_powder"),
            Map.entry("SATURATION", "cooked_beef"),
            Map.entry("HASTE", "golden_pickaxe"),
            Map.entry("REGENERATION", "ghast_tear"),
            Map.entry("WATER_BREATHING", "turtle_helmet"),
            Map.entry("SLOW_FALLING", "feather"),
            Map.entry("GLOWING", "glow_ink_sac"),
            Map.entry("ABSORPTION", "golden_apple"),
            Map.entry("HEALTH_BOOST", "enchanted_golden_apple"),
            Map.entry("CONDUIT_POWER", "nautilus_shell"),
            Map.entry("INVISIBILITY", "fermented_spider_eye"));

    private static final int RESET_ARM_TICKS = 100;

    private record IconRow(ItemStack icon, int x, int y) {}

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_GENERAL;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private boolean resetArmed = false;
    private int resetArmTicks = 0;
    private final List<IconRow> iconRows = new ArrayList<>();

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
        if (resetArmed && --resetArmTicks <= 0) {
            resetArmed = false;
            JsonObject cur = MenuCache.get("event_config", "");
            if (cur != null) render(cur);
        }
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
        this.iconRows.clear();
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

    /**
     * Spielregeln like the border/sidebar settings: 280px control column,
     * aqua section header with the enabled count, checkbox rows (icon +
     * label + descriptive tooltip), a yellow note, the Alle an/aus bulk
     * pair and a guarded two-click reset.
     */
    private int renderGamerules(JsonObject d, int x, int cy, int w, int top, int bottom) {
        int controlW = Math.min(280, w);
        int cx = x + (w - controlW) / 2;
        JsonArray rules = arr(d, "gamerules");
        if (rules.isEmpty()) {
            cy = addHeader(cx, cy, controlW, top, bottom, "Spielregeln");
            cy = addNote(cx, cy, controlW, top, bottom, "Keine Spielregeln verf\u00fcgbar.");
            return cy;
        }

        int enabledCount = 0;
        boolean isDefault = true;
        for (JsonElement el : rules) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            if (getBool(r, "enabled", true)) enabledCount++;
            boolean dflt = r.has("default") && r.get("default").isJsonPrimitive()
                    ? r.get("default").getAsBoolean()
                    : !"keep-inventory".equals(getStr(r, "key", ""));
            if (getBool(r, "enabled", true) != dflt) isDefault = false;
        }
        if (isDefault) resetArmed = false;

        // Center vertically when everything fits (border/sidebar pattern).
        int contentH = 16 + rules.size() * 24 + 16 + 4 + 24 + 6 + 24;
        int viewportH = Math.max(20, bottom - top);
        if (contentH < viewportH) cy += (viewportH - contentH) / 2;

        cy = addHeader(cx, cy, controlW, top, bottom,
                "Spielregeln (" + enabledCount + "/" + rules.size() + ")");
        for (JsonElement el : rules) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            String key = getStr(r, "key", "");
            String label = getStr(r, "label", key);
            String description = getStr(r, "description", "");
            boolean en = getBool(r, "enabled", true);
            String icon = GAMERULE_ICONS.getOrDefault(key, "paper");
            cy = addCheckboxRow(cx, cy, controlW, top, bottom, label, icon,
                    description.isBlank() ? "Klicken zum Umschalten" : description,
                    en, (box, selected) -> sendGamerule(key, selected));
        }
        cy = addYellowNote(cx, cy, controlW, top, bottom,
                "Hinweis: Spielregeln wirken f\u00fcr die ganze Event-Welt.");

        // Bulk toggles.
        cy += 4;
        int bulkGap = 4;
        int bulkW = Math.max(20, (controlW - bulkGap) / 2);
        int bulkY = top + cy - scrollOffset;
        if (bulkY >= top && bulkY + 20 <= bottom) {
            Button allOn = Button.builder(Component.literal(cut("Alle an", bulkW - 10)),
                    b -> sendGamerulesSetAll(true)).bounds(cx, bulkY, bulkW, 20).build();
            allOn.active = enabledCount < rules.size();
            allOn.setTooltip(Tooltip.create(Component.literal("Alle Spielregeln einschalten")));
            this.addRenderableWidget(allOn);
            Button allOff = Button.builder(Component.literal(cut("Alle aus", bulkW - 10)),
                    b -> sendGamerulesSetAll(false)).bounds(cx + bulkW + bulkGap, bulkY, bulkW, 20).build();
            allOff.active = enabledCount > 0;
            allOff.setTooltip(Tooltip.create(Component.literal("Alle Spielregeln ausschalten")));
            this.addRenderableWidget(allOff);
        }
        cy += 24;

        // Guarded reset (two-click arm like border/sidebar).
        cy += 6;
        int resetY = top + cy - scrollOffset;
        if (resetY >= top && resetY + 20 <= bottom) {
            String resetText = resetArmed ? "Wirklich zur\u00fccksetzen?" : "Auf Standard zur\u00fccksetzen";
            MutableComponent resetLabel = Component.literal(cut(resetText, controlW - 10));
            if (resetArmed) resetLabel.withStyle(ChatFormatting.RED);
            Button reset = Button.builder(resetLabel, b -> {
                if (!resetArmed) {
                    resetArmed = true;
                    resetArmTicks = RESET_ARM_TICKS;
                    render(d);
                } else {
                    resetArmed = false;
                    sendGamerulesReset();
                    render(d);
                }
            }).bounds(cx, resetY, controlW, 20).build();
            reset.active = resetArmed || !isDefault;
            reset.setTooltip(Tooltip.create(Component.literal("Setzt alle Spielregeln auf den Standard zur\u00fcck")));
            this.addRenderableWidget(reset);
        }
        cy += 24;
        return cy;
    }

    /** Border/sidebar style checkbox row: item icon left, checkbox with label right of it. */
    private int addCheckboxRow(int x, int cy, int w, int top, int bottom, String label, String icon,
                               String tooltip, boolean selected, Checkbox.OnValueChange onChange) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 20 <= bottom) {
            int boxX = x + 22;
            Checkbox box = Checkbox.builder(Component.literal(cut(label, Math.max(0, w - 26))), this.font)
                    .pos(boxX, drawY)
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
                this.iconRows.add(new IconRow(stack, x + 2, drawY + 2));
            }
        }
        return cy + 24;
    }

    private int addYellowNote(int x, int cy, int w, int top, int bottom, String text) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 12 <= bottom) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.YELLOW), this.font));
        }
        return cy + 16;
    }

    private void sendGamerule(String key, boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "gamerule");
        o.addProperty("key", key);
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendGamerulesSetAll(boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "gamerules_set_all");
        o.addProperty("enabled", enabled);
        MenuCache.action(o);
    }

    private void sendGamerulesReset() {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "gamerules_reset");
        MenuCache.action(o);
    }

    private void sendEffectsReset() {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "effects_reset");
        MenuCache.action(o);
    }

    private int renderEffects(JsonObject d, int x, int cy, int w, int top, int bottom) {
        cy = addHeader(x, cy, w, top, bottom, "Effekte");
        cy = addNote(x, cy, w, top, bottom, "Dauereffekte f\u00fcr Beitretende \u2013 Stufe 0 bis zum Maximum je Effekt (\u2013/+).");
        JsonArray effects = arr(d, "effects");
        boolean anyActive = false;
        for (JsonElement el : effects) {
            if (!el.isJsonObject()) continue;
            JsonObject ef = el.getAsJsonObject();
            String type = getStr(ef, "type", "");
            String label = getStr(ef, "label", type);
            int level = getInt(ef, "level", 0);
            if (level > 0) anyActive = true;
            int maxLevel = Math.max(1, getInt(ef, "maxLevel", 5));
            int filled = Math.max(0, Math.min(maxLevel, level));
            String pips = "\u25cf".repeat(filled) + "\u25cb".repeat(maxLevel - filled);
            String midLabel = label + " \u2013 " + (level == 0 ? "Aus" : "Stufe " + level + " " + pips);
            int stepW = 36;
            int midW = w - stepW * 2 - 8;
            String icon = EFFECT_ICONS.getOrDefault(type, "potion");
            cy = addStepperRow(x, cy, w, top, bottom,
                    new StepperSpec("\u2013", () -> sendEffect(type, true), "Stufe verringern", level > 0),
                    new StepperSpec(midLabel, null, type + ": Stufe " + level + " von " + maxLevel),
                    new StepperSpec("+", () -> sendEffect(type, false), "Stufe erh\u00f6hen (max. " + maxLevel + ")", level < maxLevel),
                    stepW, midW, icon);
        }

        // Guarded reset like the Spielregeln tab: clears every configured effect.
        if (!anyActive) resetArmed = false;
        cy += 6;
        int resetY = top + cy - scrollOffset;
        if (resetY >= top && resetY + 20 <= bottom) {
            String resetText = resetArmed ? "Wirklich zur\u00fccksetzen?" : "Effekte zur\u00fccksetzen";
            MutableComponent resetLabel = Component.literal(cut(resetText, w - 10));
            if (resetArmed) resetLabel.withStyle(ChatFormatting.RED);
            Button reset = Button.builder(resetLabel, b -> {
                if (!resetArmed) {
                    resetArmed = true;
                    resetArmTicks = RESET_ARM_TICKS;
                    render(d);
                } else {
                    resetArmed = false;
                    sendEffectsReset();
                    render(d);
                }
            }).bounds(x, resetY, w, 20).build();
            reset.active = resetArmed || anyActive;
            reset.setTooltip(Tooltip.create(Component.literal("Entfernt alle konfigurierten Effekte")));
            this.addRenderableWidget(reset);
        }
        cy += 24;
        return cy;
    }

    private record StepperSpec(String label, Runnable press, String tooltip, boolean enabled) {
        StepperSpec(String label, Runnable press, String tooltip) {
            this(label, press, tooltip, press != null);
        }
    }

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
            lb.active = left.enabled();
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
            rb.active = right.enabled();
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
        for (IconRow row : this.iconRows) {
            e.item(row.icon(), row.x(), row.y());
        }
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

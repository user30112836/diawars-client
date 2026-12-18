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
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Event configuration in three tabs (Allgemein / Spielregeln / Effekte),
 * like the tabbed vault screen. Only the tab content scrolls; every row is
 * always laid out and clipped by the viewport, so nothing is unreachable on
 * short screens. Labels come from the server ({@code label} fields, gameMode
 * label); the Spielregeln tab follows the border/sidebar settings (280px
 * column, checkbox rows with icons/tooltips, guarded reset);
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
            Map.entry("spawner-blocks-work", "spawner"));
    private static final int RESET_ARM_TICKS = 100;
    // Footer space below the paginated rows: just the guarded reset on both tabs.
    private static final int FOOTER_RULES_H = 30;
    private static final int FOOTER_EFFECTS_H = 30;

    private record IconRow(ItemStack icon, int x, int y) {}
    private record EffectIconRow(Identifier texture, int x, int y) {}

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_GENERAL;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private boolean resetArmed = false;
    private int resetArmTicks = 0;
    private int rulesPage = 0;
    private int effectsPage = 0;
    private int generalPage = 0;
    /** Allgemein section to jump to once new data arrives (set by expanding toggles). */
    private String pendingFocusSection = null;
    private int pendingFocusTicks = 0;
    private int rulesTotalPages = 1;
    private int effectsTotalPages = 1;
    private int generalTotalPages = 1;
    private final List<IconRow> iconRows = new ArrayList<>();
    private final List<EffectIconRow> effectIconRows = new ArrayList<>();

    /** Section filter: every tab asks for its page slice ("general:<page>", "rules:<page>", ...). */
    private String fetchFilter() {
        return switch (tab) {
            case TAB_GAMERULES -> "rules:" + rulesPage;
            case TAB_EFFECTS -> "effects:" + effectsPage;
            default -> "general:" + generalPage;
        };
    }

    private int footerHeight() {
        return tab == TAB_GAMERULES ? FOOTER_RULES_H : tab == TAB_EFFECTS ? FOOTER_EFFECTS_H : 0;
    }

    private int rowsBottom() {
        return this.height - 28 - 6 - footerHeight();
    }

    /**
     * Logical rows fitting this GUI height, reported to the server
     * (gallery-style handshake, capped like theirs). Rules/effects rows are
     * single 24px rows. Allgemein packs locally by cumulative section height
     * (sections vary from 40px to 112px, so a fixed unit wastes space), hence
     * its handshake value is unused by the server and only needs to be sane.
     */
    private int fitRows() {
        if (tab == TAB_GENERAL) return 12;
        int rowsTop = 62 + 16;
        return Math.min(12, Math.max(1, (rowsBottom() - rowsTop + 4) / 24));
    }

    /** Height of one Allgemein section for the given server row set (header 16 + 24px per control row + 16px per note). */
    private static int sectionHeight(String section, java.util.Set<String> rows, JsonObject d) {
        return switch (section) {
            case "gamemode" -> 16 + 48;
            case "pvp" -> 16 + 24 + 16;
            case "time" -> {
                int h = 16 + 24;
                if (rows.contains("timePresets")) h += 72;
                if (rows.contains("timeNote")) h += 16;
                yield h;
            }
            case "weather" -> 16 + 24 + (rows.contains("weatherPresets") ? 24 : 0);
            case "spawn" -> 16 + 16 + 24 + (getBool(d, "hasSpawnPoint", false) ? 24 : 0);
            case "builderMode" -> 16 + 16 + 48;
            case "inventory" -> 16 + 16 + 48;
            default -> 0;
        };
    }

    /** Allgemein pages: greedy packing of whole sections by cumulative height. */
    private List<List<String>> generalPages(java.util.Set<String> rows, JsonObject d, int top) {
        List<String> sections = new ArrayList<>(List.of("gamemode", "pvp", "time", "weather", "spawn", "builderMode", "inventory"));
        sections.removeIf(s -> !rows.contains(s));
        int viewportH = Math.max(20, rowsBottom() - top);
        List<List<String>> pages = new ArrayList<>();
        List<String> current = new ArrayList<>();
        int used = 0;
        for (String section : sections) {
            int h = sectionHeight(section, rows, d);
            if (!current.isEmpty() && used + h > viewportH) {
                pages.add(current);
                current = new ArrayList<>();
                used = 0;
            }
            current.add(section);
            used += h;
        }
        if (!current.isEmpty()) pages.add(current);
        if (pages.isEmpty()) pages.add(new ArrayList<>());
        return pages;
    }

    private int currentPage() {
        return switch (tab) {
            case TAB_GAMERULES -> rulesPage;
            case TAB_EFFECTS -> effectsPage;
            default -> generalPage;
        };
    }

    private int currentTotalPages() {
        return switch (tab) {
            case TAB_GAMERULES -> rulesTotalPages;
            case TAB_EFFECTS -> effectsTotalPages;
            default -> generalTotalPages;
        };
    }

    public MenuEventConfigScreen(Screen parent) { super("Event-Konfiguration", parent); }

    @Override protected void init() {
        this.clearWidgets(); this.clearIcons();
        MenuCache.pageSize(fitRows());
        MenuCache.fetch("event_config", fetchFilter());
        JsonObject d = MenuCache.get("event_config", fetchFilter());
        lastData = d;
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    @Override public void tick() {
        if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("event_config", fetchFilter()); }
        if (resetArmed && --resetArmTicks <= 0) {
            resetArmed = false;
            JsonObject cur = MenuCache.get("event_config", fetchFilter());
            if (cur != null) render(cur);
        }
        if (pendingFocusSection != null && --pendingFocusTicks <= 0) {
            // The expected data never arrived; drop the stale focus instead of jumping later.
            pendingFocusSection = null;
        }
        JsonObject d = MenuCache.get("event_config", fetchFilter());
        if (d == null || (lastData != null && d.toString().equals(lastData.toString()))) return;
        lastData = d;
        String focus = pendingFocusSection;
        pendingFocusSection = null;
        if (focus != null && tab == TAB_GENERAL) {
            navigateToSection(focus, d);
        }
        this.clearWidgets(); this.clearIcons();
        render(d);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject d = MenuCache.get("event_config", fetchFilter());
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
        MenuCache.pageSize(fitRows());
        MenuCache.fetch("event_config", fetchFilter());
        lastData = null;
        JsonObject d = MenuCache.get("event_config", fetchFilter());
        this.clearWidgets(); this.clearIcons();
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    /** Page selector press (vault-selection style): fetch the new slice of the current tab. */
    private void changePage(int delta) {
        if (tab == TAB_GAMERULES) {
            rulesPage = Math.max(0, rulesPage + delta);
        } else if (tab == TAB_EFFECTS) {
            effectsPage = Math.max(0, effectsPage + delta);
        } else {
            generalPage = Math.max(0, generalPage + delta);
        }
        lastData = null;
        MenuCache.fetch("event_config", fetchFilter());
        this.clearWidgets(); this.clearIcons();
        JsonObject d = MenuCache.get("event_config", fetchFilter());
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    private void render(JsonObject d) {
        this.iconRows.clear();
        this.effectIconRows.clear();
        if (d == null) { addBackButton(this.height - 34); return; }
        if (!getBool(d, "available", false)) { addBackButton(this.height - 34); return; }
        // Sync paging state from the server slice for the visible tab.
        if (d.has("page") && d.get("page").isJsonPrimitive()) {
            if (tab == TAB_GAMERULES) {
                rulesPage = getInt(d, "page", rulesPage);
                rulesTotalPages = Math.max(1, getInt(d, "totalPages", 1));
            } else if (tab == TAB_EFFECTS) {
                effectsPage = getInt(d, "page", effectsPage);
                effectsTotalPages = Math.max(1, getInt(d, "totalPages", 1));
            } else {
                // Allgemein pages are computed client-side in renderGeneral.
            }
        }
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
        if (d.has("error") && d.get("error").isJsonPrimitive()) {
            String error = getStr(d, "error", "");
            if (!error.isEmpty()) {
                this.addRenderableWidget(new StringWidget(x, top, w, 10,
                        Component.literal(cut(error, w)).withStyle(ChatFormatting.YELLOW), this.font));
                top += 14;
            }
        }
        if (tab == TAB_GENERAL) {
            maxScroll = 0;
            scrollOffset = 0;
            List<List<String>> pages = generalPages(generalRowsOf(d), d, top);
            generalTotalPages = pages.size();
            generalPage = Math.max(0, Math.min(generalPage, generalTotalPages - 1));
            renderGeneral(d, x, 0, w, top, rowsBottom(), new java.util.LinkedHashSet<>(pages.get(generalPage)));
            addPageSelector();
        } else if (tab == TAB_GAMERULES) {
            maxScroll = 0;
            scrollOffset = 0;
            renderGamerules(d, x, 0, w, top, rowsBottom());
            addPageSelector();
        } else {
            maxScroll = 0;
            scrollOffset = 0;
            renderEffects(d, x, 0, w, top, rowsBottom());
            addPageSelector();
        }
        addBackButton(this.height - 34);
    }

    /** Small &lt; x/y &gt; selector at the bottom center, like the vault selection list. */
    private void addPageSelector() {
        int navY = this.height - 28;
        int navW = 24;
        int navGap = 6;
        int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = Button.builder(Component.literal("<"), p -> changePage(-1))
                .bounds(nx, navY, navW, 20).build();
        prev.active = currentPage() > 0;
        Button next = Button.builder(Component.literal(">"), p -> changePage(1))
                .bounds(nx + navW + navGap + labelW + navGap, navY, navW, 20).build();
        next.active = currentPage() < currentTotalPages() - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);
    }

    private interface ModePress { void run(String mode); }

    /**
     * Direct mode choice instead of a rotating button: a 2-row grid of the
     * four game modes, the current one shown selected (disabled, "• ").
     * Used for the participant entry mode and the builder's personal mode;
     * [editable] false renders the whole grid read-only.
     */
    private int addModePicker(JsonObject d, int x, int cy, int w, int top, int bottom, String currentMode,
                              boolean editable, ModePress press) {
        List<String> modes = new ArrayList<>();
        JsonArray arr = arr(d, "gameModes");
        for (JsonElement el : arr) {
            if (el.isJsonPrimitive()) modes.add(el.getAsString());
        }
        if (modes.isEmpty()) modes.addAll(List.of("SURVIVAL", "CREATIVE", "ADVENTURE", "SPECTATOR"));
        int[] fit = UiFit.fit(new int[]{w / 2, w / 2}, 4, w, 60, 4);
        int gap = fit[fit.length - 1];
        for (int i = 0; i < modes.size(); i += 2) {
            int drawY = top + cy - scrollOffset;
            if (drawY >= top && drawY + 20 <= bottom) {
                for (int col = 0; col < 2 && i + col < modes.size(); col++) {
                    String mode = modes.get(i + col);
                    boolean active = mode.equals(currentMode);
                    String label = (active ? "\u2022 " : "") + gameModeName(mode);
                    Button b = Button.builder(Component.literal(cut(label, Math.max(0, fit[col] - 8))),
                            p -> press.run(mode))
                            .bounds(x + col * (fit[0] + gap), drawY, fit[col], 20).build();
                    b.active = editable && !active;
                    b.setTooltip(Tooltip.create(Component.literal(active
                            ? "Aktuell eingestellt"
                            : editable ? "Auf " + gameModeName(mode) + " setzen" : "Nur der Event-Er\u00f6ffner kann das \u00e4ndern")));
                    this.addRenderableWidget(b);
                }
            }
            cy += 24;
        }
        return cy;
    }

    private record Preset(String key, String label, Runnable press) {}

    private int addPresetGrid(int x, int cy, int w, int top, int bottom, List<Preset> presets, String currentKey, int cols) {
        return addPresetGrid(x, cy, w, top, bottom, presets, currentKey, cols, true);
    }

    /** Direct-choice preset grid (like the gamemode picker); the current value is disabled with a "• ". */
    private int addPresetGrid(int x, int cy, int w, int top, int bottom, List<Preset> presets, String currentKey, int cols,
                              boolean editable) {
        int[] widths = new int[cols];
        java.util.Arrays.fill(widths, w / cols);
        int[] fit = UiFit.fit(widths, 4, w, 60, 2);
        int gap = fit[fit.length - 1];
        for (int i = 0; i < presets.size(); i += cols) {
            int drawY = top + cy - scrollOffset;
            if (drawY >= top && drawY + 20 <= bottom) {
                for (int col = 0; col < cols && i + col < presets.size(); col++) {
                    Preset preset = presets.get(i + col);
                    boolean active = preset.key().equals(currentKey);
                    String label = (active ? "\u2022 " : "") + preset.label();
                    Button b = Button.builder(Component.literal(cut(label, Math.max(0, fit[col] - 8))),
                            p -> preset.press().run())
                            .bounds(x + col * (fit[0] + gap), drawY, fit[col], 20).build();
                    b.active = editable && !active;
                    b.setTooltip(Tooltip.create(Component.literal(active
                            ? "Aktuelle Einstellung"
                            : editable ? "Auf " + preset.label() + " setzen" : "Nur der Event-Er\u00f6ffner kann das \u00e4ndern")));
                    this.addRenderableWidget(b);
                }
            }
            cy += 24;
        }
        return cy;
    }

    /** After an expanding toggle the new controls may re-pack onto another page: follow them there. */
    private void focusSection(String section) {
        this.pendingFocusSection = section;
        this.pendingFocusTicks = 100;
    }

    private void navigateToSection(String section, JsonObject d) {
        int top = 62;
        if (d.has("error") && d.get("error").isJsonPrimitive() && !getStr(d, "error", "").isEmpty()) top += 14;
        List<List<String>> pages = generalPages(generalRowsOf(d), d, top);
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).contains(section)) {
                generalPage = i;
                return;
            }
        }
    }

    private void sendTimeFixed(boolean fixed) {
        if (fixed) focusSection("time");
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "time_fixed_set");
        o.addProperty("fixed", fixed);
        MenuCache.action(o);
    }

    private void sendTimePreset(int ticks) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "time_preset");
        o.addProperty("ticks", ticks);
        MenuCache.action(o);
    }

    private void sendWeatherFixedFocus(boolean fixed) {
        if (fixed) focusSection("weather");
        sendWeatherFixed(fixed);
    }

    private void sendWeatherFixed(boolean fixed) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "weather_fixed_set");
        o.addProperty("fixed", fixed);
        MenuCache.action(o);
    }

    private void sendWeatherPreset(String weather) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "weather_preset");
        o.addProperty("weather", weather);
        MenuCache.action(o);
    }

    private void sendGamemodeSet(String mode) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "gamemode_set");
        o.addProperty("mode", mode);
        MenuCache.action(o);
    }

    private void sendBuilderGamemodeSet(String mode) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "builder_gamemode_set");
        o.addProperty("mode", mode);
        MenuCache.action(o);
    }

    private void sendPvpModeSet(String mode) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "pvp_mode_set");
        o.addProperty("mode", mode);
        MenuCache.action(o);
    }

    /** The Allgemein section rows of the current page (older servers send none -> show everything). */
    private static java.util.Set<String> generalRowsOf(JsonObject d) {
        java.util.Set<String> rows = new java.util.LinkedHashSet<>();
        if (d.has("generalRows") && d.get("generalRows").isJsonArray()) {
            for (JsonElement el : d.getAsJsonArray("generalRows")) {
                if (el.isJsonPrimitive()) rows.add(el.getAsString());
            }
            return rows;
        }
        rows.addAll(List.of("gamemode", "pvp", "time", "weather", "spawn", "builderMode", "inventory"));
        if (!getBool(d, "advanceTime", true)) {
            rows.add("timePresets");
            if (!Set.of(0, 3000, 6000, 12000, 14000, 18000).contains(getInt(d, "fixedTime", 0))) {
                rows.add("timeNote");
            }
        }
        if (!getStr(d, "fixedWeather", "").isEmpty()) rows.add("weatherPresets");
        if (getBool(d, "hasSpawnPoint", false)) rows.add("spawnClear");
        return rows;
    }

    private int renderGeneral(JsonObject d, int x, int cy, int w, int top, int bottom, java.util.Set<String> pageSections) {
        boolean editable = !d.has("editable") || getBool(d, "editable", true);
        // Sections packed onto this page by cumulative height (see generalPages);
        // conditional sub-controls (presets/clear/note) follow the live payload.
        java.util.Set<String> rows = generalRowsOf(d);
        java.util.Set<String> shown = new java.util.LinkedHashSet<>(pageSections);
        shown.addAll(rows.stream()
                .filter(r -> r.equals("timePresets") || r.equals("timeNote") || r.equals("weatherPresets") || r.equals("spawnClear"))
                .toList());

        if (shown.contains("gamemode")) {
            String currentMode = getStr(d, "gameMode", "");
            cy = addHeader(x, cy, w, top, bottom, "Spielmodus (f\u00fcr Beitretende)");
            cy = addModePicker(d, x, cy, w, top, bottom, currentMode, editable, mode -> sendGamemodeSet(mode));
        }

        if (shown.contains("pvp")) {
            String pvpMode = getStr(d, "pvpMode", "DEFAULT");
            cy = addHeader(x, cy, w, top, bottom, "PvP (f\u00fcr alle Teilnehmenden)");
            cy = addPresetGrid(x, cy, w, top, bottom, List.of(
                    new Preset("DEFAULT", "Standard", () -> sendPvpModeSet("DEFAULT")),
                    new Preset("FORCED_ON", "Immer an", () -> sendPvpModeSet("FORCED_ON")),
                    new Preset("FORCED_OFF", "Immer aus", () -> sendPvpModeSet("FORCED_OFF"))),
                    pvpMode, 3, editable);
            cy = addNote(x, cy, w, top, bottom,
                    "Standard: jeder nach eigenem PvP-Status \u2013 hier nicht \u00e4nderbar. "
                            + "Immer an/aus gilt f\u00fcr alle und wird sofort \u00fcbernommen.");
        }

        boolean adv = getBool(d, "advanceTime", true);
        int fixedTime = getInt(d, "fixedTime", 0);
        if (shown.contains("time")) {
            cy = addHeader(x, cy, w, top, bottom, "Tageszeit");
            cy = addCheckboxRow(x, cy, w, top, bottom, "Tageszeit fixieren", "clock",
                    "Fixiert die Tageszeit auf die gew\u00e4hlte Uhrzeit \u2013 sonst l\u00e4uft sie normal weiter.",
                    !adv, editable, (box, selected) -> sendTimeFixed(selected));
            if (!adv) {
                int[] ticks = {0, 3000, 6000, 12000, 14000, 18000};
                String[] names = {"Sonnenaufgang", "Vormittag", "Mittag", "Sonnenuntergang", "Abend", "Mitternacht"};
                List<Preset> presets = new ArrayList<>();
                boolean matchesPreset = false;
                for (int i = 0; i < ticks.length; i++) {
                    int t = ticks[i];
                    if (t == fixedTime) matchesPreset = true;
                    presets.add(new Preset(String.valueOf(t), names[i] + " \u00b7 " + clockOnly(t), () -> sendTimePreset(t)));
                }
                cy = addPresetGrid(x, cy, w, top, bottom, presets, String.valueOf(fixedTime), 2);
                if (!matchesPreset) {
                    cy = addNote(x, cy, w, top, bottom,
                            "Aktuell: " + clockLabel(fixedTime) + " (keine Vorlage) \u2013 eine Vorlage w\u00e4hlen \u00fcberschreibt die Zeit.");
                }
            }
        }

        String fixedWeather = getStr(d, "fixedWeather", "");
        boolean weatherFixed = !fixedWeather.isEmpty();
        if (shown.contains("weather")) {
            cy = addHeader(x, cy, w, top, bottom, "Wetter");
            cy = addCheckboxRow(x, cy, w, top, bottom, "Wetter fixieren", "lightning_rod",
                    "Fixiert das Wetter auf die gew\u00e4hlte Einstellung \u2013 sonst wechselt es normal weiter.",
                    weatherFixed, editable, (box, selected) -> sendWeatherFixedFocus(selected));
            if (weatherFixed) {
                List<Preset> presets = List.of(
                        new Preset("CLEAR", "Klar", () -> sendWeatherPreset("CLEAR")),
                        new Preset("RAIN", "Regen", () -> sendWeatherPreset("RAIN")),
                        new Preset("THUNDER", "Gewitter", () -> sendWeatherPreset("THUNDER")));
                cy = addPresetGrid(x, cy, w, top, bottom, presets, fixedWeather, 3);
            }
        }

        boolean hasSpawn = getBool(d, "hasSpawnPoint", false);
        if (shown.contains("spawn")) {
            cy = addHeader(x, cy, w, top, bottom, "Spawnpunkt");
            if (hasSpawn) {
                int sx = (int) Math.round(getDouble(d, "spawnX", 0));
                int sy = (int) Math.round(getDouble(d, "spawnY", 0));
                int sz = (int) Math.round(getDouble(d, "spawnZ", 0));
                cy = addNote(x, cy, w, top, bottom,
                        "Gesetzt: " + sx + ", " + sy + ", " + sz + " \u2013 neue Beitretende und Respawn landen hier (ein Bett hat Vorrang).");
            } else {
                cy = addNote(x, cy, w, top, bottom, "Nicht gesetzt \u2013 es gilt der Welt-Spawn.");
            }
            cy = addFullButton(x, cy, w, top, bottom, "Aktuelle Position als Spawn setzen", "compass",
                    "Speichert deine aktuelle Position als Spawn f\u00fcr alle Beitretenden", editable,
                    () -> sendAction("spawn_set"));
            if (hasSpawn) {
                cy = addFullButton(x, cy, w, top, bottom, "Spawn zur\u00fccksetzen", "barrier",
                        "Entfernt den gesetzten Spawn \u2013 es gilt wieder der Welt-Spawn", editable,
                        () -> sendAction("spawn_clear"));
            }
        }

        if (shown.contains("builderMode")) {
            cy = addHeader(x, cy, w, top, bottom, "Dein Spielmodus (nur du)");
            cy = addNote(x, cy, w, top, bottom, "Gilt nur f\u00fcr dich, nicht f\u00fcr Beitretende.");
            cy = addModePicker(d, x, cy, w, top, bottom, getStr(d, "builderGameMode", ""),
                    editable, mode -> sendBuilderGamemodeSet(mode));
        }

        if (shown.contains("inventory")) {
            boolean hasCustomInv = getBool(d, "hasCustomInventory", false);
            cy = addHeader(x, cy, w, top, bottom, "Start-Inventar");
            cy = addNote(x, cy, w, top, bottom,
                    hasCustomInv
                            ? "Konfiguriert: Beitretende starten mit deinem gespeicherten Inventar."
                            : "Standard: Beitretende starten mit leerem Inventar.");
            cy = addFullButton(x, cy, w, top, bottom, "Aktuelles Inventar speichern", "chest",
                    "Speichert dein jetziges Inventar als Start-Inventar f\u00fcr Beitretende (gilt f\u00fcr neue Beitretende)",
                    editable, () -> sendAction("inv_save"));
            String eventName = getStr(d, "eventName", "");
            String confirmText = "Start-Inventar" + (eventName.isEmpty() ? "" : " von \u201e" + eventName + "\u201c")
                    + " wirklich leeren?\nBeitretende starten dann wieder mit leerem Inventar.";
            cy = addFullButton(x, cy, w, top, bottom, "Start-Inventar leeren", "barrier",
                    "Setzt das Start-Inventar zur\u00fcck auf leer", editable && hasCustomInv,
                    () -> {
                        JsonObject o = new JsonObject();
                        o.addProperty("menu", "event_config");
                        o.addProperty("action", "inv_clear");
                        openChild(new MenuVaultConfirmScreen(this, "Start-Inventar leeren", confirmText, "Leeren", o));
                    });
        }
        return cy;
    }

    /**
     * Spielregeln like the border/sidebar settings: 280px control column,
     * aqua section header with the enabled count, checkbox rows (icon +
     * label + descriptive tooltip) and a guarded two-click reset.
     */
    private int renderGamerules(JsonObject d, int x, int cy, int w, int top, int bottom) {
        boolean editable = !d.has("editable") || getBool(d, "editable", true);
        int controlW = Math.min(280, w);
        int cx = x + (w - controlW) / 2;
        JsonArray rules = arr(d, "gamerules");
        if (rules.isEmpty()) {
            cy = addHeader(cx, cy, controlW, top, bottom, "Spielregeln");
            cy = addNote(cx, cy, controlW, top, bottom, "Keine Spielregeln verf\u00fcgbar.");
            return cy;
        }

        // Paginated: bottom is the rows area; note/bulk/reset live in the footer below it.
        int footerBottom = bottom + FOOTER_RULES_H;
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
        // Full-set aggregates from the server (the slice alone would mislead count/bulk/reset).
        int totalRules = getInt(d, "total", rules.size());
        int enabledTotal = d.has("enabledCount") ? getInt(d, "enabledCount", enabledCount) : enabledCount;
        if (d.has("isDefault") && d.get("isDefault").isJsonPrimitive()) {
            isDefault = d.get("isDefault").getAsBoolean();
        }
        if (isDefault) resetArmed = false;

        cy = addHeader(cx, cy, controlW, top, bottom,
                "Spielregeln (" + enabledTotal + "/" + totalRules + ")");
        for (JsonElement el : rules) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            String key = getStr(r, "key", "");
            String label = getStr(r, "label", key);
            String description = getStr(r, "description", "");
            boolean en = getBool(r, "enabled", true);
            String icon = GAMERULE_ICONS.getOrDefault(key, "paper");
            cy = addCheckboxRow(cx, cy, controlW, top, bottom, label, icon,
                    description.isBlank() ? key : key + "\n" + description,
                    en, editable, (box, selected) -> sendGamerule(key, selected));
        }
        // Guarded reset (two-click arm like border/sidebar).
        cy += 6;
        int resetY = top + cy - scrollOffset;
        if (resetY >= top && resetY + 20 <= footerBottom) {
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
            reset.active = editable && (resetArmed || !isDefault);
            reset.setTooltip(Tooltip.create(Component.literal("Setzt alle Spielregeln auf den Standard zur\u00fcck")));
            this.addRenderableWidget(reset);
        }
        cy += 24;
        return cy;
    }

    private int addCheckboxRow(int x, int cy, int w, int top, int bottom, String label, String icon,
                               String tooltip, boolean selected, Checkbox.OnValueChange onChange) {
        return addCheckboxRow(x, cy, w, top, bottom, label, icon, tooltip, selected, true, onChange);
    }

    /** Border/sidebar style checkbox row: item icon left, checkbox with label right of it. */
    private int addCheckboxRow(int x, int cy, int w, int top, int bottom, String label, String icon,
                               String tooltip, boolean selected, boolean editable, Checkbox.OnValueChange onChange) {
        int drawY = top + cy - scrollOffset;
        if (drawY >= top && drawY + 20 <= bottom) {
            int boxX = x + 22;
            Checkbox box = Checkbox.builder(Component.literal(cut(label, Math.max(0, w - 26))), this.font)
                    .pos(boxX, drawY)
                    .selected(selected)
                    .maxWidth(Math.max(20, w - 22))
                    .onValueChange(onChange)
                    .build();
            box.active = editable;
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

    private void sendGamerule(String key, boolean enabled) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "event_config");
        o.addProperty("action", "gamerule");
        o.addProperty("key", key);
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
        boolean editable = !d.has("editable") || getBool(d, "editable", true);
        JsonArray effects = arr(d, "effects");
        int pageActiveCount = 0;
        for (JsonElement el : effects) {
            if (el.isJsonObject() && getInt(el.getAsJsonObject(), "level", 0) > 0) pageActiveCount++;
        }
        int totalEffects = getInt(d, "total", effects.size());
        int activeTotal = d.has("enabledCount") ? getInt(d, "enabledCount", pageActiveCount) : pageActiveCount;
        cy = addHeader(x, cy, w, top, bottom, "Effekte (" + activeTotal + "/" + totalEffects + ")");
        boolean anyActive = activeTotal > 0;
        for (JsonElement el : effects) {
            if (!el.isJsonObject()) continue;
            JsonObject ef = el.getAsJsonObject();
            String type = getStr(ef, "type", "");
            String label = getStr(ef, "label", type);
            int level = getInt(ef, "level", 0);
            int maxLevel = Math.max(1, getInt(ef, "maxLevel", 5));
            int filled = Math.max(0, Math.min(maxLevel, level));
            String pips = "\u25cf".repeat(filled) + "\u25cb".repeat(maxLevel - filled);
            String midLabel = label + " \u2013 " + (level == 0 ? "Aus" : "Stufe " + level + " " + pips);
            int stepW = 36;
            int midW = w - stepW * 2 - 8;
            cy = addStepperRow(x, cy, w, top, bottom,
                    new StepperSpec("\u2013", () -> sendEffect(type, true), "Stufe verringern", editable && level > 0),
                    new StepperSpec(midLabel, null, type + ": Stufe " + level + " von " + maxLevel),
                    new StepperSpec("+", () -> sendEffect(type, false), "Stufe erh\u00f6hen (max. " + maxLevel + ")", editable && level < maxLevel),
                    stepW, midW, effectTexture(type));
        }

        // Guarded reset like the Spielregeln tab: clears every configured effect.
        if (!anyActive) resetArmed = false;
        cy += 6;
        int resetY = top + cy - scrollOffset;
        if (resetY >= top && resetY + 20 <= bottom + FOOTER_EFFECTS_H) {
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
            reset.active = editable && (resetArmed || anyActive);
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
        return addStepperRow(x, cy, w, top, bottom, left, mid, right, stepW, midW, (Identifier) null);
    }

    /** The actual vanilla mob-effect sprite texture for a type (18x18 in textures/mob_effect/). */
    private static Identifier effectTexture(String type) {
        return Identifier.fromNamespaceAndPath("minecraft",
                "mob_effect/" + type.toLowerCase(Locale.ROOT));
    }

    private int addStepperRow(int x, int cy, int w, int top, int bottom,
                              StepperSpec left, StepperSpec mid, StepperSpec right,
                              int stepW, int midW, Identifier effectTexture) {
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
            if (effectTexture != null) {
                this.effectIconRows.add(new EffectIconRow(effectTexture, x + stepW + 4 + 4, drawY + 1));
            }
            this.addRenderableWidget(mb);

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

    /** Minecraft ticks -> "HH:mm" clock time (0 ticks = 06:00). */
    private static String clockOnly(int ticks) {
        int t = ((ticks % 24000) + 24000) % 24000;
        int hour = (t / 1000 + 6) % 24;
        int minute = (t % 1000) * 60 / 1000;
        return String.format("%02d:%02d", hour, minute);
    }

    private static String clockLabel(int ticks) {
        int t = ((ticks % 24000) + 24000) % 24000;
        return t + " Ticks \u00b7 " + clockOnly(t);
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
        for (EffectIconRow row : this.effectIconRows) {
            // Mob-effect icons are atlas sprites (Hud.getMobEffectSprite), not standalone
            // textures: a plain blit by path shows the missing-texture placeholder.
            e.blitSprite(RenderPipelines.GUI_TEXTURED, row.texture(), row.x(), row.y(), 18, 18);
        }
        JsonObject d = MenuCache.get("event_config", fetchFilter());
        if (d == null) e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
        else if (!getBool(d, "available", false)) e.centeredText(this.font, Component.literal(getStr(d, "error", "Nicht verf\u00fcgbar")), this.width / 2, this.height / 2, 0xFFFF5555);
        else {
            e.centeredText(this.font, Component.literal((currentPage() + 1) + "/" + currentTotalPages()),
                    this.width / 2, this.height - 28 + 6, 0xFFAAAAAA);
        }
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : dflt; }
    private static int getInt(JsonObject o, String k, int dflt) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : dflt; }
    private static boolean getBool(JsonObject o, String k, boolean dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : dflt; }
    private static double getDouble(JsonObject o, String k, double dflt) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsDouble() : dflt; }
    private String cut(String s, int mw) { if (s == null) return ""; if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("\u2026"))) + "\u2026"; }
}

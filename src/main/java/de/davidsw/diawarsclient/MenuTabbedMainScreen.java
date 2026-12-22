package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Tabbed client-mod main page.
 *
 * <p>Uses existing server-built sections. Main buttons stay menu=main; pulled
 * settings/trigger buttons keep their original menu=settings / menu=toggles.
 * No server changes are required.
 *
 * <p>Aspect-ratio safe: centered rows, UiFit for the tab row, scrolling content,
 * re-created widgets on init()/rebuild, label clipping with plainSubstrByWidth.
 */
public class MenuTabbedMainScreen extends MenuBaseScreen {
    private static final String SECTION = "main";
    private static final String SETTINGS_SECTION = "settings";
    private static final String TOGGLES_SECTION = "toggles";
    private static final int TAB_HEIGHT = 20;
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 4;
    private static final int REFETCH_TICKS = 40;
    /** Client-side button id; opens {@link MenuClientSettingsScreen}. Not provided by the server. */
    private static final String CLIENT_MENU_SETTINGS_ID = "menu_settings";

    enum MainTab {
        UEBERSICHT("Übersicht", Set.of("images", "vault", "events", "leaderboard")),
        TRIGGER_TOGGLES("Trigger/Toggles", Set.of("lobby", "pvp", "selfkill", "nightvision", "inventory")),
        EINSTELLUNGEN("Einstellungen", Set.of("border", "scoreboard")),
        WEITERES("Weiteres", Set.of("report", "bug", "playtime", "mods", "rules"));

        final String label;
        final Set<String> buttonIds;

        MainTab(String label, Set<String> buttonIds) {
            this.label = label;
            this.buttonIds = buttonIds;
        }

        boolean matches(String buttonId) {
            return buttonIds.contains(buttonId);
        }

        static MainTab of(String buttonId) {
            for (MainTab tab : values()) {
                if (tab.matches(buttonId)) return tab;
            }
            return UEBERSICHT;
        }
    }

    /**
     * Last tab selected in any main-menu instance. Fresh instances restore
     * it, so going back from a submenu lands on the tab the player came
     * from — e.g. the dialogs of the fourth tab ("Weiteres": report, bug,
     * playtime, mods) return to "Weiteres" instead of always falling back
     * to "Übersicht" when the way back creates a new main menu (dialog
     * without a reusable parent, server re-opening the main menu, ...).
     * Reused instances keep their own tab as before.
     */
    private static MainTab lastActiveTab = MainTab.UEBERSICHT;

    private MainTab activeTab = lastActiveTab;
    private JsonObject lastData;
    private JsonObject lastSettings;
    private JsonObject lastToggles;
    private final List<Button> actionButtons = new ArrayList<>();
    private final List<JsonObject> visibleButtons = new ArrayList<>();
    private int refetchIn = REFETCH_TICKS;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    // Server-start countdown from the "main" section: target epoch second plus
    // the offset between the server clock and this client's clock, so the
    // header below the tabs can count down smoothly between refetches.
    private boolean countdownActive;
    private long countdownTargetEpochSeconds;
    private long countdownServerOffsetMillis;
    // War mode from the "main" section (same offset scheme as the countdown).
    private boolean warActive;
    private long warTargetEpochSeconds;
    private long warServerOffsetMillis;
    private String warDisplayName = "Kriegszeit";

    public MenuTabbedMainScreen(Screen parent) {
        super("Diawars", parent);
    }

    /**
     * Fresh-open main menu on a fixed tab (the start-mode preference): the
     * chosen tab also becomes the remembered one, so back navigation and
     * placeholder parents created later in this menu visit agree with it.
     */
    public MenuTabbedMainScreen(Screen parent, MainTab initialTab) {
        super("Diawars", parent);
        MainTab tab = initialTab == null ? MainTab.UEBERSICHT : initialTab;
        this.activeTab = tab;
        lastActiveTab = tab;
    }

    /** The main-menu tab a fresh open lands on for the configured start mode. */
    static MainTab startTab() {
        return switch (MenuPreferences.startMode()) {
            case MenuPreferences.StartMode.TRIGGER_TOGGLES -> MainTab.TRIGGER_TOGGLES;
            case MenuPreferences.StartMode.EINSTELLUNGEN -> MainTab.EINSTELLUNGEN;
            case MenuPreferences.StartMode.WEITERES -> MainTab.WEITERES;
            // RESUME without a remembered screen and the Übersicht choice both start here.
            case MenuPreferences.StartMode.RESUME, MenuPreferences.StartMode.UEBERSICHT -> MainTab.UEBERSICHT;
        };
    }

    @Override
    protected void init() {
        // Sync to the last selected tab: covers instances created earlier
        // as placeholder parents (their field was initialised back then).
        this.activeTab = lastActiveTab;
        this.clearWidgets();
        this.clearIcons();
        this.actionButtons.clear();
        this.visibleButtons.clear();
        this.maxScroll = 0;
        this.scrollOffset = Math.max(0, this.scrollOffset);

        fetchAll();
        JsonObject data = MenuCache.get(SECTION, "");
        JsonObject settings = MenuCache.get(SETTINGS_SECTION, "");
        JsonObject toggles = MenuCache.get(TOGGLES_SECTION, "");
        if (data != null) {
            this.lastData = data;
            this.lastSettings = settings;
            this.lastToggles = toggles;
            renderData(data);
        } else {
            this.lastData = null;
            this.lastSettings = settings;
            this.lastToggles = toggles;
            this.maxScroll = 0;
            this.scrollOffset = 0;
            addTabRow();
            addBackButton(this.height - 34);
        }
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = REFETCH_TICKS;
            fetchAll();
        }
        JsonObject data = MenuCache.get(SECTION, "");
        JsonObject settings = MenuCache.get(SETTINGS_SECTION, "");
        JsonObject toggles = MenuCache.get(TOGGLES_SECTION, "");
        if (data != null && (!data.equals(lastData) || !java.util.Objects.equals(settings, lastSettings) || !java.util.Objects.equals(toggles, lastToggles))) {
            lastData = data;
            lastSettings = settings;
            lastToggles = toggles;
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
                JsonObject data = MenuCache.get(SECTION, "");
                if (data != null) rebuild(data);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void fetchAll() {
        MenuCache.fetch(SECTION, "");
        MenuCache.fetch(SETTINGS_SECTION, "");
        MenuCache.fetch(TOGGLES_SECTION, "");
    }

    private void rebuild(JsonObject data) {
        this.clearWidgets();
        this.clearIcons();
        this.actionButtons.clear();
        this.visibleButtons.clear();
        renderData(data);
    }

    private void selectTab(MainTab tab) {
        if (tab == activeTab) return;
        activeTab = tab;
        lastActiveTab = tab;
        scrollOffset = 0;
        maxScroll = 0;

        JsonObject data = MenuCache.get(SECTION, "");
        if (data != null) {
            rebuild(data);
        } else {
            this.clearWidgets();
            this.clearIcons();
            this.actionButtons.clear();
            this.visibleButtons.clear();
            addTabRow();
            addBackButton(this.height - 34);
        }
    }

    protected void renderData(JsonObject data) {
        this.countdownActive = data != null && data.has("countdownActive")
                && data.get("countdownActive").isJsonPrimitive()
                && data.get("countdownActive").getAsBoolean();
        this.countdownTargetEpochSeconds = getLong(data, "countdownTargetEpochSeconds", 0);
        long serverNow = getLong(data, "countdownServerNowEpochSeconds", 0);
        this.countdownServerOffsetMillis = serverNow > 0
                ? serverNow * 1000L - System.currentTimeMillis() : 0L;
        this.warActive = data != null && data.has("warActive")
                && data.get("warActive").isJsonPrimitive()
                && data.get("warActive").getAsBoolean();
        this.warTargetEpochSeconds = getLong(data, "warTargetEpochSeconds", 0);
        long warServerNow = getLong(data, "warServerNowEpochSeconds", 0);
        this.warServerOffsetMillis = warServerNow > 0
                ? warServerNow * 1000L - System.currentTimeMillis() : 0L;
        String warName = getStr(data, "warDisplayName", "");
        if (!warName.isEmpty()) this.warDisplayName = warName;
        addTabRow();

        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            this.maxScroll = 0;
            this.scrollOffset = 0;
            this.visibleButtons.clear();
            this.actionButtons.clear();
            addBackButton(this.height - 34);
            return;
        }

        List<JsonObject> buttons = new ArrayList<>();
        buttons.addAll(readButtons(data, SECTION));
        buttons.addAll(readButtons(MenuCache.get(SETTINGS_SECTION, ""), SETTINGS_SECTION));
        buttons.addAll(readButtons(MenuCache.get(TOGGLES_SECTION, ""), TOGGLES_SECTION));
        buttons.sort(Comparator.comparingInt(b -> getInt(b, "slot", 0)));

        List<JsonObject> visible = filteredButtons(buttons, activeTab);
        if (activeTab == MainTab.EINSTELLUNGEN) {
            // Client-side menu configuration (not a server-provided button).
            visible.add(clientMenuSettingsButton());
        }
        int total = visible.size();

        int buttonWidth = Math.max(1, Math.min(220, this.width - margin * 2));
        int x = (this.width - buttonWidth) / 2;

        int top = this.margin + 24 + TAB_HEIGHT + 4 + ((this.countdownActive || this.warActive) ? 12 : 0);
        int bottom = this.height - 38;
        int viewH = Math.max(20, bottom - top);
        int contentH = total * BUTTON_HEIGHT + Math.max(0, total - 1) * GAP;

        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        int y = top - scrollOffset;
        if (maxScroll == 0 && contentH < viewH) {
            y = top + (viewH - contentH) / 2;
        }

        for (JsonObject b : visible) {
            String id = getStr(b, "id", "");
            String menu = getStr(b, "menu", SECTION);
            String label = labelFor(id, getStr(b, "label", id));
            boolean enabled = !b.has("enabled") || !b.get("enabled").isJsonPrimitive() || b.get("enabled").getAsBoolean();
            boolean glow = b.has("glow") && b.get("glow").isJsonPrimitive() && b.get("glow").getAsBoolean();
            // Bound toggle shortcuts (Trigger/Toggles tab) show their key.
            String text = (glow ? "✦ " : "") + label + ToggleKeyBindings.keyHintFor(id);

            int drawY = y;
            y += BUTTON_HEIGHT + GAP;
            if (drawY + BUTTON_HEIGHT < top || drawY > bottom) continue;

            Button btn = Button.builder(Component.literal(cut(text, Math.max(0, buttonWidth - 10))), press -> onButton(menu, id))
                    .bounds(x, drawY, buttonWidth, BUTTON_HEIGHT)
                    .build();
            btn.active = enabled;
            this.addIconButton(btn, getStr(b, "icon", ""));
            this.actionButtons.add(btn);
            this.visibleButtons.add(b);
        }

        addBackButton(this.height - 34);
    }

    private void addTabRow() {
        MainTab[] tabs = MainTab.values();
        int[] widths = new int[tabs.length];
        Arrays.fill(widths, 96);

        int available = Math.max(1, this.width - margin * 2);
        int[] fit = UiFit.fit(widths, GAP, available, 24, 2);

        int total = 0;
        for (int i = 0; i < tabs.length; i++) total += fit[i];
        int gap = fit[fit.length - 1]; // UiFit returns widths.length + 1 entries
        total += gap * Math.max(0, tabs.length - 1);

        int x = (this.width - total) / 2;
        int y = this.margin + 24;

        for (int i = 0; i < tabs.length; i++) {
            MainTab tab = tabs[i];
            boolean active = tab == activeTab;
            int w = fit[i];
            Button tabButton = Button.builder(Component.literal(cut(tab.label, Math.max(0, w - 8))), press -> selectTab(tab))
                    .bounds(x, y, w, TAB_HEIGHT)
                    .build();
            tabButton.active = !active; // inactive tab is shown selected and cannot be clicked
            this.addRenderableWidget(tabButton);
            x += w + gap;
        }
    }

    /** Synthetic settings-tab button opening the client-side menu configuration. */
    private static JsonObject clientMenuSettingsButton() {
        JsonObject btn = new JsonObject();
        btn.addProperty("id", CLIENT_MENU_SETTINGS_ID);
        btn.addProperty("menu", "client");
        btn.addProperty("label", "Menü-Einstellungen");
        btn.addProperty("icon", "compass");
        return btn;
    }

    protected void onButton(String menu, String id) {
        if (CLIENT_MENU_SETTINGS_ID.equals(id)) {
            this.openChild(new MenuClientSettingsScreen(this));
            return;
        }
        JsonObject action = new JsonObject();
        action.addProperty("menu", menu);
        action.addProperty("action", "click");
        action.addProperty("button", id);
        if ("selfkill".equals(id) && this.minecraft != null) {
            this.minecraft.gui.setScreen(new SelfKillConfirmScreen(this, action));
            return;
        }
        MenuCache.action(action);
        // Navigation is answered with menu_open; state changes are refreshed by the server.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        renderCountdownHeader(extractor);
        renderWarHeader(extractor);
        renderLoadingOrError(extractor);
    }

    /** Permanent server-start countdown line under the tabs while one runs. */
    private void renderCountdownHeader(GuiGraphicsExtractor extractor) {
        if (!this.countdownActive || this.countdownTargetEpochSeconds <= 0) {
            return;
        }
        long remainingMillis = this.countdownTargetEpochSeconds * 1000L
                - (System.currentTimeMillis() + this.countdownServerOffsetMillis);
        long remainingSeconds = Math.max(0, (remainingMillis + 999) / 1000);
        String text = "Serverstart in " + formatRemaining(remainingSeconds);
        extractor.centeredText(this.font, Component.literal(cut(text, this.width - 40)),
                this.width / 2, this.margin + 24 + TAB_HEIGHT + 3, 0xFFFFAA00);
    }

    /** Permanent war line under the tabs while a war runs (the BossBar shows the balances in-world). */
    private void renderWarHeader(GuiGraphicsExtractor extractor) {
        if (!this.warActive || this.warTargetEpochSeconds <= 0) {
            return;
        }
        long remainingMillis = this.warTargetEpochSeconds * 1000L
                - (System.currentTimeMillis() + this.warServerOffsetMillis);
        long remainingSeconds = Math.max(0, (remainingMillis + 999) / 1000);
        String text = this.warDisplayName + " endet in " + formatRemaining(remainingSeconds);
        extractor.centeredText(this.font, Component.literal(cut(text, this.width - 40)),
                this.width / 2, this.margin + 24 + TAB_HEIGHT + 3, 0xFFFF5555);
    }

    /** Same compact format the server uses: {@code 9:41}, {@code 1:05:03}, {@code 2d 3:04:05}. */
    private static String formatRemaining(long totalSeconds) {
        long remaining = Math.max(0, totalSeconds);
        long days = remaining / 86_400;
        long hours = (remaining % 86_400) / 3_600;
        long minutes = (remaining % 3_600) / 60;
        long seconds = remaining % 60;
        if (days > 0) {
            return days + "d " + hours + ":" + pad2(minutes) + ":" + pad2(seconds);
        }
        if (hours > 0) {
            return hours + ":" + pad2(minutes) + ":" + pad2(seconds);
        }
        return minutes + ":" + pad2(seconds);
    }

    private static String pad2(long value) {
        return value < 10 ? "0" + value : String.valueOf(value);
    }

    private void renderHoveredLore(GuiGraphicsExtractor extractor) {
        int idx = 0;
        for (Button btn : this.actionButtons) {
            if (idx >= this.visibleButtons.size()) break;
            if (btn.isHoveredOrFocused()) {
                List<String> lore = readLore(this.visibleButtons.get(idx));
                int loreY = this.height - 78;
                for (String line : lore) {
                    if (loreY > this.height - 40) break;
                    extractor.centeredText(this.font, Component.literal(cut(line, this.width - 40)),
                            this.width / 2, loreY, 0xFFAAAAAA);
                    loreY += 10;
                }
                break;
            }
            idx++;
        }
    }

    private void renderLoadingOrError(GuiGraphicsExtractor extractor) {
        JsonObject data = MenuCache.get(SECTION, "");
        JsonObject settings = MenuCache.get(SETTINGS_SECTION, "");
        JsonObject toggles = MenuCache.get(TOGGLES_SECTION, "");
        if (data == null || settings == null || toggles == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2 - 4, 0xFFAAAAAA);
            return;
        }
        String error = firstError(data, settings, toggles);
        if (error != null) {
            extractor.centeredText(this.font, Component.literal(cut(error, this.width - 40)),
                    this.width / 2, this.height / 2 - 4, 0xFFFF5555);
        }
    }

    private static String firstError(JsonObject... docs) {
        for (JsonObject doc : docs) {
            if (doc != null && doc.has("error") && doc.get("error").isJsonPrimitive()) return doc.get("error").getAsString();
        }
        return null;
    }

    private static List<JsonObject> readButtons(JsonObject data, String menu) {
        List<JsonObject> buttons = new ArrayList<>();
        if (data == null) return buttons;
        JsonArray arr = data.has("buttons") && data.get("buttons").isJsonArray() ? data.getAsJsonArray("buttons") : null;
        if (arr != null) {
            for (JsonElement el : arr) {
                if (el.isJsonObject()) {
                    JsonObject copy = el.getAsJsonObject().deepCopy();
                    copy.addProperty("menu", getStr(copy, "menu", menu));
                    buttons.add(copy);
                }
            }
        }
        buttons.sort(Comparator.comparingInt(b -> getInt(b, "slot", 0)));
        return buttons;
    }

    private static List<JsonObject> filteredButtons(List<JsonObject> buttons, MainTab current) {
        List<JsonObject> visible = new ArrayList<>();
        for (JsonObject b : buttons) {
            String id = getStr(b, "id", "");
            if ("settings".equals(id) || "toggles".equals(id)) continue;
            if (current == MainTab.of(id)) visible.add(b);
        }
        if (current == MainTab.TRIGGER_TOGGLES) {
            visible.sort(Comparator.comparing((JsonObject b) -> !"lobby".equals(getStr(b, "id", ""))));
        }
        return visible;
    }

    private static String labelFor(String id, String label) {
        return "report".equals(id) ? "Spieler Melden" : label;
    }

    private static List<String> readLore(JsonObject b) {
        if (!b.has("lore") || !b.get("lore").isJsonArray()) return List.of();
        List<String> lore = new ArrayList<>();
        for (JsonElement el : b.getAsJsonArray("lore")) {
            if (el.isJsonPrimitive()) lore.add(el.getAsString());
        }
        return lore;
    }

    private static String getStr(JsonObject o, String k, String d) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d;
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d;
    }

    private static long getLong(JsonObject o, String k, long d) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsLong() : d;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (maxWidth <= 0) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }
}

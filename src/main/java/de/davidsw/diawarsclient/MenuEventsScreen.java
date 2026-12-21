package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Player event screen, two modes driven by the server session:
 *
 * <ul>
 *   <li>Not in an event world: just the tabs (Aktiv | Bevorstehend | Meine,
 *       with counts) and the list of events in the same layout as the vault
 *       selection list ({@link MenuVaultSelectScreen}: {@link PlayerRows}
 *       rows — creator head | name | action button). The row button joins /
 *       resumes directly, and on submitted rows withdraws the submission
 *       (Zur\u00fcckziehen); upcoming rows have a Details button that selects
 *       the row and shows its info in the detail block below. The Meine
 *       labels never carry an owner suffix (it is always you).
 *       A {@code +} icon button anchored bottom-right creates a new event.</li>
 *   <li>Inside an event world: no tabs/list, only the four session buttons
 *       Einreichen / L\u00f6schen / Konfigurieren / Verlassen (the first three
 *       only while building).</li>
 * </ul>
 */
public class MenuEventsScreen extends MenuBaseScreen {
    private static final int TAB_ACTIVE = 0;
    private static final int TAB_UPCOMING = 1;
    private static final int TAB_MINE = 2;

    private record DetailLine(String text, int y, int color) {}
    private record RowData(String id, String kind, String label, String creator, String creatorUuid,
                           String buttonLabel, String buttonTooltip) {}

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_ACTIVE;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private String selectedId = "";
    private String selectedKind = "";
    private final List<DetailLine> detailLines = new ArrayList<>();
    private final List<PlayerRows.Row> visibleRows = new ArrayList<>();
    private String selectedRowKind = "";
    private int selectedRowY = -1;
    private String emptyText = "";

    private int listTop = 0;
    private int listBottom = 0;
    private int detailX = 0;

    public MenuEventsScreen(Screen parent) { super("Events", parent); }

    @Override protected void init() {
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        MenuCache.fetch("events", "");
        JsonObject d = MenuCache.get("events", "");
        lastData = d;
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    @Override public void tick() {
        if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("events", ""); }
        JsonObject d = MenuCache.get("events", "");
        if (d == null || (lastData != null && d.equals(lastData))) return;
        lastData = d;
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        render(d);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject d = MenuCache.get("events", "");
                if (d != null) { this.clearWidgets(); this.clearIcons(); this.detailLines.clear(); render(d); }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        this.visibleRows.clear();
        this.detailLines.clear();
        this.selectedRowY = -1;
        this.selectedRowKind = "";
        if (d == null) { addBackButton(this.height - 34); return; }

        String sessionMode = getStr(d, "sessionMode", "");
        boolean inSession = !sessionMode.isEmpty();
        if (inSession) {
            renderInsideSession(d, sessionMode);
        } else {
            renderOutside(d);
        }
        addBackButton(this.height - 34);
    }

    /** Inside an event world: only the four session buttons, no tabs/list. */
    private void renderInsideSession(JsonObject d, String sessionMode) {
        maxScroll = 0;
        scrollOffset = 0;
        boolean inBuild = "BUILD".equals(sessionMode);
        String sessionEventName = getStr(d, "sessionEventName", "");
        String buildOnly = "Nur verf\u00fcgbar, w\u00e4hrend du an einem Event baust";

        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int y = Math.max(54, this.height / 2 - 24);

        addActionPair(x, y, w,
                new ActionSpec("Einreichen", "paper", inBuild,
                        inBuild ? "Reicht dein aktuelles Event zur Pr\u00fcfung ein (mit R\u00fcckfrage)" : buildOnly,
                        () -> confirmSubmit(sessionEventName), false),
                new ActionSpec("L\u00f6schen", "barrier", inBuild,
                        inBuild ? "L\u00f6scht dein aktuelles Event endg\u00fcltig (mit R\u00fcckfrage)" : buildOnly,
                        () -> confirmDelete(sessionEventName), false));
        y += 24;
        boolean canEditConfig = getBool(d, "canEditConfig", false);
        boolean organizer = canEditConfig && !inBuild;
        addActionPair(x, y, w,
                new ActionSpec("Konfigurieren", "comparator", canEditConfig,
                        organizer
                                ? "Live-Einstellungen f\u00fcr alle Teilnehmenden (PvP, Spielregeln, Effekte, Spawn)"
                                : inBuild ? "Spielmodus, PvP, Spawn, Tageszeit, Spielregeln, Effekte und Start-Inventar"
                                : "Nur der Event-Er\u00f6ffner kann die Konfiguration \u00e4ndern",
                        () -> sendAction("config", null), false),
                new ActionSpec("Verlassen", "oak_door", true,
                        "Verl\u00e4sst die aktuelle Event-Welt",
                        () -> sendAction("leave", null), false));
    }

    /** Confirmation before submitting (the submission can be withdrawn later). */
    private void confirmSubmit(String sessionEventName) {
        String namePart = sessionEventName.isEmpty() ? "Dein Event" : "\u201e" + sessionEventName + "\u201c";
        openChild(new MenuVaultConfirmScreen(this, "Event einreichen",
                namePart + " wirklich zur Pr\u00fcfung einreichen?\n"
                        + "Ein Admin pr\u00fcft es und nimmt es dann an oder lehnt es mit Begr\u00fcndung ab.\n"
                        + "Bis zur Pr\u00fcfung kannst du es \u00fcber \u201eZur\u00fcckziehen\u201c wieder in Bearbeitung nehmen.",
                "Einreichen", eventsAction("submit")));
    }

    /** Confirmation before deleting; the server deletes at once for confirmed=true. */
    private void confirmDelete(String sessionEventName) {
        String namePart = sessionEventName.isEmpty() ? "Dein Event" : "\u201e" + sessionEventName + "\u201c";
        JsonObject action = eventsAction("cancel");
        action.addProperty("confirmed", true);
        openChild(new MenuVaultConfirmScreen(this, "Event l\u00f6schen",
                namePart + " wirklich l\u00f6schen?\n"
                        + "Die Event-Welt wird endg\u00fcltig entfernt \u2013 das l\u00e4sst sich nicht r\u00fcckg\u00e4ngig machen!",
                "L\u00f6schen", action));
    }

    private static JsonObject eventsAction(String action) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "events");
        o.addProperty("action", action);
        return o;
    }

    /** Outside an event world: tabs + vault-selection style rows + create (+) button. */
    private void renderOutside(JsonObject d) {
        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;
        JsonArray building = arr(d, "building");
        JsonArray submitted = arr(d, "submitted");
        JsonArray active = arr(d, "active");
        JsonArray upcoming = arr(d, "upcoming");
        resolveSelection(d);
        boolean countdownBlocked = getBool(d, "countdownBlocked", false);
        String countdownRemaining = getStr(d, "countdownRemaining", "");
        String countdownTip = "W\u00e4hrend des Serverstart-Countdowns (noch "
                + (countdownRemaining.isEmpty() ? "\u2026" : countdownRemaining)
                + ") kannst du keine Event-Welt betreten oder erstellen";
        boolean warBlocked = getBool(d, "warBlocked", false);
        String warRemaining = getStr(d, "warRemaining", "");
        String warTip = "W\u00e4hrend der Kriegszeit (noch "
                + (warRemaining.isEmpty() ? "\u2026" : warRemaining)
                + ") kannst du keine Event-Welt betreten oder erstellen \u2013 nur Hauptwelt und Lobby";
        String blockedTip = warBlocked ? warTip : countdownTip;

        // ---- Tabs (only element at the top when not in a session) ----
        JsonObject counts = d.has("counts") && d.get("counts").isJsonObject() ? d.getAsJsonObject("counts") : null;
        int mineCount = building.size() + submitted.size();
        String[] tabLabels = {
                "Aktiv (" + countOf(counts, "active", active.size()) + ")",
                "Bevorstehend (" + countOf(counts, "upcoming", upcoming.size()) + ")",
                "Meine (" + mineCount + ")",
        };
        int[] fit = UiFit.fit(new int[]{100, 140, 100}, 8, w, 60, 4);
        int gap = fit[fit.length - 1];
        int totalW = fit[0] + fit[1] + fit[2] + gap * 2;
        int tx = x + (w - totalW) / 2;
        int y = margin + 12;
        for (int i = 0; i < tabLabels.length; i++) {
            final int target = i;
            Button tabButton = Button.builder(Component.literal(cut(tabLabels[i], fit[i] - 8)),
                    b -> selectTab(target)).bounds(tx, y, fit[i], 20).build();
            tabButton.active = tab != i;
            tabButton.setTooltip(Tooltip.create(Component.literal(switch (i) {
                case TAB_UPCOMING -> "Angenommene Events, die noch starten";
                case TAB_MINE -> "Deine Events in Bearbeitung und zur Pr\u00fcfung eingereicht";
                default -> "Gerade laufende Events \u2013 Zeile anklicken zum Beitreten";
            })));
            this.addRenderableWidget(tabButton);
            tx += fit[i] + gap;
        }

        // ---- Rows in the vault-selection layout: creator head | name | button ----
        this.listTop = y + 32;
        int bottomLimit = this.height - 48; // keep clear of the bottom-right + button
        boolean hasSelection = findSelected(d) != null;
        int detailReserve = hasSelection ? 56 : 0;
        this.listBottom = bottomLimit - detailReserve;
        int viewportH = Math.max(PlayerRows.HEIGHT, this.listBottom - this.listTop);

        List<RowData> rows = new ArrayList<>();
        if (tab == TAB_ACTIVE) {
            this.emptyText = "Keine aktiven Events verf\u00fcgbar";
            for (JsonElement el : active) {
                if (!el.isJsonObject()) continue;
                rows.add(rowData(el.getAsJsonObject(), "active", "Beitreten", "Tritt dem Event bei"));
            }
        } else if (tab == TAB_UPCOMING) {
            this.emptyText = "Keine bevorstehenden Events verf\u00fcgbar";
            for (JsonElement el : upcoming) {
                if (!el.isJsonObject()) continue;
                rows.add(rowData(el.getAsJsonObject(), "upcoming", "Details", "Zeigt Start, Ende und Ersteller"));
            }
        } else {
            this.emptyText = "Keine eigenen Events in Bearbeitung oder eingereicht";
            for (JsonElement el : building) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                RowData base = rowData(ev, "building", "Bauen", "Weiterbauen: " + getStr(ev, "name", "?"));
                // Meine list: the owner is always you, so never show "(von dir)".
                rows.add(new RowData(base.id(), base.kind(), getStr(ev, "name", "?"),
                        base.creator(), base.creatorUuid(), base.buttonLabel(), base.buttonTooltip()));
            }
            for (JsonElement el : submitted) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                RowData base = rowData(ev, "submitted", "Zur\u00fcckziehen",
                        "Zieht die Einreichung zur\u00fcck \u2013 das Event geht wieder in Bearbeitung");
                rows.add(new RowData(base.id(), base.kind(), getStr(ev, "name", "?") + " (eingereicht)",
                        base.creator(), base.creatorUuid(), base.buttonLabel(), base.buttonTooltip()));
            }
        }

        int btnW = PlayerRows.buttonWidth(w);
        int cy = 0;
        for (RowData row : rows) {
            int drawY = this.listTop + cy - scrollOffset;
            // Only fully visible rows: PlayerRows has no partial-row clipping.
            if (drawY >= this.listTop && drawY + PlayerRows.HEIGHT <= this.listBottom) {
                // "Zur\u00fcckziehen" needs a wider button than the vault rows' "Öffnen".
                int rowBtnW = "submitted".equals(row.kind())
                        ? Math.min(110, Math.max(btnW, this.font.width(row.buttonLabel()) + 16))
                        : btnW;
                int buttonX = x + w - rowBtnW - 4;
                this.visibleRows.add(PlayerRows.create(row.label(),
                        PlayerHeadCache.lookup(row.creatorUuid(), row.creator()), x, drawY, w, buttonX));
                if (row.id().equals(this.selectedId) && row.kind().equals(this.selectedKind)) {
                    this.selectedRowKind = row.kind();
                    this.selectedRowY = drawY;
                }
                Button b = Button.builder(Component.literal(cut(row.buttonLabel(), Math.max(10, rowBtnW - 8))),
                        p -> pressRow(row)).bounds(buttonX, PlayerRows.buttonY(drawY), rowBtnW, 20).build();
                if (row.buttonTooltip() != null && !row.buttonTooltip().isBlank()) {
                    b.setTooltip(Tooltip.create(Component.literal(row.buttonTooltip())));
                }
                // Entering an existing world (join/resume) is countdown-blocked like
                // creating a new one; Details (pure info) stays available.
                if ((countdownBlocked || warBlocked) && ("active".equals(row.kind()) || "building".equals(row.kind()))) {
                    b.active = false;
                    b.setTooltip(Tooltip.create(Component.literal(blockedTip)));
                }
                this.addRenderableWidget(b);
            }
            cy += PlayerRows.STRIDE;
        }
        maxScroll = Math.max(0, cy - viewportH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        if (hasSelection) renderDetail(x, w, bottomLimit, d);

        // Create button: + icon anchored bottom-right, like the vault screens' icon row.
        // Disabled (with reason) while a server-start countdown runs for this player.
        int icon = CloseButton.SIZE;
        IconButton createButton = VaultIcons.create(this.width - margin - icon, this.height - icon - margin,
                VaultIcons.ADD, "Neues Event erstellen", p -> sendAction("create", null));
        if (countdownBlocked || warBlocked) {
            createButton.active = false;
            createButton.setTooltip(Tooltip.create(Component.literal(blockedTip)));
        }
        this.addRenderableWidget(createButton);
    }

    /** Label like the vault selection: own events plain, foreign ones with "(von Ersteller)". */
    private RowData rowData(JsonObject ev, String kind, String buttonLabel, String buttonTooltip) {
        String name = getStr(ev, "name", "?");
        String creator = getStr(ev, "creator", "?");
        boolean own = getBool(ev, "own", false);
        String label = own || creator.isEmpty() ? name : name + " (von " + creator + ")";
        return new RowData(getStr(ev, "id", ""), kind, label, creator, getStr(ev, "creatorUuid", ""),
                buttonLabel, buttonTooltip);
    }

    private void pressRow(RowData row) {
        switch (row.kind()) {
            case "active" -> sendAction("join", row.id());
            case "building" -> sendAction("resume", row.id());
            case "submitted" -> sendAction("withdraw", row.id());
            default -> {
                // Upcoming/submitted: select the row and show its info below the list.
                this.selectedId = row.id();
                this.selectedKind = row.kind();
                JsonObject data = MenuCache.get("events", "");
                if (data != null) {
                    this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
                    render(data);
                }
            }
        }
    }

    private void renderDetail(int x, int w, int bottomLimit, JsonObject d) {
        JsonObject ev = findSelected(d);
        if (ev == null) return;
        this.detailX = x;
        int detailTop = bottomLimit - 48;
        String name = getStr(ev, "name", "?");
        String creator = getStr(ev, "creator", "");
        List<String> lines = new ArrayList<>();
        lines.add(name);
        switch (this.selectedKind) {
            case "submitted" -> lines.add("Zur Pr\u00fcfung eingereicht");
            case "upcoming" -> {
                lines.add("Bevorstehend" + (creator.isEmpty() ? "" : " \u00b7 von " + creator));
                lines.add(orUnknown(getStr(ev, "start", "")) + " \u2013 " + orUnknown(getStr(ev, "end", "")));
                lines.add("Noch nicht beitretbar");
            }
            default -> {}
        }
        int ly = detailTop;
        for (String line : lines) {
            this.detailLines.add(new DetailLine(cut(line, w), ly, 0xFFFFFFFF));
            ly += 12;
        }
    }

    private JsonObject findSelected(JsonObject d) {
        JsonArray arr = switch (this.selectedKind) {
            case "submitted" -> arr(d, "submitted");
            case "upcoming" -> arr(d, "upcoming");
            default -> null;
        };
        if (arr == null) return null;
        for (JsonElement el : arr) {
            if (el.isJsonObject() && getStr(el.getAsJsonObject(), "id", "").equals(this.selectedId)) {
                return el.getAsJsonObject();
            }
        }
        return null;
    }

    private void resolveSelection(JsonObject d) {
        if (this.selectedId.isEmpty() || findSelected(d) == null) {
            this.selectedId = "";
            this.selectedKind = "";
        }
    }

    private void selectTab(int target) {
        if (tab == target) return;
        tab = target;
        scrollOffset = 0;
        maxScroll = 0;
        this.selectedId = "";
        this.selectedKind = "";
        JsonObject d = MenuCache.get("events", "");
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    private void sendAction(String action, String id) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "events");
        o.addProperty("action", action);
        if (id != null) o.addProperty("id", id);
        MenuCache.action(o);
    }

    private record ActionSpec(String label, String icon, boolean enabled, String tooltip, Runnable press, boolean danger) {}

    private void addActionPair(int x, int y, int w, ActionSpec left, ActionSpec right) {
        int[] fit = UiFit.fit(new int[]{w / 2, w / 2}, 4, w, 60, 4);
        int gap = fit[fit.length - 1];
        addActionButton(x, y, fit[0], left);
        addActionButton(x + fit[0] + gap, y, fit[1], right);
    }

    private void addActionButton(int x, int y, int w, ActionSpec spec) {
        MutableComponent label = Component.literal(cut(spec.label(), Math.max(0, w - 26)));
        if (spec.danger()) label.withStyle(ChatFormatting.RED);
        Button b = Button.builder(label, p -> spec.press().run()).bounds(x, y, w, 20).build();
        b.active = spec.enabled();
        if (spec.tooltip() != null && !spec.tooltip().isBlank()) {
            b.setTooltip(Tooltip.create(Component.literal(spec.tooltip())));
        }
        if (spec.icon() != null && !spec.icon().isEmpty()) {
            this.addIconButton(b, spec.icon());
        } else {
            this.addRenderableWidget(b);
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        JsonObject d = MenuCache.get("events", "");
        String mode = d == null ? "" : getStr(d, "sessionMode", "");
        if (!mode.isEmpty()) {
            super.extractRenderState(e, mx, my, pt);
            String label = getStr(d, "sessionLabel", "");
            String name = getStr(d, "sessionEventName", "");
            String text = !name.isEmpty() ? label + ": " + name : label;
            int color = switch (mode) {
                case "BUILD" -> 0xFFFFAA55;
                case "PLAY" -> 0xFF55FF55;
                default -> 0xFFAAAAAA;
            };
            e.centeredText(this.font, Component.literal(cut(text, this.width - 40)), this.width / 2, 26, color);
            return;
        }
        // Vault-selection draw order: row backgrounds behind the widgets, heads/names on top.
        PlayerRows.drawBackgrounds(e, this.visibleRows, this.listTop, this.listBottom);
        if (this.selectedRowY >= 0) {
            int rowW = Math.min(360, this.width - margin * 2);
            int rowX = (this.width - rowW) / 2;
            e.fill(rowX, this.selectedRowY, rowX + rowW, this.selectedRowY + PlayerRows.HEIGHT, 0x33FFFFFF);
        }
        super.extractRenderState(e, mx, my, pt);
        PlayerRows.drawContents(e, this.font, this.visibleRows, this.listTop, this.listBottom);
        if (d == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        if (this.visibleRows.isEmpty() && maxScroll == 0 && this.emptyText != null && !this.emptyText.isEmpty()) {
            // Only when the current tab really has no rows (a scrolled-away page also has none visible).
            JsonArray current = switch (tab) {
                case TAB_UPCOMING -> arr(d, "upcoming");
                case TAB_MINE -> null;
                default -> arr(d, "active");
            };
            boolean tabEmpty = tab == TAB_MINE
                    ? arr(d, "building").isEmpty() && arr(d, "submitted").isEmpty()
                    : current != null && current.isEmpty();
            if (tabEmpty) {
                e.centeredText(this.font, Component.literal(cut(this.emptyText, this.width - 40)),
                        this.width / 2, this.listTop + 8, 0xFF888888);
            }
        }
        for (DetailLine line : this.detailLines) {
            e.text(this.font, Component.literal(line.text()), this.detailX, line.y(), line.color());
        }
        if (maxScroll > 0) {
            int viewportH = Math.max(PlayerRows.HEIGHT, this.listBottom - this.listTop);
            int trackX = (this.width - Math.min(360, this.width - margin * 2)) / 2 + Math.min(360, this.width - margin * 2) + 3;
            int thumbH = Math.max(12, viewportH * viewportH / Math.max(1, viewportH + maxScroll));
            int thumbY = this.listTop + scrollOffset * (viewportH - thumbH) / Math.max(1, maxScroll);
            e.fill(trackX, this.listTop, trackX + 3, this.listBottom, 0x66000000);
            e.fill(trackX, thumbY, trackX + 3, Math.min(this.listBottom, thumbY + thumbH), 0xFFAAAAAA);
        }
    }

    private static String orUnknown(String s) { return s == null || s.isBlank() ? "Unbekannt" : s; }
    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : dflt; }
    private static boolean getBool(JsonObject o, String k, boolean dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : dflt; }
    private static int countOf(JsonObject counts, String k, int fallback) {
        return counts != null && counts.has(k) && counts.get(k).isJsonPrimitive() ? counts.get(k).getAsInt() : fallback;
    }
    private String cut(String s, int mw) { if (s == null) return ""; if (mw <= 0) return ""; if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("\u2026"))) + "\u2026"; }
}

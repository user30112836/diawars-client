package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Player event screen, two modes driven by the server session:
 *
 * <ul>
 *   <li>Not in an event world: just the tabs (Aktiv | Bevorstehend | Meine,
 *       with counts) and a vault-list style table (gold header, aligned
 *       columns, compact 12px rows; see MenuVaultListScreen). Clicking a row
 *       selects it and shows the detail block with Beitreten/Weiterbauen.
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

    private static final int HEADER_COLOR = 0xFFFFAA00;
    private static final int ROW_COLOR = 0xFFDDDDDD;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int ROW_H = 12;

    private record DetailLine(String text, int y, int color) {}
    private record Row(String id, String kind, String c1, String c2, String c3) {}
    private record Cell(int x1, int y1, int x2, int y2, String id, String kind) {}

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_ACTIVE;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private String selectedId = "";
    private String selectedKind = "";
    private final List<DetailLine> detailLines = new ArrayList<>();
    private final List<Row> tableRows = new ArrayList<>();
    private final List<Cell> rowCells = new ArrayList<>();

    // Table layout remembered for extractRenderState (like MenuVaultListScreen).
    private int tableX, tableW, col2X, col3X, tableRight, tableY;
    private String header1 = "", header2 = "", header3 = "", emptyText = "";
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
        if (d == null || (lastData != null && d.toString().equals(lastData.toString()))) return;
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

    /** Vault-list style row click: selects the row (detail block below the list). */
    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0) {
            double mx = event.x(), my = event.y();
            for (Cell c : this.rowCells) {
                if (mx >= c.x1() && mx < c.x2() && my >= c.y1() && my < c.y2()) {
                    this.selectedId = c.id();
                    this.selectedKind = c.kind();
                    JsonObject data = MenuCache.get("events", "");
                    if (data != null) {
                        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
                        render(data);
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void render(JsonObject d) {
        this.tableRows.clear();
        this.rowCells.clear();
        this.detailLines.clear();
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
        boolean cancelArmed = getBool(d, "cancelArmed", false);
        String sessionEventName = getStr(d, "sessionEventName", "");
        String buildOnly = "Nur verf\u00fcgbar, w\u00e4hrend du an einem Event baust";

        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int y = Math.max(54, this.height / 2 - 24);

        addActionPair(x, y, w,
                new ActionSpec("Einreichen", "paper", inBuild,
                        inBuild ? "Reicht dein aktuelles Event zur Pr\u00fcfung ein" : buildOnly,
                        () -> sendAction("submit", null), false),
                new ActionSpec(cancelArmed ? "Wirklich l\u00f6schen?" : "L\u00f6schen", "barrier", inBuild,
                        cancelArmed
                                ? "L\u00f6scht \u201e" + (sessionEventName.isEmpty() ? "dein Event" : sessionEventName)
                                  + "\u201c endg\u00fcltig! Erneut klicken zum Best\u00e4tigen (15 s)"
                                : "L\u00f6scht dein aktuelles Event endg\u00fcltig",
                        () -> sendAction("cancel", null), cancelArmed));
        y += 24;
        addActionPair(x, y, w,
                new ActionSpec("Konfigurieren", "comparator", inBuild,
                        inBuild ? "Spielmodus, Tageszeit, Spielregeln, Effekte und Start-Inventar" : buildOnly,
                        () -> sendAction("config", null), false),
                new ActionSpec("Verlassen", "oak_door", true,
                        "Verl\u00e4sst die aktuelle Event-Welt",
                        () -> sendAction("leave", null), false));
    }

    /** Outside an event world: tabs + vault-list style table + create (+) button. */
    private void renderOutside(JsonObject d) {
        int w = Math.min(380, this.width - margin * 2);
        int x = (this.width - w) / 2;
        JsonArray building = arr(d, "building");
        JsonArray submitted = arr(d, "submitted");
        JsonArray active = arr(d, "active");
        JsonArray upcoming = arr(d, "upcoming");
        resolveSelection(d);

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
        y += 26;

        // ---- Vault-list style table (gold header drawn in extractRenderState) ----
        this.tableX = x;
        this.tableW = w;
        this.tableRight = x + w;
        this.tableY = y;
        this.listTop = y + 14;
        int bottomLimit = this.height - 48; // keep clear of the bottom-right + button
        boolean hasSelection = findSelected(d) != null;
        int detailReserve = hasSelection ? 68 : 0;
        this.listBottom = bottomLimit - detailReserve;
        int viewportH = Math.max(20, this.listBottom - this.listTop);

        if (tab == TAB_ACTIVE) {
            this.header1 = "Name";
            this.header2 = "Ersteller";
            this.header3 = "Ende";
            this.emptyText = "Keine aktiven Events.";
            this.col2X = x + (int) (w * 0.36);
            this.col3X = x + (int) (w * 0.60);
            for (JsonElement el : active) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                this.tableRows.add(new Row(getStr(ev, "id", ""), "active",
                        getStr(ev, "name", "?"), getStr(ev, "creator", "?"), orDash(getStr(ev, "end", ""))));
            }
        } else if (tab == TAB_UPCOMING) {
            this.header1 = "Name";
            this.header2 = "Ersteller";
            this.header3 = "Start";
            this.emptyText = "Keine bevorstehenden Events.";
            this.col2X = x + (int) (w * 0.36);
            this.col3X = x + (int) (w * 0.60);
            for (JsonElement el : upcoming) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                this.tableRows.add(new Row(getStr(ev, "id", ""), "upcoming",
                        getStr(ev, "name", "?"), getStr(ev, "creator", "?"), orDash(getStr(ev, "start", ""))));
            }
        } else {
            this.header1 = "Name";
            this.header2 = "Status";
            this.header3 = "ID";
            this.emptyText = "Keine eigenen Events in Bearbeitung oder eingereicht.";
            this.col2X = x + (int) (w * 0.44);
            this.col3X = x + (int) (w * 0.78);
            for (JsonElement el : building) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                this.tableRows.add(new Row(getStr(ev, "id", ""), "building",
                        getStr(ev, "name", "?"), "In Bearbeitung", getStr(ev, "id", "")));
            }
            for (JsonElement el : submitted) {
                if (!el.isJsonObject()) continue;
                JsonObject ev = el.getAsJsonObject();
                this.tableRows.add(new Row(getStr(ev, "id", ""), "submitted",
                        getStr(ev, "name", "?"), "Eingereicht", getStr(ev, "id", "")));
            }
        }

        int cy = 0;
        for (Row row : this.tableRows) {
            int drawY = this.listTop + cy - scrollOffset;
            if (drawY >= this.listTop && drawY + ROW_H <= this.listBottom) {
                this.rowCells.add(new Cell(x, drawY - 1, x + w, drawY - 1 + ROW_H, row.id(), row.kind()));
            }
            cy += ROW_H;
        }
        maxScroll = Math.max(0, cy - viewportH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        if (hasSelection) renderDetail(x, w, bottomLimit, d);

        // Create button: + icon anchored bottom-right, like the vault screens' icon row.
        int icon = CloseButton.SIZE;
        this.addRenderableWidget(VaultIcons.create(this.width - margin - icon, this.height - icon - margin,
                VaultIcons.ADD, "Neues Event erstellen", p -> sendAction("create", null)));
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

    private void renderDetail(int x, int w, int bottomLimit, JsonObject d) {
        JsonObject ev = findSelected(d);
        if (ev == null) return;
        this.detailX = x;
        int detailTop = bottomLimit - 64;
        String name = getStr(ev, "name", "?");
        String creator = getStr(ev, "creator", "");
        List<String> lines = new ArrayList<>();
        lines.add(name);
        switch (this.selectedKind) {
            case "active" -> lines.add("Aktiv" + (creator.isEmpty() ? "" : " \u00b7 von " + creator));
            case "building" -> lines.add("In Bearbeitung");
            case "submitted" -> lines.add("Zur Pr\u00fcfung eingereicht");
            case "upcoming" -> {
                lines.add("Bevorstehend" + (creator.isEmpty() ? "" : " \u00b7 von " + creator));
                lines.add(orUnknown(getStr(ev, "start", "")) + " \u2013 " + orUnknown(getStr(ev, "end", "")));
            }
            default -> {}
        }
        int ly = detailTop;
        for (String line : lines) {
            this.detailLines.add(new DetailLine(cut(line, w), ly, 0xFFFFFFFF));
            ly += 12;
        }
        String id = getStr(ev, "id", "");
        if ("active".equals(this.selectedKind)) {
            Button join = Button.builder(Component.literal(cut("Beitreten: " + name, w - 12)),
                    p -> sendAction("join", id)).bounds(x, detailTop + 38, w, 20).build();
            join.setTooltip(Tooltip.create(Component.literal("Tritt dem Event bei")));
            this.addRenderableWidget(join);
        } else if ("building".equals(this.selectedKind)) {
            Button resume = Button.builder(Component.literal(cut("Weiterbauen: " + name, w - 12)),
                    p -> sendAction("resume", id)).bounds(x, detailTop + 38, w, 20).build();
            resume.setTooltip(Tooltip.create(Component.literal("Baut an diesem Event weiter")));
            this.addRenderableWidget(resume);
        }
    }

    private JsonObject findSelected(JsonObject d) {
        JsonArray arr = switch (this.selectedKind) {
            case "building" -> arr(d, "building");
            case "submitted" -> arr(d, "submitted");
            case "upcoming" -> arr(d, "upcoming");
            case "active" -> arr(d, "active");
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

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("events", "");
        if (d == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        String mode = getStr(d, "sessionMode", "");
        if (!mode.isEmpty()) {
            // Inside a session the status line names the event; outside there is none.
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
        renderTable(e);
        for (DetailLine line : this.detailLines) {
            e.text(this.font, Component.literal(line.text()), this.detailX, line.y(), line.color());
        }
        if (maxScroll > 0) {
            int viewportH = Math.max(20, this.listBottom - this.listTop);
            int trackX = this.tableX + this.tableW + 3;
            int thumbH = Math.max(12, viewportH * viewportH / Math.max(1, viewportH + maxScroll));
            int thumbY = this.listTop + (maxScroll == 0 ? 0 : scrollOffset * (viewportH - thumbH) / maxScroll);
            e.fill(trackX, this.listTop, trackX + 3, this.listBottom, 0x66000000);
            e.fill(trackX, thumbY, trackX + 3, Math.min(this.listBottom, thumbY + thumbH), 0xFFAAAAAA);
        }
    }

    /** Vault-list style table: gold header, aligned columns, compact rows. */
    private void renderTable(GuiGraphicsExtractor extractor) {
        int col1W = this.col2X - this.tableX - 4;
        int col2W = this.col3X - this.col2X - 4;
        int col3W = this.tableRight - this.col3X;

        extractor.text(this.font, Component.literal(cut(this.header1, col1W)), this.tableX, this.tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal(cut(this.header2, col2W)), this.col2X, this.tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal(cut(this.header3, col3W)), this.col3X, this.tableY, HEADER_COLOR);

        int y = this.tableY + 14;
        if (this.tableRows.isEmpty()) {
            extractor.text(this.font, Component.literal(cut(this.emptyText, this.tableW)), this.tableX, y, ROW_COLOR);
            return;
        }
        int cy = 0;
        for (Row row : this.tableRows) {
            int drawY = y + cy - scrollOffset;
            if (drawY >= this.listTop && drawY + ROW_H <= this.listBottom) {
                if (row.id().equals(this.selectedId) && row.kind().equals(this.selectedKind)) {
                    extractor.fill(this.tableX, drawY - 1, this.tableRight, drawY + ROW_H - 1, 0x33FFFFFF);
                }
                extractor.text(this.font, Component.literal(cut(row.c1(), col1W)), this.tableX, drawY, TEXT_COLOR);
                extractor.text(this.font, Component.literal(cut(row.c2(), col2W)), this.col2X, drawY, ROW_COLOR);
                extractor.text(this.font, Component.literal(cut(row.c3(), col3W)), this.col3X, drawY, ROW_COLOR);
            }
            cy += ROW_H;
        }
    }

    private static String orDash(String s) { return s == null || s.isBlank() ? "-" : s; }
    private static String orUnknown(String s) { return s == null || s.isBlank() ? "Unbekannt" : s; }
    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : dflt; }
    private static boolean getBool(JsonObject o, String k, boolean dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : dflt; }
    private static int countOf(JsonObject counts, String k, int fallback) {
        return counts != null && counts.has(k) && counts.get(k).isJsonPrimitive() ? counts.get(k).getAsInt() : fallback;
    }
    private String cut(String s, int mw) { if (s == null) return ""; if (mw <= 0) return ""; if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("\u2026"))) + "\u2026"; }
}

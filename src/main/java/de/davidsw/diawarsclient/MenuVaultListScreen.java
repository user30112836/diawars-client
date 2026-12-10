package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Vault list rendered as a stats-screen style table (gold header, aligned
 * columns, compact rows). Two filter groups (team + usage) sit on the left,
 * the sorting dropdown on the right. Filter string {@code page|team|usage|sort}.
 */
public class MenuVaultListScreen extends MenuBaseScreen {
    private static final String SECTION = "vault_list";
    private static final String[] TEAMS = { "all", "own", "enemy" };
    private static final String[] TEAM_LABELS = { "Alle", "Eigenes Team", "Gegner Team" };
    private static final String[] USAGES = { "all", "free", "used" };
    private static final String[] USAGE_LABELS = { "Alle", "Frei", "Genutzt" };
    private static final String[] SORTS = { "name", "team", "status", "diamonds", "distance" };
    private static final String[] SORT_LABELS = { "Name", "Team", "Status", "Diamanten", "Distanz" };

    private static final int HEADER_COLOR = 0xFFFFAA00;
    private static final int ROW_COLOR = 0xFFDDDDDD;
    private static final int TEXT_COLOR = 0xFFFFFFFF;

    private record Row(String id, String name, String team, int teamColor, String status,
                         boolean claimed, int diamonds, int x, int z) {}
    private record Cell(int x1, int y1, int x2, int y2, String id) {}

    private int page;
    private int team;
    private int usage;
    private int sort;
    private boolean reverse;
    private JsonObject lastData;
    private int refetchIn = 40;

    private boolean sortOpen;
    private int sortX, sortY, sortW, sortH;

    private int tableX, tableW;
    private final List<Cell> rowCells = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();

    public MenuVaultListScreen(Screen parent) {
        super("Vault-Liste", parent);
    }

    private String filter() {
        return page + "|" + TEAMS[team] + "|" + USAGES[usage] + "|" + SORTS[sort] + "|" + (reverse ? "1" : "0");
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        sortOpen = false;
        MenuCache.fetch(SECTION, filter());
        JsonObject data = MenuCache.get(SECTION, filter());
        lastData = data;
        render(data);
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch(SECTION, filter());
        }
        JsonObject data = MenuCache.get(SECTION, filter());
        if (data != null && (lastData == null || !data.toString().equals(lastData.toString()))) {
            lastData = data;
            reload();
        }
    }

    private void reload() {
        this.clearWidgets(); this.clearIcons();
        render(MenuCache.get(SECTION, filter()));
    }

    private void refetch() {
        MenuCache.fetch(SECTION, filter());
        lastData = MenuCache.get(SECTION, filter());
        reload();
    }

    private void render(JsonObject data) {
        rowCells.clear();
        rows.clear();
        if (data == null) {
            addBackButton(this.height - 34);
            return;
        }
        page = num(data, "page", page);
        int totalPages = Math.max(1, num(data, "totalPages", 1));

        int w = Math.min(380, this.width - margin * 2);
        int x = (this.width - w) / 2;

        int sortW = Math.min(120, Math.max(80, w / 3));
        int filtersW = Math.max(60, w - sortW - 8);

        // group 1: team
        int[] teamFit = UiFit.fit(new int[] { filtersW / 3, filtersW / 3, filtersW / 3 }, 4, filtersW, 18, 2);
        int teamX = x;
        for (int i = 0; i < TEAMS.length; i++) {
            final int index = i;
            Button b = addButton(teamX, 44, teamFit[i], (i == team ? "• " : "") + TEAM_LABELS[i], () -> setTeam(index));
            b.active = i != team;
            teamX += teamFit[i] + teamFit[teamFit.length - 1];
        }

        // group 2: usage
        int[] usageFit = UiFit.fit(new int[] { filtersW / 3, filtersW / 3, filtersW / 3 }, 4, filtersW, 18, 2);
        int usageX = x;
        for (int i = 0; i < USAGES.length; i++) {
            final int index = i;
            Button b = addButton(usageX, 70, usageFit[i], (i == usage ? "• " : "") + USAGE_LABELS[i], () -> setUsage(index));
            b.active = i != usage;
            usageX += usageFit[i] + usageFit[usageFit.length - 1];
        }

        // sorting dropdown on the right
        this.sortX = x + w - sortW;
        this.sortY = 44;
        this.sortW = sortW;
        this.sortH = 20;
        this.addRenderableWidget(Button.builder(Component.literal("Sortierung: " + SORT_LABELS[sort] + "  ▾"), p -> {})
            .bounds(sortX, sortY, sortW, sortH).build());

        // table area
        tableX = x;
        tableW = w;
        int tableY = 100;

        JsonArray items = data.has("items") && data.get("items").isJsonArray()
            ? data.getAsJsonArray("items") : new JsonArray();
        int nameX = tableX;
        int teamXCol = tableX + (int) (tableW * 0.24);
        int statusX = tableX + (int) (tableW * 0.40);
        int positionX = tableX + (int) (tableW * 0.58);
        int diamondsX = tableX + (int) (tableW * 0.82);
        int right = tableX + tableW;
        int rowH = 12;
        int maxRows = Math.max(1, (this.height - 44 - (tableY + 14)) / rowH);

        int added = 0;
        int y = tableY + 14;
        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            if (added >= maxRows) break;
            JsonObject it = el.getAsJsonObject();
            String name = str(it, "name", "?");
            String teamName = str(it, "team", "");
            int teamColor = teamColor(str(it, "teamKey", ""));
            boolean claimed = bool(it, "claimed", false);
            String status = claimed ? str(it, "owner", "") : "Frei";
            int diamonds = num(it, "diamonds", 0);
            int vx = num(it, "x", 0);
            int vz = num(it, "z", 0);
            String id = str(it, "id", "");
            rows.add(new Row(id, name, teamName, teamColor, status, claimed, diamonds, vx, vz));
            rowCells.add(new Cell(nameX, y - 1, right, y - 1 + rowH, id));
            y += rowH;
            added++;
        }
        // remember layout for drawing in extractRenderState
        this.teamXCol = teamXCol;
        this.statusX = statusX;
        this.diamondsX = diamondsX;
        this.positionX = positionX;
        this.nameXCol = nameX;
        this.tableRight = right;
        this.tableY = tableY;

        // Page selector like PlaytimeScreen: small </> buttons with the
        // page number between them (drawn in extractRenderState).
        int navY = this.height - 28;
        int navW = 24; int navGap = 6; int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = addButton(nx, navY, navW, "<", () -> { page = Math.max(0, page - 1); refetch(); });
        prev.active = page > 0;
        Button next = addButton(nx + navW + navGap + labelW + navGap, navY, navW, ">", () -> { page = page + 1; refetch(); });
        next.active = page < totalPages - 1;
        addBackButton(this.height - 34);
    }

    private int nameXCol, teamXCol, statusX, diamondsX, positionX, tableRight, tableY;

    private void setTeam(int index) { team = index; page = 0; sortOpen = false; refetch(); }
    private void setUsage(int index) { usage = index; page = 0; sortOpen = false; refetch(); }

    private Button addButton(int x, int y, int w, String label, Runnable press) {
        Button b = Button.builder(Component.literal(cut(label, Math.max(10, w - 10))), p -> press.run())
            .bounds(x, y, w, 20).build();
        this.addRenderableWidget(b);
        return b;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != 0) return super.mouseClicked(event, doubleClick);
        double mx = event.x(), my = event.y();
        if (sortOpen) {
            if (inside(mx, my, sortX, sortY, sortW, sortH)) { sortOpen = false; return true; }
            for (int i = 0; i < SORTS.length; i++) {
                int oy = sortY + sortH + i * sortH;
                if (inside(mx, my, sortX, oy, sortW, sortH)) {
                    if (sort != i) { sort = i; page = 0; refetch(); }
                    sortOpen = false;
                    return true;
                }
            }
            // reverse-order toggle (last dropdown row)
            int toggleY = sortY + sortH + SORTS.length * sortH;
            if (inside(mx, my, sortX, toggleY, sortW, sortH)) {
                reverse = !reverse;
                page = 0;
                refetch();
                sortOpen = false;
                return true;
            }
            sortOpen = false;
            return true;
        }
        if (inside(mx, my, sortX, sortY, sortW, sortH)) { sortOpen = true; return true; }
        // vault row click -> info
        if (!sortOpen) {
            for (Cell c : rowCells) {
                if (mx >= c.x1() && mx < c.x2() && my >= c.y1() && my < c.y2()) {
                    JsonObject o = new JsonObject();
                    o.addProperty("menu", SECTION);
                    o.addProperty("action", "click");
                    o.addProperty("id", c.id());
                    MenuCache.action(o);
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        JsonObject data = MenuCache.get(SECTION, filter());
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
        } else {
            int totalPages = Math.max(1, num(data, "totalPages", 1));
            int total = num(data, "total", 0);
            extractor.centeredText(this.font,
                Component.literal(total + " Vaults"),
                this.width / 2, 27, 0xFFAAAAAA);
            extractor.centeredText(this.font,
                Component.literal((page + 1) + "/" + totalPages),
                this.width / 2, this.height - 28 + 6, 0xFFAAAAAA);
        }

        if (data != null) renderTable(extractor);
        if (sortOpen) renderDropdown(extractor);
    }

    private void renderTable(GuiGraphicsExtractor extractor) {
        int nameColW = teamXCol - nameXCol - 4;
        int teamColW = statusX - teamXCol - 4;
        int statusColW = positionX - statusX - 4;
        int positionColW = diamondsX - positionX - 4;
        int diamondsColW = tableRight - diamondsX;

        extractor.text(this.font, Component.literal("Name"), nameXCol, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Team"), teamXCol, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Status"), statusX, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Position"), positionX, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Diamanten"), diamondsX, tableY, HEADER_COLOR);

        int y = tableY + 14;
        if (rows.isEmpty()) {
            extractor.text(this.font, Component.literal("Keine Vaults gefunden."), nameXCol, y, ROW_COLOR);
            return;
        }
        for (Row row : rows) {
            extractor.text(this.font, Component.literal(cut(row.name(), nameColW)), nameXCol, y, TEXT_COLOR);
            extractor.text(this.font, Component.literal(cut(row.team(), teamColW)), teamXCol, y, row.teamColor());
            extractor.text(this.font, Component.literal(cut(row.status(), statusColW)), statusX, y, ROW_COLOR);
            String pos = row.x() + " | " + row.z();
            extractor.text(this.font, Component.literal(cut(pos, positionColW)), positionX, y, ROW_COLOR);
            String diamonds = row.claimed() ? Integer.toString(row.diamonds()) : "-";
            extractor.text(this.font, Component.literal(cut(diamonds, diamondsColW)), diamondsX, y, ROW_COLOR);
            y += 12;
        }
    }

    /** Sidebar team colors: TEAM_A green, TEAM_B blue. */
    private static int teamColor(String teamKey) {
        return switch (teamKey) {
            case "TEAM_A" -> 0xFF55FF55;
            case "TEAM_B" -> 0xFF5555FF;
            default -> ROW_COLOR;
        };
    }

    private void renderDropdown(GuiGraphicsExtractor extractor) {
        int listH = (SORTS.length + 1) * sortH + 2;
        extractor.fill(sortX, sortY + sortH, sortX + sortW, sortY + sortH + listH, 0xFF000000);
        extractor.fill(sortX + 1, sortY + sortH + 1, sortX + sortW - 1, sortY + sortH + listH - 1, 0xFF3A3A3A);
        for (int i = 0; i < SORTS.length; i++) {
            int oy = sortY + sortH + i * sortH;
            if (i == sort) extractor.fill(sortX + 1, oy + 1, sortX + sortW - 1, oy + sortH - 1, 0xFF5A5A5A);
            extractor.centeredText(this.font, Component.literal(SORT_LABELS[i] + (i == sort ? "  •" : "")),
                sortX + sortW / 2, oy + 6, 0xFFFFFFFF);
        }
        int toggleY = sortY + sortH + SORTS.length * sortH;
        if (reverse) extractor.fill(sortX + 1, toggleY + 1, sortX + sortW - 1, toggleY + sortH - 1, 0xFF5A5A5A);
        extractor.centeredText(this.font, Component.literal("Umgekehrt  " + (reverse ? "●" : "○")),
            sortX + sortW / 2, toggleY + 6, 0xFFFFFFFF);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int num(JsonObject o, String key, int fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isNumber()
            ? o.get(key).getAsInt() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean()
            ? o.get(key).getAsBoolean() : fallback;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}

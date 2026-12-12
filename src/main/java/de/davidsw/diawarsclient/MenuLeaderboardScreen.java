package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Bestenliste (leaderboards): day/week/month standings for advancements,
 * playtime, enemy kills and deaths. Section filter is
 * {@code category|period|page}; the server sends one page sized to the rows
 * this GUI can show (reported via the usual page-size handshake), plus the
 * prizes, the deadline and the viewer's own standing.
 */
public class MenuLeaderboardScreen extends MenuBaseScreen {
    private static final String SECTION = "leaderboard";
    private static final String[] CATEGORIES = { "advancements", "playtime", "kills", "deaths" };
    private static final String[] CATEGORY_LABELS = { "Advancements", "Spielzeit", "Gegnerkills", "Tode" };
    private static final String[] PERIODS = { "day", "week", "month" };
    private static final String[] PERIOD_LABELS = { "Tag", "Woche", "Monat" };

    private static final int HEADER_COLOR = 0xFFFFAA00;
    private static final int ROW_COLOR = 0xFFDDDDDD;
    private static final int TEXT_COLOR = 0xFFFFFFFF;
    private static final int GOLD_COLOR = 0xFFFFAA00;
    private static final int SILVER_COLOR = 0xFFDDDDDD;
    private static final int BRONZE_COLOR = 0xFFFFB070;
    private static final int GRAY_COLOR = 0xFFAAAAAA;
    private static final int RED_COLOR = 0xFFFF5555;
    private static final int AQUA_COLOR = 0xFF55FFFF;

    private static final int TABLE_HEADER_Y = 112;
    private static final int ROWS_Y = 126;
    private static final int ROW_H = 12;
    private static final int BOTTOM_RESERVE = 46;

    private record Row(int rank, String name, String team, int teamColor, String value, boolean mine) { }

    private int category;
    private int period;
    private int page;
    private JsonObject lastData;
    private int refetchIn = 40;

    private final List<Row> rows = new ArrayList<>();
    private int tableX = 20;
    private int tableW = 100;
    private int nameXCol = 20;
    private int teamXCol = 60;
    private int valueXCol = 100;
    private int prizeXCol = 100;
    private int tableRight = 120;
    private int tableY = TABLE_HEADER_Y;

    private String deadlineLabel = "";
    private String periodLabel = "";
    private String status = "ACTIVE";
    private String hint = "";
    private String myFormatted = "";
    private String minPlaytimeLabel = "";
    private int myRank;
    private int prize1;
    private int prize2;
    private int prize3;

    public MenuLeaderboardScreen(Screen parent) {
        super("Bestenliste", parent);
    }

    private String filter() {
        return CATEGORIES[category] + "|" + PERIODS[period] + "|" + page;
    }

    private int fitRows() {
        return Math.max(1, (this.height - BOTTOM_RESERVE - ROWS_Y) / ROW_H);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.rows.clear();
        MenuCache.pageSize(fitRows());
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
        this.clearWidgets();
        this.clearIcons();
        render(MenuCache.get(SECTION, filter()));
    }

    private void refetch() {
        MenuCache.fetch(SECTION, filter());
        lastData = MenuCache.get(SECTION, filter());
        reload();
    }

    private void render(JsonObject data) {
        rows.clear();
        if (data == null) {
            addBackButton(this.height - 34);
            return;
        }
        page = num(data, "page", page);
        int totalPages = Math.max(1, num(data, "totalPages", 1));
        deadlineLabel = str(data, "deadlineLabel", "");
        periodLabel = str(data, "periodLabel", "");
        status = str(data, "status", "ACTIVE");
        hint = str(data, "hint", "");
        myFormatted = str(data, "myFormatted", "");
        minPlaytimeLabel = str(data, "minPlaytimeLabel", "");
        myRank = num(data, "myRank", 0);
        JsonArray prizes = data.has("prizes") && data.get("prizes").isJsonArray()
            ? data.getAsJsonArray("prizes") : new JsonArray();
        prize1 = prizes.size() > 0 ? prizes.get(0).getAsInt() : 0;
        prize2 = prizes.size() > 1 ? prizes.get(1).getAsInt() : 0;
        prize3 = prizes.size() > 2 ? prizes.get(2).getAsInt() : 0;

        int avail = this.width - margin * 2;

        // Period row (Tag / Woche / Monat).
        int[] periodFit = UiFit.fit(new int[] { 80, 80, 90 }, 4, avail, 18, 2);
        int periodTotal = periodFit[0] + periodFit[1] + periodFit[2] + periodFit[periodFit.length - 1] * 2;
        int px = (this.width - periodTotal) / 2;
        for (int i = 0; i < PERIODS.length; i++) {
            final int index = i;
            Button b = addButton(px, 26, periodFit[i], (i == period ? "• " : "") + PERIOD_LABELS[i],
                () -> { period = index; page = 0; refetch(); });
            b.active = i != period;
            px += periodFit[i] + periodFit[periodFit.length - 1];
        }

        // Category row.
        int[] catFit = UiFit.fit(new int[] { 104, 84, 104, 72 }, 4, avail, 18, 2);
        int catTotal = catFit[0] + catFit[1] + catFit[2] + catFit[3] + catFit[catFit.length - 1] * 3;
        int cx = (this.width - catTotal) / 2;
        for (int i = 0; i < CATEGORIES.length; i++) {
            final int index = i;
            Button b = addButton(cx, 50, catFit[i], (i == category ? "• " : "") + CATEGORY_LABELS[i],
                () -> { category = index; page = 0; refetch(); });
            b.active = i != category;
            cx += catFit[i] + catFit[catFit.length - 1];
        }

        // Table rows for this page.
        int w = Math.min(380, avail);
        tableX = (this.width - w) / 2;
        tableW = w;
        nameXCol = tableX + 34;
        teamXCol = tableX + (int) (w * 0.42);
        valueXCol = tableX + (int) (w * 0.64);
        prizeXCol = tableX + (int) (w * 0.82);
        tableRight = tableX + w;
        tableY = TABLE_HEADER_Y;

        JsonArray items = data.has("items") && data.get("items").isJsonArray()
            ? data.getAsJsonArray("items") : new JsonArray();
        int maxRows = fitRows();
        int added = 0;
        for (JsonElement el : items) {
            if (!el.isJsonObject() || added >= maxRows) continue;
            JsonObject it = el.getAsJsonObject();
            rows.add(new Row(
                num(it, "rank", 0),
                str(it, "name", "?"),
                str(it, "team", ""),
                teamColor(str(it, "teamKey", "")),
                str(it, "formatted", str(it, "value", "?")),
                bool(it, "me", false)));
            added++;
        }

        // Page selector like the vault list: small </> buttons, page text drawn.
        int navY = this.height - 28;
        int navW = 24;
        int navGap = 6;
        int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = addButton(nx, navY, navW, "<", () -> { page = Math.max(0, page - 1); refetch(); });
        prev.active = page > 0;
        Button next = addButton(nx + navW + navGap + labelW + navGap, navY, navW, ">",
            () -> { page = page + 1; refetch(); });
        next.active = page < totalPages - 1;
        addBackButton(this.height - 34);
    }

    private Button addButton(int x, int y, int w, String label, Runnable press) {
        Button b = Button.builder(Component.literal(cut(label, Math.max(10, w - 10))), p -> press.run())
            .bounds(x, y, w, 20).build();
        this.addRenderableWidget(b);
        return b;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        JsonObject data = MenuCache.get(SECTION, filter());
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, GRAY_COLOR);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(str(data, "error", "Fehler"), this.width - margin * 2)),
                this.width / 2, this.height / 2, RED_COLOR);
            return;
        }

        int totalPages = Math.max(1, num(data, "totalPages", 1));
        int maxWidth = this.width - margin * 2;
        String deadline = "Frist: " + deadlineLabel + (periodLabel.isEmpty() ? "" : " · " + periodLabel);
        extractor.centeredText(this.font, Component.literal(cut(deadline, maxWidth)), this.width / 2, 76, GRAY_COLOR);
        if ("STOPPED".equals(status)) {
            extractor.centeredText(this.font,
                Component.literal(cut("Diese Runde wurde angehalten – keine Preise", maxWidth)),
                this.width / 2, 88, RED_COLOR);
        } else if ("PAID".equals(status) || "DONE".equals(status)) {
            extractor.centeredText(this.font,
                Component.literal(cut("Diese Runde ist beendet", maxWidth)),
                this.width / 2, 88, GRAY_COLOR);
        } else if (!hint.isEmpty()) {
            extractor.centeredText(this.font, Component.literal(cut(hint, maxWidth)), this.width / 2, 88, GRAY_COLOR);
        }
        extractor.centeredText(this.font,
            Component.literal((page + 1) + "/" + totalPages),
            this.width / 2, this.height - 28 + 6, GRAY_COLOR);

        // The viewer's own standing, pinned above the page selector.
        if (myRank > 0) {
            String mine = "Du: Platz " + myRank + " · " + myFormatted;
            extractor.centeredText(this.font, Component.literal(cut(mine, maxWidth)),
                this.width / 2, this.height - 46, AQUA_COLOR);
        } else if ("deaths".equals(CATEGORIES[category]) && !minPlaytimeLabel.isEmpty()
            && !"0s".equals(minPlaytimeLabel)) {
            String mine = "Du: nicht gewertet (mind. " + minPlaytimeLabel + " Spielzeit ohne AFK)";
            extractor.centeredText(this.font, Component.literal(cut(mine, maxWidth)),
                this.width / 2, this.height - 46, GRAY_COLOR);
        } else {
            extractor.centeredText(this.font, Component.literal("Du: noch nicht platziert"),
                this.width / 2, this.height - 46, GRAY_COLOR);
        }

        renderTable(extractor);
    }

    private void renderTable(GuiGraphicsExtractor extractor) {
        int nameColW = teamXCol - nameXCol - 4;
        int teamColW = valueXCol - teamXCol - 4;
        int valueColW = prizeXCol - valueXCol - 4;
        int prizeColW = tableRight - prizeXCol;

        extractor.text(this.font, Component.literal("Platz"), tableX, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Spieler"), nameXCol, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Team"), teamXCol, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Wert"), valueXCol, tableY, HEADER_COLOR);
        extractor.text(this.font, Component.literal("Preis"), prizeXCol, tableY, HEADER_COLOR);

        int y = ROWS_Y;
        if (rows.isEmpty()) {
            extractor.text(this.font, Component.literal("Noch keine Wertungen."), nameXCol, y, ROW_COLOR);
            return;
        }
        for (Row row : rows) {
            int rankColor = switch (row.rank()) {
                case 1 -> GOLD_COLOR;
                case 2 -> SILVER_COLOR;
                case 3 -> BRONZE_COLOR;
                default -> ROW_COLOR;
            };
            extractor.text(this.font, Component.literal("#" + row.rank()), tableX, y, rankColor);
            extractor.text(this.font, Component.literal(cut(row.name(), nameColW)), nameXCol, y,
                row.mine() ? AQUA_COLOR : TEXT_COLOR);
            extractor.text(this.font, Component.literal(cut(row.team(), teamColW)), teamXCol, y, row.teamColor());
            extractor.text(this.font, Component.literal(cut(row.value(), valueColW)), valueXCol, y, ROW_COLOR);
            String prize = prizeText(row.rank());
            extractor.text(this.font, Component.literal(cut(prize, prizeColW)), prizeXCol, y,
                "–".equals(prize) ? ROW_COLOR : GOLD_COLOR);
            y += ROW_H;
        }
    }

    /** Diamond prize for a place (from the section's prizes), or "–" without one. */
    private String prizeText(int rank) {
        if ("STOPPED".equals(status) || "DONE".equals(status)) return "–";
        int amount = switch (rank) {
            case 1 -> prize1;
            case 2 -> prize2;
            case 3 -> prize3;
            default -> 0;
        };
        return amount > 0 ? Integer.toString(amount) : "–";
    }

    /** Sidebar team colors: TEAM_A green, TEAM_B blue. */
    private static int teamColor(String teamKey) {
        return switch (teamKey) {
            case "TEAM_A" -> 0xFF55FF55;
            case "TEAM_B" -> 0xFF5555FF;
            default -> ROW_COLOR;
        };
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

package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Playtime stats dialog opened by the server ({@code diawars:playtime_dialog}).
 * Shows overview, world totals and individual session details with world shares.
 */
public class PlaytimeScreen extends Screen {
    private static final Gson GSON = new Gson();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault());

    private enum View { OVERVIEW, WORLDS, SESSIONS, SESSION_DETAIL }

    private String playerName;
    private long totalMs;
    private final Map<String, Long> categories = new LinkedHashMap<>();
    private final Map<String, Long> modes = new LinkedHashMap<>();
    private final List<WorldTotal> worlds = new ArrayList<>();
    private final List<SessionEntry> sessions = new ArrayList<>();
    private Long currentMs;
    private long longestMs;
    private String currentWorld;
    private String currentCategory;
    private String currentMode;
    private Long lastStartedAt;
    private Long lastDurationMs;

    private View view = View.OVERVIEW;
    private SessionEntry selectedSession;
    private int page;
    private List<Button> tabButtons = List.of();
    private Button prevButton;
    private Button nextButton;
    /** Centre x of the page-number slot between the paging buttons. */
    private int pageLabelCenterX;
    private Button backButton;
    private Screen parent;

    public void setParent(Screen parent) { this.parent = parent; }

    private record WorldTotal(String world, String category, String mode, long totalMs) {}
    private record Segment(String world, String category, String mode, long startedAt, long endedAt, long durationMs) {}
    private record SessionEntry(long startedAt, long endedAt, long durationMs, boolean active, List<Segment> segments) {}

    public static PlaytimeScreen parseOrNull(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc == null) return null;
            String name = stringOr(doc, "name", "?");
            long totalMs = longOr(doc, "totalMs", 0L);

            Map<String, Long> categories = new LinkedHashMap<>();
            JsonObject cats = objOrNull(doc, "categories");
            if (cats != null) {
                for (String key : cats.keySet()) categories.put(key, longOr(cats, key, 0L));
            }
            Map<String, Long> modes = new LinkedHashMap<>();
            JsonObject modesObj = objOrNull(doc, "modes");
            if (modesObj != null) {
                for (String key : modesObj.keySet()) modes.put(key, longOr(modesObj, key, 0L));
            }

            List<WorldTotal> worlds = new ArrayList<>();
            JsonArray worldsArr = arrOrNull(doc, "worlds");
            if (worldsArr != null) {
                for (JsonElement el : worldsArr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject w = el.getAsJsonObject();
                    worlds.add(new WorldTotal(stringOr(w, "world", "?"), stringOr(w, "category", "MAIN"),
                            stringOr(w, "mode", "PLAYING"), longOr(w, "totalMs", 0L)));
                }
            }

            List<SessionEntry> sessions = new ArrayList<>();
            JsonArray sessionsArr = arrOrNull(doc, "sessions");
            if (sessionsArr == null) sessionsArr = arrOrNull(doc, "recent"); // old clients/payloads
            if (sessionsArr != null) {
                for (JsonElement el : sessionsArr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject s = el.getAsJsonObject();
                    List<Segment> segments = new ArrayList<>();
                    JsonArray segArr = arrOrNull(s, "segments");
                    if (segArr != null) {
                        for (JsonElement se : segArr) {
                            if (!se.isJsonObject()) continue;
                            JsonObject seg = se.getAsJsonObject();
                            segments.add(new Segment(stringOr(seg, "world", "?"), stringOr(seg, "category", "MAIN"),
                                    stringOr(seg, "mode", "PLAYING"), longOr(seg, "startedAt", 0L),
                                    longOr(seg, "endedAt", 0L), longOr(seg, "durationMs", 0L)));
                        }
                    }
                    sessions.add(new SessionEntry(longOr(s, "startedAt", 0L), longOr(s, "endedAt", 0L),
                            longOr(s, "durationMs", 0L), s.has("active") && s.get("active").getAsBoolean(), segments));
                }
            }

            Long currentMs = doc.has("currentMs") && !doc.get("currentMs").isJsonNull() ? doc.get("currentMs").getAsLong() : null;
            long longestMs = longOr(doc, "longestMs", 0L);
            String currentWorld = stringOr(doc, "currentWorld", null);
            String currentCategory = stringOr(doc, "currentCategory", null);
            String currentMode = stringOr(doc, "currentMode", null);
            Long lastStartedAt = null;
            Long lastDurationMs = null;
            JsonObject last = objOrNull(doc, "last");
            if (last != null) {
                lastStartedAt = longOr(last, "startedAt", 0L);
                lastDurationMs = longOr(last, "durationMs", 0L);
            }
            return new PlaytimeScreen(name, totalMs, categories, modes, worlds, sessions, currentMs, longestMs,
                    currentWorld, currentCategory, currentMode, lastStartedAt, lastDurationMs);
        } catch (Exception e) {
            return null;
        }
    }

    private PlaytimeScreen(String playerName, long totalMs, Map<String, Long> categories, Map<String, Long> modes,
                           List<WorldTotal> worlds, List<SessionEntry> sessions, Long currentMs, long longestMs,
                           String currentWorld, String currentCategory, String currentMode,
                           Long lastStartedAt, Long lastDurationMs) {
        super(Component.literal("Spielzeit"));
        applyData(playerName, totalMs, categories, modes, worlds, sessions, currentMs, longestMs,
                currentWorld, currentCategory, currentMode, lastStartedAt, lastDurationMs);
    }

    private long lastRebuildAt;

    public boolean update(String json) {
        PlaytimeScreen parsed = parseOrNull(json);
        if (parsed == null) return false;
        // The dialog polls every second; most answers only advance the live
        // durations. Rebuilding then would drop focus/scroll every second —
        // apply the numbers and rebuild at most every 5s or on structure change.
        boolean structural = !parsed.sessions.equals(this.sessions)
                || !parsed.worlds.equals(this.worlds)
                || !parsed.categories.equals(this.categories)
                || !parsed.modes.equals(this.modes)
                || !java.util.Objects.equals(parsed.currentWorld, this.currentWorld)
                || !java.util.Objects.equals(parsed.currentCategory, this.currentCategory)
                || !java.util.Objects.equals(parsed.currentMode, this.currentMode);
        long nowMs = System.currentTimeMillis();
        if (!structural && nowMs - this.lastRebuildAt < 5000 && this.lastRebuildAt > 0) {
            applyData(parsed.playerName, parsed.totalMs, parsed.categories, parsed.modes, parsed.worlds, parsed.sessions,
                    parsed.currentMs, parsed.longestMs, parsed.currentWorld, parsed.currentCategory, parsed.currentMode,
                    parsed.lastStartedAt, parsed.lastDurationMs);
            return true;
        }
        long selectedStartedAt = this.selectedSession != null ? this.selectedSession.startedAt() : Long.MIN_VALUE;
        applyData(parsed.playerName, parsed.totalMs, parsed.categories, parsed.modes, parsed.worlds, parsed.sessions,
                parsed.currentMs, parsed.longestMs, parsed.currentWorld, parsed.currentCategory, parsed.currentMode,
                parsed.lastStartedAt, parsed.lastDurationMs);
        if (this.selectedSession != null) {
            this.selectedSession = null;
            for (SessionEntry s : this.sessions) {
                if (s.startedAt() == selectedStartedAt) {
                    this.selectedSession = s;
                    break;
                }
            }
            if (this.selectedSession == null && this.view == View.SESSION_DETAIL) {
                this.view = View.SESSIONS;
            }
        }
        if (this.minecraft != null) {
            // Remember the focused button by label so a rebuild (resize or
            // structural refresh) does not silently drop keyboard focus.
            Component focusedLabel = this.getFocused() instanceof Button b ? b.getMessage() : null;
            this.init();
            this.lastRebuildAt = System.currentTimeMillis();
            if (focusedLabel != null) {
                for (Object child : this.children()) {
                    if (child instanceof Button btn && btn.getMessage().equals(focusedLabel)) {
                        this.setFocused(btn);
                        break;
                    }
                }
            }
        }
        return true;
    }

    private void applyData(String playerName, long totalMs, Map<String, Long> categories, Map<String, Long> modes,
                           List<WorldTotal> worlds, List<SessionEntry> sessions, Long currentMs, long longestMs,
                           String currentWorld, String currentCategory, String currentMode,
                           Long lastStartedAt, Long lastDurationMs) {
        this.playerName = playerName;
        this.totalMs = totalMs;
        this.categories.clear();
        this.categories.putAll(categories);
        this.modes.clear();
        this.modes.putAll(modes);
        this.worlds.clear();
        this.worlds.addAll(worlds);
        this.sessions.clear();
        this.sessions.addAll(sessions);
        this.currentMs = currentMs;
        this.longestMs = longestMs;
        this.currentWorld = currentWorld;
        this.currentCategory = currentCategory;
        this.currentMode = currentMode;
        this.lastStartedAt = lastStartedAt;
        this.lastDurationMs = lastDurationMs;
    }

    @Override
    protected void init() {
        this.clearWidgets();
        int tabY = 30;
        String[] labels = new String[]{"Übersicht", "Welten", "Sitzungen"};
        View[] views = new View[]{View.OVERVIEW, View.WORLDS, View.SESSIONS};
        int[] widths = UiFit.fit(new int[]{90, 90, 90}, 4, Math.max(40, this.width - 40), 60, 4);
        int tabGap = widths[widths.length - 1];
        int totalW = widths[0] + widths[1] + widths[2] + tabGap * 2;
        int x = (this.width - totalW) / 2;
        List<Button> tabs = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            final View target = views[i];
            Button b = Button.builder(Component.literal(labels[i]), btn -> {
                this.view = target;
                this.selectedSession = null;
                this.page = 0;
                this.init();
            }).bounds(x, tabY, widths[i], 20).build();
            b.active = !(this.view == target || (this.view == View.SESSION_DETAIL && target == View.SESSIONS));
            this.addRenderableWidget(b);
            tabs.add(b);
            x += widths[i] + tabGap;
        }
        this.tabButtons = tabs;

        boolean showPaging = this.view == View.SESSIONS || this.view == View.WORLDS
                || (this.view == View.SESSION_DETAIL && selectedSession != null && !selectedSession.segments().isEmpty());
        List<Integer> bottomWidths = new ArrayList<>();
        if (this.view == View.SESSION_DETAIL) bottomWidths.add(80); // back to the session list
        if (showPaging) {
            bottomWidths.add(24); // previous page
            bottomWidths.add(48); // page number between the buttons
            bottomWidths.add(24); // next page
        }
        int count = bottomWidths.size();
        int[] row = UiFit.fit(bottomWidths.stream().mapToInt(Integer::intValue).toArray(), 6,
                Math.max(40, this.width - 40), 20, 4);
        int gap = row[count];
        int rowW = 0;
        for (int i = 0; i < count; i++) rowW += row[i];
        rowW += gap * (count - 1);

        int index = 0;
        if (this.view == View.SESSION_DETAIL) {
            this.backButton = bottomButton(row, gap, rowW, index++, "Zurück", b -> {
                this.view = View.SESSIONS;
                this.selectedSession = null;
                this.page = 0;
                this.init();
            });
        }
        if (showPaging) {
            this.prevButton = bottomButton(row, gap, rowW, index++, "<", b -> {
                if (this.page > 0) { this.page--; this.init(); }
            });
            int labelIndex = index++;
            int labelX = (this.width - rowW) / 2;
            for (int i = 0; i < labelIndex; i++) labelX += row[i] + gap;
            this.pageLabelCenterX = labelX + row[labelIndex] / 2;
            this.nextButton = bottomButton(row, gap, rowW, index++, ">", b -> {
                if (this.page < maxPage()) { this.page++; this.init(); }
            });
        } else {
            this.prevButton = null;
            this.nextButton = null;
        }
        // Back lives in the upper-left corner as an icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createBack(
                b -> MenuScreens.openClientMenu(this.minecraft, this.parent)));
        // Close lives in the upper-right corner as a close icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createClose());

        updatePagingButtons();
        buildSessionButtons();
    }

    /** Adds one centred bottom-row button and returns it. */
    private Button bottomButton(int[] row, int gap, int rowW, int index, String label, Button.OnPress press) {
        int x = (this.width - rowW) / 2;
        for (int i = 0; i < index; i++) x += row[i] + gap;
        return this.addRenderableWidget(Button.builder(Component.literal(label), press)
                .bounds(x, this.height - 28, row[index], 20).build());
    }

    private void buildSessionButtons() {
        if (this.view != View.SESSIONS) return;
        int perPage = sessionsPerPage();
        int start = this.page * perPage;
        int end = Math.min(sessions.size(), start + perPage);
        int y = 68;
        int buttonWidth = Math.min(360, this.width - 40);
        int bx = (this.width - buttonWidth) / 2;
        for (int i = start; i < end; i++) {
            SessionEntry entry = sessions.get(i);
            String label = DATE.format(Instant.ofEpochMilli(entry.startedAt())) + " - " + formatDuration(entry.durationMs())
                    + (entry.active() ? " (aktiv)" : "");
            label = trimToWidth(label, buttonWidth - 12);
            Button b = Button.builder(Component.literal(label), btn -> {
                this.selectedSession = entry;
                this.view = View.SESSION_DETAIL;
                this.page = 0;
                this.init();
            }).bounds(bx, y, buttonWidth, 20).build();
            this.addRenderableWidget(b);
            y += 24;
        }
    }

    private int sessionsPerPage() {
        return Math.max(1, (this.height - 110) / 24);
    }

    private int maxPage() {
        if (this.view == View.SESSIONS) return Math.max(0, (sessions.size() - 1) / sessionsPerPage());
        if (this.view == View.WORLDS) return Math.max(0, (aggregatedWorldRows().size() - 1) / worldRowsPerPage());
        if (this.view == View.SESSION_DETAIL && selectedSession != null) return Math.max(0, (selectedSession.segments().size() - 1) / detailRowsPerPage());
        return 0;
    }

    private int worldRowsPerPage() { return Math.max(1, (this.height - 120) / 12); }
    private int detailRowsPerPage() { return Math.max(1, (this.height - 145) / 12); }

    private void updatePagingButtons() {
        if (this.prevButton == null || this.nextButton == null) return;
        int max = maxPage();
        this.prevButton.active = this.page > 0;
        this.nextButton.active = this.page < max;
    }

    @Override
    public void onClose() {
        if (this.parent != null && this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        int center = this.width / 2;
        extractor.centeredText(this.font, Component.literal("Spielzeit: " + playerName), center, 12, 0xFFFFFFFF);

        switch (this.view) {
            case OVERVIEW -> renderOverview(extractor, center);
            case WORLDS -> renderWorlds(extractor, center);
            case SESSIONS -> renderSessionsHeader(extractor, center);
            case SESSION_DETAIL -> renderSessionDetail(extractor, center);
        }

        int max = maxPage();
        if (this.prevButton != null) {
            // Page number between the </> buttons, in the same row.
            extractor.centeredText(this.font, Component.literal((page + 1) + "/" + (max + 1)),
                    this.pageLabelCenterX, this.height - 28 + 6, 0xFFAAAAAA);
        }
    }

    private void renderOverview(GuiGraphicsExtractor extractor, int center) {
        int left = Math.max(20, center - 170);
        int y = 58;
        int labelColor = 0xFFAAAAAA;
        int valueColor = 0xFFFFFFFF;
        y = line(extractor, left, y, "Gesamt", formatDuration(totalMs), labelColor, valueColor);
        y = line(extractor, left, y, "  Spielen", formatDuration(modes.getOrDefault("PLAYING", 0L)), labelColor, valueColor);
        y = line(extractor, left, y, "  Bauen", formatDuration(modes.getOrDefault("BUILDING", 0L)), labelColor, valueColor);
        y += 2;
        y = line(extractor, left, y, "Hauptwelt", formatDuration(categories.getOrDefault("MAIN", 0L)), labelColor, valueColor);
        y = line(extractor, left, y, "Lobby", formatDuration(categories.getOrDefault("LOBBY", 0L)), labelColor, valueColor);
        y = line(extractor, left, y, "Event-Welt", formatDuration(categories.getOrDefault("EVENT", 0L)), labelColor, valueColor);
        y += 4;
        y = line(extractor, left, y, "Aktuelle Sitzung", currentMs == null ? "offline" : formatDuration(currentMs), labelColor, valueColor);
        if (lastDurationMs != null) {
            String lastText = formatDuration(lastDurationMs) + (lastStartedAt != null ? " (" + DATE.format(Instant.ofEpochMilli(lastStartedAt)) + ")" : "");
            y = line(extractor, left, y, "Letzte Sitzung", lastText, labelColor, valueColor);
        } else if (currentMs == null) {
            y = line(extractor, left, y, "Letzte Sitzung", "keine", labelColor, valueColor);
        }
        y = line(extractor, left, y, "Längste Sitzung", longestMs > 0 ? formatDuration(longestMs) : "keine", labelColor, valueColor);
        if (currentWorld != null) {
            String detail = categoryLabel(currentCategory);
            if (currentMode != null) detail = detail.isEmpty() ? modeLabel(currentMode) : detail + ", " + modeLabel(currentMode);
            line(extractor, left, y, "Aktuelle Welt", currentWorld + (detail.isEmpty() ? "" : " (" + detail + ")"), labelColor, valueColor);
        }
    }

    private record WorldRow(String world, String category, long playingMs, long buildingMs) {
        long total() { return playingMs + buildingMs; }
    }

    private List<WorldRow> aggregatedWorldRows() {
        Map<String, WorldRow> byWorld = new LinkedHashMap<>();
        for (WorldTotal wt : worlds) {
            WorldRow prev = byWorld.get(wt.world());
            long playing = (prev == null ? 0L : prev.playingMs()) + ("BUILDING".equals(wt.mode()) ? 0L : wt.totalMs());
            long building = (prev == null ? 0L : prev.buildingMs()) + ("BUILDING".equals(wt.mode()) ? wt.totalMs() : 0L);
            String category = prev == null ? wt.category() : prev.category();
            byWorld.put(wt.world(), new WorldRow(wt.world(), category, playing, building));
        }
        List<WorldRow> rows = new ArrayList<>(byWorld.values());
        rows.sort(Comparator.comparingLong(WorldRow::total).reversed());
        return rows;
    }

    private void renderWorlds(GuiGraphicsExtractor extractor, int center) {
        List<WorldRow> rows = aggregatedWorldRows();
        int left = Math.max(20, center - 190);
        int y = 58;
        if (rows.isEmpty()) {
            extractor.text(this.font, Component.literal("Keine Weltdaten vorhanden."), left, y, 0xFFAAAAAA);
            return;
        }
        extractor.text(this.font, Component.literal("Welt"), left, y, 0xFFFFAA00);
        extractor.text(this.font, Component.literal("Spielen"), left + 170, y, 0xFFFFAA00);
        extractor.text(this.font, Component.literal("Bauen"), left + 250, y, 0xFFFFAA00);
        y += 14;
        int perPage = worldRowsPerPage();
        int start = page * perPage;
        int end = Math.min(rows.size(), start + perPage);
        for (int i = start; i < end; i++) {
            WorldRow row = rows.get(i);
            String name = trimToWidth(row.world() + " (" + categoryLabel(row.category()) + ")", 160);
            extractor.text(this.font, Component.literal(name), left, y, 0xFFFFFFFF);
            extractor.text(this.font, Component.literal(formatDuration(row.playingMs())), left + 170, y, 0xFFDDDDDD);
            // Building only happens in event worlds; main/lobby worlds have no Bauen time.
            String building = "MAIN".equals(row.category()) || "LOBBY".equals(row.category())
                    ? "-" : formatDuration(row.buildingMs());
            extractor.text(this.font, Component.literal(building), left + 250, y, 0xFFDDDDDD);
            y += 12;
        }
    }

    private void renderSessionsHeader(GuiGraphicsExtractor extractor, int center) {
        if (sessions.isEmpty()) {
            extractor.centeredText(this.font, Component.literal("Keine Sitzungen vorhanden."), center, 70, 0xFFAAAAAA);
        } else {
            extractor.centeredText(this.font, Component.literal("Wähle eine Sitzung für Details"), center, 54, 0xFFAAAAAA);
        }
    }

    private void renderSessionDetail(GuiGraphicsExtractor extractor, int center) {
        if (selectedSession == null) return;
        int left = Math.max(20, center - 190);
        int y = 58;
        extractor.text(this.font, Component.literal("Start: " + DATE.format(Instant.ofEpochMilli(selectedSession.startedAt()))), left, y, 0xFFFFFFFF);
        y += 12;
        extractor.text(this.font, Component.literal("Dauer: " + formatDuration(selectedSession.durationMs()) + (selectedSession.active() ? " (aktiv)" : "")), left, y, 0xFFDDDDDD);
        y += 16;
        extractor.text(this.font, Component.literal("Weltanteile:"), left, y, 0xFFFFAA00);
        y += 14;
        List<Segment> segs = selectedSession.segments();
        if (segs.isEmpty()) {
            extractor.text(this.font, Component.literal("Keine Segmentdaten vorhanden."), left, y, 0xFFAAAAAA);
            return;
        }
        // Aggregate by world+mode for share view
        Map<String, Long> shares = new LinkedHashMap<>();
        Map<String, String> shareCategory = new LinkedHashMap<>();
        Map<String, String> shareMode = new LinkedHashMap<>();
        for (Segment seg : segs) {
            String key = seg.world() + "\u0000" + seg.mode();
            shares.put(key, shares.getOrDefault(key, 0L) + seg.durationMs());
            shareCategory.put(key, seg.category());
            shareMode.put(key, seg.mode());
        }
        List<Map.Entry<String, Long>> shareList = new ArrayList<>(shares.entrySet());
        shareList.sort(Map.Entry.<String, Long>comparingByValue().reversed());
        long total = shareList.stream().mapToLong(Map.Entry::getValue).sum();
        int perPage = detailRowsPerPage();
        int start = page * perPage;
        int end = Math.min(shareList.size(), start + perPage);
        for (int i = start; i < end; i++) {
            Map.Entry<String, Long> e = shareList.get(i);
            String[] parts = e.getKey().split("\u0000", 2);
            String world = parts[0];
            String mode = shareMode.getOrDefault(e.getKey(), parts.length > 1 ? parts[1] : "PLAYING");
            String cat = shareCategory.getOrDefault(e.getKey(), "MAIN");
            long ms = e.getValue();
            int pct = total <= 0 ? 0 : (int) Math.round(ms * 100.0 / total);
            String text = trimToWidth(world + " (" + categoryLabel(cat) + ", " + modeLabel(mode) + ")", 190)
                    + " - " + formatDuration(ms) + " (" + pct + "%)";
            extractor.text(this.font, Component.literal(text), left, y, 0xFFDDDDDD);
            y += 12;
        }
    }

    private int line(GuiGraphicsExtractor extractor, int x, int y, String label, String value, int labelColor, int valueColor) {
        extractor.text(this.font, Component.literal(label + ": "), x, y, labelColor);
        int labelWidth = this.font.width(label + ": ");
        extractor.text(this.font, Component.literal(value), x + labelWidth, y, valueColor);
        return y + 11;
    }

    private String trimToWidth(String text, int maxWidth) {
        if (this.font.width(text) <= maxWidth) return text;
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }

    private static String formatDuration(long millis) {
        long remaining = Math.max(0L, millis) / 1000L;
        long days = remaining / 86_400;
        remaining %= 86_400;
        long hours = remaining / 3_600;
        remaining %= 3_600;
        long minutes = remaining / 60;
        long seconds = remaining % 60;
        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0 || days > 0) sb.append(hours).append("h ");
        if (minutes > 0 || hours > 0 || days > 0) sb.append(minutes).append("m ");
        sb.append(seconds).append("s");
        return sb.toString().trim();
    }

    private static String categoryLabel(String raw) {
        if (raw == null) return "";
        return switch (raw) {
            case "MAIN" -> "Hauptwelt";
            case "LOBBY" -> "Lobby";
            case "EVENT" -> "Event-Welt";
            default -> raw;
        };
    }

    private static String modeLabel(String raw) {
        if (raw == null) return "";
        return switch (raw) {
            case "BUILDING" -> "Bauen";
            case "PLAYING" -> "Spielen";
            default -> raw;
        };
    }

    private static String stringOr(JsonObject doc, String key, String fallback) {
        if (doc != null && doc.has(key) && doc.get(key).isJsonPrimitive()) return doc.get(key).getAsString();
        return fallback;
    }

    private static long longOr(JsonObject doc, String key, long fallback) {
        if (doc != null && doc.has(key) && doc.get(key).isJsonPrimitive() && doc.get(key).getAsJsonPrimitive().isNumber()) {
            return doc.get(key).getAsLong();
        }
        return fallback;
    }

    private static JsonObject objOrNull(JsonObject doc, String key) {
        if (doc != null && doc.has(key) && doc.get(key).isJsonObject()) return doc.getAsJsonObject(key);
        return null;
    }

    private static JsonArray arrOrNull(JsonObject doc, String key) {
        if (doc != null && doc.has(key) && doc.get(key).isJsonArray()) return doc.getAsJsonArray(key);
        return null;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

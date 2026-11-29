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
import java.util.List;

/**
 * Read-only playtime stats dialog opened by the server ({@code diawars:playtime_dialog}).
 */
public class PlaytimeScreen extends Screen {
    private static final Gson GSON = new Gson();
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault());

    private final String playerName;
    private final long totalMs;
    private final long mainMs;
    private final long lobbyMs;
    private final long eventMs;
    private final Long currentMs;
    private final long longestMs;
    private final String currentWorld;
    private final String currentCategory;
    private final Long lastStartedAt;
    private Screen parent;

    public void setParent(Screen parent) {
        this.parent = parent;
    }
    private final Long lastDurationMs;
    private final List<long[]> recent; // [startedAt, durationMs]

    public static PlaytimeScreen parseOrNull(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc == null) return null;
            String name = stringOr(doc, "name", "?");
            long totalMs = longOr(doc, "totalMs", 0L);
            JsonObject categories = objOrNull(doc, "categories");
            long mainMs = categories == null ? 0L : longOr(categories, "MAIN", 0L);
            long lobbyMs = categories == null ? 0L : longOr(categories, "LOBBY", 0L);
            long eventMs = categories == null ? 0L : longOr(categories, "EVENT", 0L);
            Long currentMs = doc.has("currentMs") && !doc.get("currentMs").isJsonNull()
                    ? doc.get("currentMs").getAsLong() : null;
            long longestMs = longOr(doc, "longestMs", 0L);
            String currentWorld = stringOr(doc, "currentWorld", null);
            String currentCategory = stringOr(doc, "currentCategory", null);
            Long lastStartedAt = null;
            Long lastDurationMs = null;
            JsonObject last = objOrNull(doc, "last");
            if (last != null) {
                lastStartedAt = longOr(last, "startedAt", 0L);
                lastDurationMs = longOr(last, "durationMs", 0L);
            }
            List<long[]> recent = new ArrayList<>();
            JsonArray recentArr = arrOrNull(doc, "recent");
            if (recentArr != null) {
                for (JsonElement el : recentArr) {
                    if (!el.isJsonObject()) continue;
                    JsonObject r = el.getAsJsonObject();
                    recent.add(new long[]{longOr(r, "startedAt", 0L), longOr(r, "durationMs", 0L)});
                }
            }
            return new PlaytimeScreen(name, totalMs, mainMs, lobbyMs, eventMs, currentMs, longestMs,
                    currentWorld, currentCategory, lastStartedAt, lastDurationMs, recent);
        } catch (Exception e) {
            return null;
        }
    }

    private PlaytimeScreen(String playerName, long totalMs, long mainMs, long lobbyMs, long eventMs,
                           Long currentMs, long longestMs, String currentWorld, String currentCategory,
                           Long lastStartedAt, Long lastDurationMs, List<long[]> recent) {
        super(Component.literal("Spielzeit"));
        this.playerName = playerName;
        this.totalMs = totalMs;
        this.mainMs = mainMs;
        this.lobbyMs = lobbyMs;
        this.eventMs = eventMs;
        this.currentMs = currentMs;
        this.longestMs = longestMs;
        this.currentWorld = currentWorld;
        this.currentCategory = currentCategory;
        this.lastStartedAt = lastStartedAt;
        this.lastDurationMs = lastDurationMs;
        this.recent = recent;
    }

    @Override
    protected void init() {
        int buttonWidth = 120;
        this.addRenderableWidget(Button.builder(Component.literal("Schließen"), b -> this.onClose())
                .bounds((this.width - buttonWidth) / 2, this.height - 30, buttonWidth, 20).build());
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
        int y = 18;
        extractor.centeredText(this.font, Component.literal("Spielzeit: " + playerName), center, y, 0xFFFFFFFF);
        y += 18;

        int left = Math.max(20, center - 170);
        int right = Math.min(this.width - 20, center + 170);
        int labelColor = 0xFFAAAAAA;
        int valueColor = 0xFFFFFFFF;

        y = line(extractor, left, y, "Gesamt", formatDuration(totalMs), labelColor, valueColor);
        y = line(extractor, left, y, "  Hauptwelt", formatDuration(mainMs), labelColor, valueColor);
        y = line(extractor, left, y, "  Lobby", formatDuration(lobbyMs), labelColor, valueColor);
        y = line(extractor, left, y, "  Event-Welt", formatDuration(eventMs), labelColor, valueColor);
        y += 4;
        y = line(extractor, left, y, "Aktuelle Sitzung", currentMs == null ? "offline" : formatDuration(currentMs), labelColor, valueColor);
        if (lastDurationMs != null) {
            String lastText = formatDuration(lastDurationMs)
                    + (lastStartedAt != null ? " (" + DATE.format(Instant.ofEpochMilli(lastStartedAt)) + ")" : "");
            y = line(extractor, left, y, "Letzte Sitzung", lastText, labelColor, valueColor);
        } else if (currentMs == null) {
            y = line(extractor, left, y, "Letzte Sitzung", "keine", labelColor, valueColor);
        }
        y = line(extractor, left, y, "Längste Sitzung", longestMs > 0 ? formatDuration(longestMs) : "keine", labelColor, valueColor);
        if (currentWorld != null) {
            String cat = categoryLabel(currentCategory);
            y = line(extractor, left, y, "Aktuelle Welt", currentWorld + (cat.isEmpty() ? "" : " (" + cat + ")"), labelColor, valueColor);
        }

        if (!recent.isEmpty()) {
            y += 8;
            extractor.text(this.font, Component.literal("Letzte Sitzungen:"), left, y, 0xFFFFAA00);
            y += 12;
            for (long[] r : recent) {
                if (y > this.height - 45) break;
                String text = DATE.format(Instant.ofEpochMilli(r[0])) + " - " + formatDuration(r[1]);
                extractor.text(this.font, Component.literal(text), left + 8, y, 0xFFDDDDDD);
                y += 10;
            }
        }
    }

    private int line(GuiGraphicsExtractor extractor, int x, int y, String label, String value, int labelColor, int valueColor) {
        extractor.text(this.font, Component.literal(label + ": "), x, y, labelColor);
        int labelWidth = this.font.width(label + ": ");
        extractor.text(this.font, Component.literal(value), x + labelWidth, y, valueColor);
        return y + 11;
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

    private static String stringOr(JsonObject doc, String key, String fallback) {
        if (doc.has(key) && doc.get(key).isJsonPrimitive()) return doc.get(key).getAsString();
        return fallback;
    }

    private static long longOr(JsonObject doc, String key, long fallback) {
        if (doc.has(key) && doc.get(key).isJsonPrimitive() && doc.get(key).getAsJsonPrimitive().isNumber()) {
            return doc.get(key).getAsLong();
        }
        return fallback;
    }

    private static JsonObject objOrNull(JsonObject doc, String key) {
        if (doc.has(key) && doc.get(key).isJsonObject()) return doc.getAsJsonObject(key);
        return null;
    }

    private static JsonArray arrOrNull(JsonObject doc, String key) {
        if (doc.has(key) && doc.get(key).isJsonArray()) return doc.getAsJsonArray(key);
        return null;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

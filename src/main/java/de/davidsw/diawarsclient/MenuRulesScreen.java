package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Serverregeln (server rules): the admin-configured rule texts from the
 * plugin's {@code rules.yml}, sent as the {@code rules} menu section in
 * legal paragraph style — sections ({@code heading}, label "§1") over
 * paragraphs ({@code rule}, label "§1.1"). Older servers without labels
 * fall back to the flat number ("1."). Long texts are wrapped to the
 * centred column with a hanging indent under the label. Scrolling works
 * like the other menu screens.
 */
public class MenuRulesScreen extends MenuBaseScreen {
    private static final String SECTION = "rules";

    private static final int HEADING_COLOR = 0xFF55FFFF;
    private static final int RULE_COLOR = 0xFFDDDDDD;
    private static final int GRAY_COLOR = 0xFFAAAAAA;
    private static final int RED_COLOR = 0xFFFF5555;

    private static final int COLUMN_MAX = 360;
    private static final int TOP = 36;
    private static final int LINE_H = 11;
    private static final int HEADING_GAP = 4;

    /** One wrapped display line; [gapBefore] is extra space above it (headings). */
    private record Line(String text, int color, int gapBefore) { }

    private final List<Line> lines = new ArrayList<>();
    private JsonObject lastData;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;

    public MenuRulesScreen(Screen parent) {
        super("Serverregeln", parent);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        MenuCache.fetch(SECTION, "");
        JsonObject data = MenuCache.get(SECTION, "");
        lastData = data;
        rebuildLines(data);
        addBackButton(this.height - 34);
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch(SECTION, "");
        }
        JsonObject data = MenuCache.get(SECTION, "");
        if (data != null && !data.equals(lastData)) {
            lastData = data;
            rebuildLines(data);
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = scrollOffset - (int) (scrollY * 12);
            scrollOffset = Math.max(0, Math.min(maxScroll, next));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Wraps the section entries to the current column width and refreshes the scroll range. */
    private void rebuildLines(JsonObject data) {
        lines.clear();
        if (data != null && !data.has("error")) {
            int colW = Math.min(COLUMN_MAX, Math.max(40, this.width - margin * 2));
            JsonArray entries = data.has("entries") && data.get("entries").isJsonArray()
                ? data.getAsJsonArray("entries") : new JsonArray();
            for (JsonElement el : entries) {
                if (!el.isJsonObject()) continue;
                JsonObject entry = el.getAsJsonObject();
                String kind = str(entry, "kind", "rule");
                String text = str(entry, "text", "");
                String label = str(entry, "label", "");
                switch (kind) {
                    case "blank" -> lines.add(new Line("", RULE_COLOR, 0));
                    case "heading" -> {
                        if (!lines.isEmpty()) lines.add(new Line("", RULE_COLOR, 0));
                        String heading = label.isEmpty() ? text : label + " " + text;
                        List<String> parts = wrap(heading, colW);
                        for (int i = 0; i < parts.size(); i++) {
                            lines.add(new Line(parts.get(i), HEADING_COLOR, i == 0 ? HEADING_GAP : 0));
                        }
                    }
                    default -> {
                        String prefix = label.isEmpty() ? num(entry, "number", 0) + ". " : label + " ";
                        String indent = " ".repeat(prefix.length());
                        List<String> parts = wrap(text, colW - this.font.width(indent));
                        for (int i = 0; i < parts.size(); i++) {
                            lines.add(new Line((i == 0 ? prefix : indent) + parts.get(i), RULE_COLOR, 0));
                        }
                    }
                }
            }
        }
        int viewH = Math.max(20, (this.height - 38) - TOP);
        int contentH = 0;
        for (Line line : lines) contentH += LINE_H + line.gapBefore();
        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
    }

    /** Greedy word wrap to [maxWidth] px; overlong words are hard-cut by width. */
    private List<String> wrap(String text, int maxWidth) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            out.add("");
            return out;
        }
        int avail = Math.max(10, maxWidth);
        String rest = text.trim();
        while (!rest.isEmpty()) {
            if (this.font.width(rest) <= avail) {
                out.add(rest);
                break;
            }
            // Largest prefix that fits, then back off to the last space inside it.
            String cut = this.font.plainSubstrByWidth(rest, avail);
            int space = cut.lastIndexOf(' ');
            if (space > 0) {
                out.add(cut.substring(0, space).trim());
                rest = rest.substring(space + 1).trim();
            } else {
                out.add(cut.trim());
                rest = rest.substring(cut.length()).trim();
            }
        }
        if (out.isEmpty()) out.add("");
        return out;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        JsonObject data = MenuCache.get(SECTION, "");
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2 - 4, GRAY_COLOR);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(str(data, "error", "Fehler"), this.width - margin * 2)),
                this.width / 2, this.height / 2 - 4, RED_COLOR);
            return;
        }
        if (lines.isEmpty()) {
            extractor.centeredText(this.font, Component.literal("Noch keine Regeln hinterlegt."),
                this.width / 2, this.height / 2 - 4, GRAY_COLOR);
            return;
        }

        int colW = Math.min(COLUMN_MAX, Math.max(40, this.width - margin * 2));
        int x = (this.width - colW) / 2;
        int bottom = this.height - 38;
        int y = TOP - scrollOffset;
        for (Line line : lines) {
            y += line.gapBefore();
            if (y >= TOP && y + LINE_H <= bottom && !line.text().isEmpty()) {
                extractor.text(this.font, Component.literal(line.text()), x, y, line.color());
            }
            y += LINE_H;
        }
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int num(JsonObject o, String key, int fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isNumber()
            ? o.get(key).getAsInt() : fallback;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }
}

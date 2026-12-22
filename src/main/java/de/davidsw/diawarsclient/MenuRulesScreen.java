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
 * Serverregeln (server rules): exactly one main rule per page — § heading
 * with the rule's short name, the detailed explanation underneath and its
 * subrules (§1.1, §1.2, …). The plugin serves one rule per fetch (section
 * filter is the 1-based page); prev/next at the bottom page through them.
 * A rule that does not fit the viewport scrolls (mouse wheel) without
 * leaving the page. Older servers without § labels fall back to the flat
 * rule number.
 */
public class MenuRulesScreen extends MenuBaseScreen {
    private static final String SECTION = "rules";

    private static final int HEADING_COLOR = 0xFF55FFFF;
    private static final int TEXT_COLOR = 0xFFDDDDDD;
    private static final int SUBTEXT_COLOR = 0xFFAAAAAA;
    private static final int GRAY_COLOR = 0xFFAAAAAA;
    private static final int RED_COLOR = 0xFFFF5555;

    private static final int COLUMN_MAX = 380;
    private static final int TOP = 36;
    private static final int LINE_H = 11;
    private static final int HEADING_GAP = 6;
    private static final int SUB_INDENT = 12;
    private static final int TEXT_INDENT = 4;

    /** One wrapped display line at a horizontal [indent] within the column. */
    private record Line(String text, int color, int gapBefore, int indent) { }

    private final List<Line> lines = new ArrayList<>();
    private JsonObject lastData;
    private int refetchIn = 40;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private int page = 1;
    private int totalPages = 1;

    public MenuRulesScreen(Screen parent) {
        super("Serverregeln", parent);
    }

    private String filter() {
        return Integer.toString(page);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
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
        if (data != null && !data.equals(lastData)) {
            lastData = data;
            int serverPage = num(data, "page", page);
            if (serverPage != page) {
                // The server clamped the page (e.g. a rule was removed):
                // follow it and fetch that page's data.
                page = serverPage;
                MenuCache.fetch(SECTION, filter());
                return;
            }
            render(data);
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

    private void rebuildLines(JsonObject data) {
        lines.clear();
        if (data == null || data.has("error")) {
            maxScroll = 0;
            return;
        }
        int colW = Math.min(COLUMN_MAX, Math.max(40, this.width - margin * 2));
        JsonArray entries = data.has("entries") && data.get("entries").isJsonArray()
            ? data.getAsJsonArray("entries") : new JsonArray();
        for (JsonElement el : entries) {
            if (!el.isJsonObject()) continue;
            JsonObject entry = el.getAsJsonObject();
            String kind = str(entry, "kind", "text");
            String text = str(entry, "text", "");
            // Display form "§ 1.1": Minecraft's text rendering legacy-parses
            // "§1" as a color code (eating the glyph, recoloring per number),
            // while "§ 1" renders literally. The wire label stays "§1.1".
            String label = str(entry, "label", "");
            if (label.startsWith("§")) label = "§ " + label.substring(1);
            switch (kind) {
                case "heading" -> {
                    String heading = label.isEmpty() ? text : label + " " + text;
                    List<String> parts = wrap(heading, colW);
                    for (int i = 0; i < parts.size(); i++) {
                        lines.add(new Line(parts.get(i), HEADING_COLOR, i == 0 ? 0 : 0, 0));
                    }
                }
                case "text" -> addParagraphs(text, TEXT_COLOR, TEXT_INDENT, "", colW);
                case "subheading" -> {
                    String prefix = (label.isEmpty() ? num(entry, "number", 0) + ". " : label + " ");
                    int prefixW = this.font.width(prefix);
                    addParagraphs(text, TEXT_COLOR, SUB_INDENT, prefix, colW, prefixW);
                }
                case "subtext" -> {
                    int indent = SUB_INDENT + this.font.width(label.isEmpty() ? "" : label + " ");
                    addParagraphs(text, SUBTEXT_COLOR, indent, "", colW);
                }
                case "blank" -> lines.add(new Line("", TEXT_COLOR, 0, 0));
                // Legacy flat format from older servers: kind "rule" with a flat number.
                case "rule" -> {
                    String prefix = num(entry, "number", 0) + ". ";
                    addParagraphs(text, TEXT_COLOR, 0, prefix, colW, this.font.width(prefix));
                }
                default -> addParagraphs(text, TEXT_COLOR, 0, "", colW);
            }
        }
        int viewH = Math.max(20, (this.height - 38) - TOP);
        int contentH = 0;
        for (Line line : lines) contentH += LINE_H + line.gapBefore();
        maxScroll = Math.max(0, contentH - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
    }

    /**
     * Adds the paragraphs of [text] (split on '\n') as wrapped lines at
     * [indent]; the first line carries [prefix] (a § label) and wrapped
     * continuation lines align under the text after it.
     */
    private void addParagraphs(String text, int color, int indent, String prefix, int colW) {
        addParagraphs(text, color, indent, prefix, colW, this.font.width(prefix));
    }

    private void addParagraphs(String text, int color, int indent, String prefix, int colW, int prefixW) {
        String[] paragraphs = (text == null ? "" : text).split("\n", -1);
        boolean firstLine = true;
        for (String paragraph : paragraphs) {
            int avail = Math.max(10, colW - indent - (firstLine ? prefixW : prefixW));
            List<String> parts = wrap(paragraph, avail);
            for (int i = 0; i < parts.size(); i++) {
                String lineText;
                int lineIndent;
                if (firstLine && i == 0) {
                    lineText = prefix + parts.get(i);
                    lineIndent = indent;
                } else {
                    lineText = parts.get(i);
                    lineIndent = indent + prefixW;
                }
                boolean gap = firstLine && i == 0 && !lines.isEmpty();
                lines.add(new Line(lineText, color, gap ? HEADING_GAP : 0, lineIndent));
            }
            firstLine = false;
        }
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

    private void render(JsonObject data) {
        this.clearWidgets();
        this.clearIcons();
        if (data != null) {
            page = num(data, "page", page);
            totalPages = Math.max(1, num(data, "totalPages", 1));
        }
        rebuildLines(data);

        // Page selector like the leaderboard: small </> buttons, page text drawn.
        int navY = this.height - 28;
        int navW = 24;
        int navGap = 6;
        int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = addNavButton(nx, navY, navW, "<", () -> gotoPage(page - 1));
        prev.active = page > 1;
        Button next = addNavButton(nx + navW + navGap + labelW + navGap, navY, navW, ">", () -> gotoPage(page + 1));
        next.active = page < totalPages;
        addBackButton(this.height - 34);
    }

    private void gotoPage(int target) {
        int clamped = Math.max(1, Math.min(totalPages, target));
        if (clamped == page) return;
        page = clamped;
        scrollOffset = 0;
        MenuCache.fetch(SECTION, filter());
        lastData = MenuCache.get(SECTION, filter());
        render(lastData);
    }

    private Button addNavButton(int x, int y, int w, String label, Runnable press) {
        Button b = Button.builder(Component.literal(label), p -> press.run())
            .bounds(x, y, w, 20).build();
        this.addRenderableWidget(b);
        return b;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);

        JsonObject data = MenuCache.get(SECTION, filter());
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2 - 4, GRAY_COLOR);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(str(data, "error", "Fehler"), this.width - margin * 2)),
                this.width / 2, this.height / 2 - 4, RED_COLOR);
            return;
        }

        extractor.centeredText(this.font, Component.literal(page + "/" + totalPages),
            this.width / 2, this.height - 28 + 6, GRAY_COLOR);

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
                extractor.text(this.font, Component.literal(line.text()), x + line.indent(), y, line.color());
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

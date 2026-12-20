package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/** Gallery table: preview | name | give map | view large, with page navigation. */
public class MenuImageScreen extends MenuBaseScreen {
    // List geometry: rows start just below the header line and may extend
    // to 44px above the bottom edge (the page selector sits at height-28,
    // the upload "+" button occupies the bottom-right corner from
    // height-40). init() derives the server page size from these constants
    // so the server never sends more (or fewer) entries than fit.
    private static final int ROW_TOP = 44;
    private static final int ROW_STRIDE = 50;
    private static final int ROW_HEIGHT = 46;
    private static final int ROW_BOTTOM_RESERVE = 44;

    private record ImageRow(String file, String label, int mapId, boolean group,
                            String[][] parts, int patternRows, int patternCols,
                            int x, int y, int width, int height,
                            int nameX, int nameW, int giveX, int viewX, int buttonY,
                            java.util.Map<Integer, String> byNo) {}

    private int page = 0;
    private boolean uploadAllowed = true;
    private JsonObject lastData;
    private int refetchIn = 40;
    private final List<ImageRow> rows = new ArrayList<>();

    public MenuImageScreen(Screen parent) { super("Bilder", withMainParent(parent)); }

    /**
     * The gallery always needs a way back to the client main menu. Callers
     * that hand us a null parent (the upload dialog opened by command, or
     * a menu_open without a current menu screen) would otherwise leave it
     * with only the close button, because
     * {@code addBackButton} adds the back arrow only when a parent exists.
     */
    private static Screen withMainParent(Screen parent) {
        return parent != null ? parent : new MenuTabbedMainScreen(null);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.rows.clear();
        // Re-entering the screen (e.g. back from the image-upload dialog):
        // force a full re-render so the back button is re-added instead of
        // being skipped by the "same data" check in tick().
        this.lastData = null;
        // Handshake: tell the server how many rows fit this GUI size, so it
        // sends exactly that many images for this page (no scrolling needed).
        int fitRows = Math.max(1, (this.height - ROW_TOP - ROW_BOTTOM_RESERVE
                + (ROW_STRIDE - ROW_HEIGHT)) / ROW_STRIDE);
        MenuCache.pageSize(fitRows);
        MenuCache.fetch("image", String.valueOf(page));
        render(MenuCache.get("image", String.valueOf(page)));
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch("image", String.valueOf(page));
        }
        JsonObject d = MenuCache.get("image", String.valueOf(page));
        if (d != null && !d.equals(lastData)) {
            this.clearWidgets();
            this.clearIcons();
            this.rows.clear();
            render(d);
            // Only cache after a successful render, so a transient
            // failure re-renders (and re-adds the back button) next tick.
            this.lastData = d;
        }
    }

    private void render(JsonObject data) {
        try {
            renderBody(data);
        } finally {
            // Back + close must always be present, even if rendering the
            // list itself throws.
            addBackButton(this.height - 34);
        }
    }

    private void renderBody(JsonObject data) {
        if (data == null) return;
        if (data.has("error") && data.get("error").isJsonPrimitive()) return;
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);
        int uploadCount = getInt(data, "count", 0);
        int uploadLimit = getInt(data, "limit", 0);
        this.uploadAllowed = uploadLimit <= 0 || uploadCount < uploadLimit;
        JsonArray items = data.has("items") && data.get("items").isJsonArray()
                ? data.getAsJsonArray("items") : new JsonArray();

        int tableW = Math.min(420, this.width - margin * 2);
        int x = (this.width - tableW) / 2;
        int btnW = Math.min(62, Math.max(44, tableW / 6));
        int gap = 6;
        int viewX = x + tableW - btnW - 4;
        int giveX = viewX - btnW - gap;
        int nameX = x + 48;
        int nameW = Math.max(20, giveX - nameX - 8);

        Button uploadButton = VaultIcons.create(
                this.width - margin - CloseButton.SIZE,
                this.height - margin - CloseButton.SIZE,
                VaultIcons.ADD, "Bild hinzufügen",
                b -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("menu", "image");
                    o.addProperty("action", "upload");
                    MenuCache.action(o);
                });
        uploadButton.active = uploadAllowed;
        if (!uploadAllowed) {
            uploadButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                    Component.literal("Bilderlimit erreicht (" + uploadCount + "/" + uploadLimit
                            + ") – erst ein Bild löschen oder das Limit erhöhen lassen")));
        }
        this.addRenderableWidget(uploadButton);

        record Parsed(String label, String file, int mapId, boolean group, String[][] parts, int patternRows, int patternCols) {}
        List<Parsed> entries = new ArrayList<>();
        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            if (!obj.has("file") || !obj.get("file").isJsonPrimitive()) continue;
            String file = obj.get("file").getAsString();
            String label = obj.has("label") && obj.get("label").isJsonPrimitive() ? obj.get("label").getAsString() : file;
            int mapId = getInt(obj, "mapId", -1);
            boolean group = obj.has("group") && obj.get("group").isJsonPrimitive() && obj.get("group").getAsBoolean();
            List<String[]> list = new ArrayList<>();
            if (group && obj.has("parts") && obj.get("parts").isJsonArray()) {
                for (JsonElement pel : obj.getAsJsonArray("parts")) {
                    if (!pel.isJsonObject()) continue;
                    JsonObject p = pel.getAsJsonObject();
                    if (!p.has("file") || !p.get("file").isJsonPrimitive()) continue;
                    list.add(new String[]{
                            p.get("file").getAsString(),
                            String.valueOf(getInt(p, "mapId", -1)),
                            String.valueOf(getInt(p, "no", list.size() + 1))
                    });
                }
            }
            String[][] parts = list.toArray(new String[0][]);
            int pRows = group ? getInt(obj, "rows", 0) : 0;
            int pCols = group ? getInt(obj, "cols", 0) : 0;
            if (group && (pRows <= 0 || pCols <= 0)) { pRows = 1; pCols = Math.max(1, parts.length); }
            entries.add(new Parsed(label, file, mapId, group, parts, pRows, pCols));
        }

        int top = ROW_TOP;
        int bottom = this.height - ROW_BOTTOM_RESERVE;

        for (int i = 0; i < entries.size(); i++) {
            int y = top + i * ROW_STRIDE;
            if (y + ROW_HEIGHT > bottom) break;
            Parsed e = entries.get(i);
            int buttonY = y + (ROW_HEIGHT - 20) / 2;

            Button give = Button.builder(Component.literal("Erhalten"), b -> {
                JsonObject o = new JsonObject();
                o.addProperty("menu", "image");
                o.addProperty("action", "get");
                if (e.group()) {
                    JsonArray files = new JsonArray();
                    for (String[] part : e.parts()) files.add(part[0]);
                    o.add("files", files);
                } else {
                    o.addProperty("file", e.file());
                }
                MenuCache.action(o);
            }).bounds(giveX, buttonY, btnW, 20).build();
            Button view = Button.builder(Component.literal("Ansehen"), b ->
                    this.minecraft.gui.setScreen(new MenuImageViewerScreen(e.file(), e.label(), e.mapId(), e.parts(), e.patternRows(), e.patternCols(), this)))
                    .bounds(viewX, buttonY, btnW, 20).build();
            this.addRenderableWidget(give);
            this.addRenderableWidget(view);
            java.util.Map<Integer, String> rowByNo = new java.util.HashMap<>();
            for (int partIdx = 0; partIdx < e.parts().length; partIdx++) {
                String[] part = e.parts()[partIdx];
                rowByNo.put(parseInt(part.length > 2 ? part[2] : String.valueOf(partIdx + 1), partIdx + 1), part[0]);
            }
            rows.add(new ImageRow(e.file(), e.label(), e.mapId(), e.group(), e.parts(), e.patternRows(), e.patternCols(),
                    x, y, tableW, ROW_HEIGHT, nameX, nameW, giveX, viewX, buttonY, rowByNo));
            if (e.group()) {
                for (String[] part : e.parts()) MenuPreviewCache.request(this.minecraft, part[0]);
            } else {
                MenuPreviewCache.request(this.minecraft, e.file());
            }
        }

        // Page selector like PlaytimeScreen: small </> buttons with the
        // page number between them (drawn in extractRenderState).
        int navY = this.height - 28;
        int navW = 24; int navGap = 6; int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = Button.builder(Component.literal("<"), p -> changePage(-1))
                .bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal(">"), p -> changePage(1))
                .bounds(nx + navW + navGap + labelW + navGap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);
    }

    private void changePage(int delta) {
        page = Math.max(0, page + delta);
        lastData = null;
        MenuCache.fetch("image", String.valueOf(page));
        this.clearWidgets();
        this.clearIcons();
        this.rows.clear();
        render(MenuCache.get("image", String.valueOf(page)));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        // Row backgrounds go behind the buttons; previews/names don't overlap them.
        for (ImageRow row : rows) {
            e.fill(row.x(), row.y(), row.x() + row.width(), row.y() + row.height(), 0x55FFFFFF);
        }
        super.extractRenderState(e, mx, my, pt);
        for (ImageRow row : rows) {
            drawPreview(e, row);
            String suffix = "";
            if (row.group() && row.parts().length > 0) {
                int sections = Math.max(1, row.patternRows()) * Math.max(1, row.patternCols());
                suffix = " [" + row.parts().length + (sections > row.parts().length ? "/" + sections : "") + "]";
            }
            int suffixW = this.font.width(suffix);
            e.text(this.font, Component.literal(cut(row.label(), Math.max(8, row.nameW() - suffixW)) + suffix),
                    row.nameX(), row.y() + (row.height() - this.font.lineHeight) / 2, 0xFFFFFFFF);
        }
        JsonObject data = MenuCache.get("image", String.valueOf(page));
        if (data == null) {
            e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            e.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)),
                    this.width / 2, this.height / 2, 0xFFFF5555);
            return;
        }
        if (data.has("success") && data.get("success").isJsonPrimitive()) {
            e.centeredText(this.font, Component.literal(cut(data.get("success").getAsString(), this.width - 40)),
                    this.width / 2, this.height / 2, 0xFF55FF55);
        }
        int totalPages = getInt(data, "totalPages", 1);
        int count = getInt(data, "count", 0);
        int limit = getInt(data, "limit", 0);
        e.centeredText(this.font, Component.literal(count + "/" + limit + " Bilder"),
                this.width / 2, 27, 0xFFAAAAAA);
        e.centeredText(this.font, Component.literal((page + 1) + "/" + totalPages),
                this.width / 2, this.height - 28 + 6, 0xFFAAAAAA);
        if (count == 0) {
            e.centeredText(this.font, Component.literal("Noch keine Bilder hochgeladen"),
                    this.width / 2, ROW_TOP + 8, 0xFFAAAAAA);
        }
    }

    private void drawPreview(GuiGraphicsExtractor e, ImageRow row) {
        int px = row.x() + 3;
        int py = row.y() + 3;
        int size = 40;
        if (!row.group() || row.parts().length == 0) {
            Identifier texture = MenuPreviewCache.textureOf(row.file());
            if (texture != null) {
                e.blit(RenderPipelines.GUI_TEXTURED, texture, px, py, 0.0F, 0.0F, size, size, 128, 128, 128, 128);
            } else {
                e.fill(px, py, px + size, py + size, 0xFF333333);
                e.centeredText(this.font, Component.literal("?"), px + size / 2, py + (size - this.font.lineHeight) / 2, 0xFFAAAAAA);
            }
            return;
        }
        int rows = row.patternRows() > 0 ? row.patternRows() : 1;
        int cols = row.patternCols() > 0 ? row.patternCols() : row.parts().length;
        java.util.Map<Integer, String> byNo = row.byNo();
        int cell = Math.max(1, Math.min(size / cols, size / rows));
        int cellW = cell;
        int cellH = cell;
        int gridW = cellW * cols;
        int gridH = cellH * rows;
        int ox = px + (size - gridW) / 2;
        int oy = py + (size - gridH) / 2;
        e.fill(px, py, px + size, py + size, 0xFF222222);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int no = r * cols + c + 1;
                String file = byNo.get(no);
                int x = ox + c * cellW;
                int y = oy + r * cellH;
                if (file == null) {
                    e.fill(x, y, x + cellW, y + cellH, 0xFF2A2A2A);
                    continue;
                }
                Identifier texture = MenuPreviewCache.textureOf(file);
                if (texture != null) {
                    e.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0F, 0.0F, cellW, cellH, 128, 128, 128, 128);
                } else {
                    e.fill(x, y, x + cellW, y + cellH, 0xFF333333);
                }
            }
        }
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber()
                ? o.get(k).getAsInt() : d;
    }

    private String cut(String s, int mw) {
        if (this.font.width(s) <= mw) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("..."))) + "...";
    }
}

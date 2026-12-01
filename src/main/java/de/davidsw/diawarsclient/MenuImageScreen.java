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
    private record ImageRow(String label, String previewFile, int mapId, boolean group,
                            String[][] parts, int x, int y, int width, int height,
                            int nameX, int nameW, int giveX, int viewX, int buttonY) {}

    private int page = 0;
    private JsonObject lastData;
    private int refetchIn = 40;
    private final List<ImageRow> rows = new ArrayList<>();

    public MenuImageScreen(Screen parent) { super("Bilder", parent); }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.rows.clear();
        // Handshake: tell the server how many rows fit this GUI size, so it
        // sends exactly that many images for this page (no scrolling needed).
        int fitRows = Math.max(1, (this.height - 68 - 66 + 4) / 50);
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
        if (d != null && d != lastData) {
            lastData = d;
            this.clearWidgets();
            this.clearIcons();
            this.rows.clear();
            render(d);
        }
    }

    private void render(JsonObject data) {
        if (data == null) { addBackButton(this.height - 34); return; }
        if (data.has("error") && data.get("error").isJsonPrimitive()) { addBackButton(this.height - 34); return; }
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);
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

        addIconButton(Button.builder(Component.literal("Bild hochladen"), b -> {
            JsonObject o = new JsonObject();
            o.addProperty("menu", "image");
            o.addProperty("action", "upload");
            MenuCache.action(o);
        }).bounds(x, 38, Math.min(160, tableW), 20).build(), "map");

        List<String[]> entries = new ArrayList<>(); // {label, previewFile, mapId, group, parts...}
        for (JsonElement el : items) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            if (!obj.has("file") || !obj.get("file").isJsonPrimitive()) continue;
            String label = obj.get("file").getAsString();
            int mapId = getInt(obj, "mapId", -1);
            boolean group = obj.has("group") && obj.get("group").isJsonPrimitive()
                    && obj.get("group").getAsBoolean();
            String[][] parts = new String[0][];
            if (group && obj.has("parts") && obj.get("parts").isJsonArray()) {
                List<String[]> list = new ArrayList<>();
                for (JsonElement pel : obj.getAsJsonArray("parts")) {
                    if (!pel.isJsonObject()) continue;
                    JsonObject p = pel.getAsJsonObject();
                    if (!p.has("file") || !p.get("file").isJsonPrimitive()) continue;
                    list.add(new String[]{p.get("file").getAsString(),
                            String.valueOf(getInt(p, "mapId", -1))});
                }
                parts = list.toArray(new String[0][]);
            }
            String preview = parts.length > 0 ? parts[0][0] : label;
            List<String> entry = new ArrayList<>();
            entry.add(label);
            entry.add(preview);
            entry.add(String.valueOf(mapId));
            entry.add(String.valueOf(group));
            entry.add(String.valueOf(parts.length));
            for (String[] part : parts) {
                entry.add(part[0]);
                entry.add(part[1]);
            }
            entries.add(entry.toArray(new String[0]));
        }

        int top = 68;
        int bottom = this.height - 66;

        for (int i = 0; i < entries.size(); i++) {
            int y = top + i * 50;
            if (y + 46 > bottom) break;
            String[] entry = entries.get(i);
            String file = entry[0];
            String preview = entry[1];
            int parsedMapId;
            try { parsedMapId = Integer.parseInt(entry[2]); } catch (Exception e) { parsedMapId = -1; }
            final int mapId = parsedMapId;
            boolean group = Boolean.parseBoolean(entry[3]);
            int partCount;
            try { partCount = Integer.parseInt(entry[4]); } catch (Exception e) { partCount = 0; }
            String[][] parts = new String[partCount][];
            for (int p = 0; p < partCount; p++) {
                parts[p] = new String[]{entry[5 + p * 2], entry[6 + p * 2]};
            }
            int buttonY = y + (46 - 20) / 2;

            Button give = Button.builder(Component.literal("Bild holen"), b -> {
                JsonObject o = new JsonObject();
                o.addProperty("menu", "image");
                o.addProperty("action", "get");
                if (group) {
                    JsonArray files = new JsonArray();
                    for (String[] part : parts) files.add(part[0]);
                    o.add("files", files);
                } else {
                    o.addProperty("file", file);
                }
                MenuCache.action(o);
            }).bounds(giveX, buttonY, btnW, 20).build();
            Button view = Button.builder(Component.literal("Ansehen"), b ->
                    this.minecraft.gui.setScreen(new MenuImageViewerScreen(file, mapId, parts, this)))
                    .bounds(viewX, buttonY, btnW, 20).build();
            this.addRenderableWidget(give);
            this.addRenderableWidget(view);
            rows.add(new ImageRow(file, preview, mapId, group, parts,
                    x, y, tableW, 46, nameX, nameW, giveX, viewX, buttonY));
            MenuPreviewCache.request(this.minecraft, preview);
        }

        int navY = this.height - 58;
        int navW = 90; int navGap = 8; int nx = (this.width - navW * 2 - navGap) / 2;
        Button prev = Button.builder(Component.literal("◄ Zurück"), p -> changePage(-1))
                .bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal("Weiter ►"), p -> changePage(1))
                .bounds(nx + navW + navGap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);
        addBackButton(this.height - 34);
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
            Identifier texture = MenuPreviewCache.textureOf(row.previewFile());
            if (texture != null) {
                e.blit(RenderPipelines.GUI_TEXTURED, texture,
                        row.x() + 3, row.y() + 3, 0.0F, 0.0F,
                        40, 40, 128, 128, 128, 128);
            } else {
                e.fill(row.x() + 3, row.y() + 3, row.x() + 43, row.y() + 43, 0xFF333333);
                e.centeredText(this.font, Component.literal("?"), row.x() + 23, row.y() + 23, 0xFFAAAAAA);
            }
            e.text(this.font, Component.literal(cut(row.label(), row.nameW())),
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
        int totalPages = getInt(data, "totalPages", 1);
        int count = getInt(data, "count", 0);
        int limit = getInt(data, "limit", 0);
        e.centeredText(this.font, Component.literal("Seite " + (page + 1) + "/" + totalPages + " - " + count + "/" + limit + " Bilder"),
                this.width / 2, 27, 0xFFAAAAAA);
        if (count == 0) {
            e.centeredText(this.font, Component.literal("Noch keine Bilder hochgeladen"),
                    this.width / 2, 70, 0xFFAAAAAA);
        }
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

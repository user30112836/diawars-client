package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Large view of one gallery image, opened from the image table's "Ansehen" button. */
public class MenuImageViewerScreen extends MenuBaseScreen {
    private final String file;
    private final String label;
    private final int mapId;
    private final String[][] parts; // [file, mapId, no?]
    private final int patternRows;
    private final int patternCols;
    private final boolean[] selected;
    private boolean maximized;
    private EditBox countBox;
    private String countValue = "1";
    private EditBox renameBox;
    private String renameValue;
    private Button maximizeButton;
    private Button minimizeButton;
    /** Editor-mode Erhalten button (label carries the live item total). */
    private Button giveButtonEditor;

    public MenuImageViewerScreen(String file, String label, int mapId, String[][] parts, int patternRows, int patternCols, Screen parent) {
        super(label.length() > 40 ? label.substring(0, 37) + "..." : label, parent);
        this.file = file;
        this.label = label;
        this.mapId = mapId;
        this.parts = parts == null || parts.length == 0
                ? new String[][]{{file, String.valueOf(mapId), "1"}} : parts;
        this.patternRows = patternRows;
        this.patternCols = patternCols;
        int maxNo = 1;
        for (int i = 0; i < this.parts.length; i++) {
            maxNo = Math.max(maxNo, parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1));
        }
        this.selected = new boolean[maxNo + 1]; // indexed by part number, not array position
        java.util.Arrays.fill(this.selected, true);
        this.renameValue = this.label;
    }

    /** Backwards-compatible ctor used by older call sites. */
    public MenuImageViewerScreen(String file, int mapId, String[][] parts, Screen parent) {
        this(file, file, mapId, parts, 0, 0, parent);
    }

    @Override
    protected void init() {
        this.clearWidgets();
        this.clearIcons();
        this.giveButtonEditor = null;
        // Full-resolution images use the same disk cache as the maps/admin viewer.
        if (this.minecraft != null) {
            for (String[] part : this.parts) {
                int pid = parseInt(part.length > 1 ? part[1] : "-1", -1);
                if (pid >= 0) ImageDownloader.ensureMap(this.minecraft, pid);
                MenuPreviewCache.request(this.minecraft, part[0]);
            }
        }

        int fieldW = 60;
        int buttonW = 94;
        int center = this.width / 2;
        int controlsX = center - (fieldW + 8 + buttonW) / 2;
        int controlsY = this.height - (this.parts.length > 1 ? 92 : 86);

        boolean editor = this.maximized && this.parts.length > 1;
        if (editor) {
            // Full-screen selection editor (see createEditorBar): large
            // clickable pattern cells; receiving happens here. The normal
            // split view below is view-only apart from renaming, so there
            // is no numbered button strip (the old one capped at 16 parts
            // and collided with these controls on larger splits).
            this.createEditorBar();
        } else if (!this.maximized) {
            if (this.parts.length == 1) {
                this.countBox = this.makeCountBox(controlsX, controlsY, fieldW);
                this.addRenderableWidget(this.countBox);
            } else {
                this.countBox = null;
            }
            int renameY = this.height - (this.parts.length > 1 ? 66 : 60);
            int renameW = Math.min(180, this.width - 200);
            int renameX = center - (renameW + 8 + 90) / 2;
            this.renameBox = new EditBox(this.font, renameX, renameY, renameW, 20, Component.literal(""));
            this.renameBox.setMaxLength(32);
            this.renameBox.setValue(this.renameValue == null ? this.label : this.renameValue);
            this.renameBox.setResponder(v -> this.renameValue = v);
            this.addRenderableWidget(this.renameBox);
            this.addRenderableWidget(Button.builder(Component.literal("Umbenennen"), b -> rename())
                    .bounds(renameX + renameW + 8, renameY, 90, 20).build());

            if (this.parts.length == 1) {
                java.util.List<String[]> chosen = new java.util.ArrayList<>();
                for (int i = 0; i < this.parts.length; i++) {
                    int no = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
                    if (no >= this.selected.length || this.selected[no]) chosen.add(this.parts[i]);
                }
                final String[][] chosenParts = chosen.toArray(new String[0][]);
                this.addRenderableWidget(Button.builder(Component.literal("Erhalten"), b ->
                        giveFiles(chosenParts))
                        .bounds(controlsX + fieldW + 8, controlsY, buttonW, 20).build());
            }
        } else {
            this.countBox = null;
            this.renameBox = null;
        }
        if (!this.maximized) { addBackButton(this.height - 34); } else { addCloseButton(); }
        int iconSize = 24;
        int maxX = Math.max(0, this.width - iconSize - 10);
        int maxY = Math.max(0, this.height - iconSize - 10);
        this.maximizeButton = null;
        this.minimizeButton = null;
        if (this.maximized) {
            this.minimizeButton = Button.builder(Component.literal(""), b -> toggleMaximized())
                    .bounds(maxX, maxY, iconSize, iconSize).build();
            this.addRenderableWidget(this.minimizeButton);
        } else {
            this.maximizeButton = Button.builder(Component.literal(""), b -> toggleMaximized())
                    .bounds(maxX, maxY, iconSize, iconSize).build();
            this.addRenderableWidget(this.maximizeButton);
        }
    }

    /** Shared Anzahl field (normal single view + selection editor bar). */
    private EditBox makeCountBox(int x, int y, int w) {
        EditBox box = new EditBox(this.font, x, y, w, 20, Component.literal(""));
        box.setMaxLength(2);
        box.setValue(this.countValue);
        box.setResponder(value -> {
            StringBuilder digits = new StringBuilder();
            for (char c : value.toCharArray()) {
                if (Character.isDigit(c) && digits.length() < 2) digits.append(c);
            }
            String clean;
            if (digits.length() == 0) {
                clean = ""; // allow clearing the field while editing
            } else {
                int amount = Integer.parseInt(digits.toString());
                clean = String.valueOf(Math.max(1, Math.min(64, amount)));
            }
            this.countValue = clean;
            if (!clean.equals(value)) box.setValue(clean);
            this.updateEditorGiveLabel();
        });
        return box;
    }

    private int currentCount() {
        int count = 1;
        try { count = Integer.parseInt(this.countValue); } catch (Exception ignored) { }
        return Math.max(1, Math.min(64, count));
    }

    private int selectedPartCount() {
        int n = 0;
        for (int i = 0; i < this.parts.length; i++) {
            int no = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
            if (no >= this.selected.length || this.selected[no]) n++;
        }
        return n;
    }

    private String editorGiveLabel() {
        return "Erhalten (" + (this.selectedPartCount() * this.currentCount()) + ")";
    }

    private void updateEditorGiveLabel() {
        if (this.giveButtonEditor != null) {
            this.giveButtonEditor.setMessage(Component.literal(this.editorGiveLabel()));
        }
    }

    /** Editor bottom bar: Abbrechen | Alle | Keine | Umkehren | Anzahl | Erhalten (total). */
    private void createEditorBar() {
        int barY = this.height - 34;
        // Reserve the minimize icon in the bottom-right corner.
        int avail = Math.max(60, this.width - 44 - 20);
        int[] widths = UiFit.fit(new int[]{84, 60, 60, 90, 60, 120}, 6, avail, 30, 2);
        int gap = widths[6];
        int x = 20;
        Button abbrechen = Button.builder(Component.literal("Abbrechen"), b -> this.toggleMaximized())
                .bounds(x, barY, widths[0], 20).build();
        x += widths[0] + gap;
        Button alle = Button.builder(Component.literal("Alle"), b -> this.bulkSelect(1))
                .bounds(x, barY, widths[1], 20).build();
        x += widths[1] + gap;
        Button keine = Button.builder(Component.literal("Keine"), b -> this.bulkSelect(0))
                .bounds(x, barY, widths[2], 20).build();
        x += widths[2] + gap;
        Button umkehren = Button.builder(Component.literal("Umkehren"), b -> this.bulkSelect(2))
                .bounds(x, barY, widths[3], 20).build();
        x += widths[3] + gap;
        this.countBox = this.makeCountBox(x, barY, widths[4]);
        this.countBox.setTooltip(Tooltip.create(Component.literal("Anzahl (1-64)")));
        x += widths[4] + gap;
        this.giveButtonEditor = Button.builder(Component.literal(this.editorGiveLabel()),
                b -> this.giveSelectedParts()).bounds(x, barY, widths[5], 20).build();
        this.addRenderableWidget(abbrechen);
        this.addRenderableWidget(alle);
        this.addRenderableWidget(keine);
        this.addRenderableWidget(umkehren);
        this.addRenderableWidget(this.countBox);
        this.addRenderableWidget(this.giveButtonEditor);
    }

    /** Editor bulk actions: 1 = all, 0 = none, 2 = invert (existing parts only). */
    private void bulkSelect(int mode) {
        if (!this.maximized) {
            return;
        }
        for (int i = 0; i < this.parts.length; i++) {
            int no = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
            if (no < this.selected.length) {
                this.selected[no] = mode == 1 || (mode == 2 && !this.selected[no]);
            }
        }
        this.updateEditorGiveLabel();
    }

    /** Editor receive: the currently selected parts, Anzahl times each. */
    private void giveSelectedParts() {
        java.util.List<String[]> chosen = new java.util.ArrayList<>();
        for (int i = 0; i < this.parts.length; i++) {
            int no = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
            if (no >= this.selected.length || this.selected[no]) chosen.add(this.parts[i]);
        }
        this.giveFiles(chosen.toArray(new String[0][]));
    }

    /** Shared pattern layout: {cell, ox, oy, rows, cols} for a given area. */
    private int[] patternGeometry(int areaTop, int maxW, int maxH) {
        int rows = this.patternRows > 0 ? this.patternRows : 1;
        int cols = this.patternCols > 0 ? this.patternCols : this.parts.length;
        int cell = Math.max(1, Math.min(maxW / cols, maxH / rows));
        int ox = (this.width - cell * cols) / 2;
        int oy = areaTop + (maxH - cell * rows) / 2;
        return new int[]{cell, ox, oy, rows, cols};
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClicked) {
        if (this.maximized && this.parts.length > 1 && event.button() == 0) {
            // Editor: clicking a pattern cell toggles that part. Uses the
            // same geometry as rendering (full width, above the bottom bar).
            int[] g = this.patternGeometry(0, Math.max(1, this.width), Math.max(1, this.height - 48));
            int cell = g[0];
            int ox = g[1];
            int oy = g[2];
            double ex = event.x();
            double ey = event.y();
            if (cell > 0 && ex >= ox && ey >= oy) {
                int col = (int) ((ex - ox) / cell);
                int row = (int) ((ey - oy) / cell);
                if (col >= 0 && col < g[4] && row >= 0 && row < g[3]) {
                    int no = row * g[4] + col + 1;
                    if (no < this.selected.length && this.partExists(no)) {
                        this.selected[no] = !this.selected[no];
                        this.updateEditorGiveLabel();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(event, doubleClicked);
    }

    private boolean partExists(int no) {
        for (int i = 0; i < this.parts.length; i++) {
            int partNo = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
            if (partNo == no) {
                return true;
            }
        }
        return false;
    }

    private void toggleMaximized() {
        this.maximized = !this.maximized;
        this.init();
    }

    private void rename() {
        String name = this.renameBox == null ? "" : this.renameBox.getValue().trim();
        if (name.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("menu", "image");
        o.addProperty("action", "rename");
        o.addProperty("name", name);
        JsonArray files = new JsonArray();
        for (String[] part : this.parts) files.add(part[0]);
        o.add("files", files);
        o.addProperty("page", "0");
        MenuCache.action(o);
        // Optimistic: go back to gallery so refresh picks it up.
        if (this.minecraft != null) this.minecraft.gui.setScreen(this.parent);
    }

    private void giveFiles(String[][] files) {
        if (files.length == 0) return;
        int count = 1;
        try { count = Integer.parseInt(this.countValue); } catch (Exception ignored) { }
        count = Math.max(1, Math.min(64, count));
        JsonObject o = new JsonObject();
        o.addProperty("menu", "image");
        o.addProperty("action", "get");
        o.addProperty("count", count);
        JsonArray array = new JsonArray();
        for (String[] part : files) array.add(part[0]);
        o.add("files", array);
        MenuCache.action(o);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        // Draw the image first so the widgets (including the overlay toggle)
        // stay on top even when the image fills the whole screen.
        int areaTop = this.maximized ? 0 : 32;
        boolean editor = this.maximized && this.parts.length > 1;
        int areaBottom = this.maximized
                ? (editor ? this.height - 48 : this.height)
                : this.height - (this.parts.length > 1 ? 92 : 132);
        int maxW = this.maximized ? Math.max(1, this.width) : Math.max(64, this.width - 40);
        int maxH = this.maximized ? Math.max(1, this.height) : Math.max(48, areaBottom - areaTop);

        if (this.parts.length > 1) {
            renderPattern(e, areaTop, maxW, maxH, mx, my);
        } else {
            renderSingle(e, this.parts[0], areaTop, maxW, maxH);
        }
        // One identical rendering path for both states: image first, then normal
        // widget rendering, then the icon. This keeps Button chrome, hover,
        // active state and layering exactly the same; only the icon differs.
        super.extractRenderState(e, mx, my, pt);
        Button toggle = this.maximized ? this.minimizeButton : this.maximizeButton;
        if (toggle != null) {
            Identifier icon = this.maximized ? MenuViewerIcons.minimize() : MenuViewerIcons.maximize();
            e.blit(RenderPipelines.GUI_TEXTURED, icon,
                    toggle.getX() + 4, toggle.getY() + 4,
                    0.0F, 0.0F, 16, 16, 32, 32, 32, 32);
        }
        if (!this.maximized && this.countBox != null) e.centeredText(this.font, Component.literal("Anzahl (1-64)"),
                this.width / 2, this.height - 98, 0xFFAAAAAA);
    }

    private void renderSingle(GuiGraphicsExtractor e, String[] part, int areaTop, int maxW, int maxH) {
        int pid = parseInt(part.length > 1 ? part[1] : "-1", -1);
        Identifier texture = pid >= 0 ? ImageDownloader.getTexture(pid) : null;
        int texW = 128;
        int texH = 128;
        if (texture == null) {
            texture = MenuPreviewCache.textureOf(part[0]);
        } else {
            int[] size = ImageDownloader.textureSize(pid);
            if (size != null) {
                texW = Math.max(1, size[0]);
                texH = Math.max(1, size[1]);
            }
        }
        if (texture == null) {
            e.centeredText(this.font, Component.literal("Bild wird geladen ..."),
                    this.width / 2, areaTop + maxH / 2, 0xFFAAAAAA);
            return;
        }
        double scale = Math.min((double) maxW / texW, (double) maxH / texH);
        int w = Math.max(1, (int) (texW * scale));
        int h = Math.max(1, (int) (texH * scale));
        int x = (this.width - w) / 2;
        int y = areaTop + (maxH - h) / 2;
        e.fill(x - 2, y - 2, x + w + 2, y + h + 2, 0xFF1E1E1E);
        e.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0F, 0.0F, w, h, texW, texH, texW, texH);
    }

    private void renderPattern(GuiGraphicsExtractor e, int areaTop, int maxW, int maxH, int mx, int my) {
        int[] g = this.patternGeometry(areaTop, maxW, maxH);
        int cell = g[0];
        int ox = g[1];
        int oy = g[2];
        int rows = g[3];
        int cols = g[4];
        int gridW = cell * cols;
        int gridH = cell * rows;
        java.util.Map<Integer, String[]> byNo = new java.util.HashMap<>();
        for (int i = 0; i < this.parts.length; i++) {
            int no = parseInt(this.parts[i].length > 2 ? this.parts[i][2] : String.valueOf(i + 1), i + 1);
            byNo.put(no, this.parts[i]);
        }
        e.fill(ox - 2, oy - 2, ox + gridW + 2, oy + gridH + 2, 0xFF1E1E1E);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int no = r * cols + c + 1;
                String[] part = byNo.get(no);
                int x = ox + c * cell;
                int y = oy + r * cell;
                if (part == null) {
                    e.fill(x + 1, y + 1, x + cell - 1, y + cell - 1, 0xFF2A2A2A);
                    continue;
                }
                int pid = parseInt(part.length > 1 ? part[1] : "-1", -1);
                Identifier texture = pid >= 0 ? ImageDownloader.getTexture(pid) : null;
                int texW = 128;
                int texH = 128;
                if (texture == null) {
                    texture = MenuPreviewCache.textureOf(part[0]);
                } else {
                    int[] size = ImageDownloader.textureSize(pid);
                    if (size != null) { texW = Math.max(1, size[0]); texH = Math.max(1, size[1]); }
                }
                if (texture != null) {
                    e.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, 0.0F, 0.0F, cell, cell, texW, texH, texW, texH);
                } else {
                    e.fill(x + 1, y + 1, x + cell - 1, y + cell - 1, 0xFF333333);
                }
                boolean isSelected = no < this.selected.length && this.selected[no];
                if (!isSelected) {
                    e.fill(x + 1, y + 1, x + cell - 1, y + cell - 1, 0x99000000);
                    if (cell >= 12) e.centeredText(this.font, Component.literal("×"), x + cell / 2, y + (cell - this.font.lineHeight) / 2, 0xFFFFFFFF);
                }
                if (this.maximized && mx >= x && mx < x + cell && my >= y && my < y + cell) {
                    e.outline(x, y, cell, cell, 0xFFFFFFFF);
                }
            }
        }
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }


}

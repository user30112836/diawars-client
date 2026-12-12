package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;import javax.imageio.ImageIO;

/**
 * Second upload step: shows the image and lets the player pick the area to
 * upload. Drag inside the preview to move the selection, use the mouse wheel
 * over the preview to change its size. The selection may grow to the whole
 * square canvas ("Ganzes Bild"), so the entire image fits without cutting
 * anything off; pixels outside the image become transparent.
 * The "Aufteilen" toggle switches the selection into a rows×cols rectangle
 * of square cells (free shape, e.g. 2×3 or 5×1, via the "Zeilen"/"Spalten"
 * steppers; the wheel then changes the cell size) — every cell uploads as
 * its own square image named {@code base (k)}, one by one, after the server
 * pre-checks every name. Confirming crops the area and queues the upload
 * at full resolution (see {@link ImageUploader}).
 */
public class ImageCropScreen extends Screen {
    private static final Identifier PREVIEW_ID =
            Identifier.fromNamespaceAndPath("diawars-client", "crop_preview");
    private static final int MIN_SIZE = 8;

    private final File sourceFile;
    private final String uploadName;
    /** Menu to return to after upload, when opened via the client mod menu. */
    private final Screen menuParent;

    /** True after Hochladen; progress renders inside this dialog. */
    private boolean uploadActive;
    private boolean uploadDone;
    private boolean wasBusy;
    private long uploadStartedAt;
    private String uploadError;
    private Button backToMenuButton;
    private Button newUploadButton;
    private Button retryButton;
    private Button cancelButton;
    private Button retryLoadButton;
    /** Picker instance to return to (preserves its folder/path/name state). */
    private ImageUploadScreen uploadScreen;
    /** Split mode: the selection yields a rows×cols grid of images. */
    private boolean splitUploads;
    /** Split popover state: open flag + pending (unapplied) panel values. */
    private boolean splitPanelOpen;
    private int panelPreset;
    private int panelRows = 2;
    private int panelCols = 2;
    private int panelCell;
    /** Panel geometry, laid out in init(). */
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    /** Gallery slot accounting for the split warning, -1 = unknown. */
    private int slotCount = -1;
    private int slotLimit;
    private JsonObject lastSlotData;
    /** Grid shape, 1..{@link ImageUploader#MAX_GRID} per direction. */
    private int gridRows = 2;
    private int gridCols = 2;

    private DynamicTexture previewTexture;
    private int imageWidth;
    private int imageHeight;
    private int canvasSide;
    private String loadError;
    /** True while the preview decodes on the prepare thread. */
    private boolean loadingPreview;
    /** Set when the screen is removed; late load results are discarded. */
    private boolean screenRemoved;

    private int selX;
    private int selY;
    private int selW;
    private int selH;
    /** Split mode: side of every square cell (selW = cellSize·cols etc.). */
    private int cellSize;
    private boolean dragging;
    /** Corner being resized while dragging: 0 none/move, 1 TL, 2 TR, 3 BL, 4 BR. */
    private int dragCorner;
    /** Grab-point state for corner drags (projection, see resizeFromCorner). */
    private double dragStartX;
    private double dragStartY;
    private int dragStartSelW;
    private int dragStartCell;
    private int dragAnchorX;
    private int dragAnchorY;
    private double grabDX;
    private double grabDY;
    /** Snap guide lines (canvas coords of the target hit), drawn briefly. */
    private Integer snapGuideX;
    private Integer snapGuideY;
    private long snapGuideUntil;

    private Button confirmButton;
    private Button snapToggleButton;
    /** Snapping master switch (bottom-row toggle, default on, per screen). */
    private boolean snappingEnabled = true;
    private Button splitButton;
    private Button panelPresetOffButton;
    private Button panelPreset2Button;
    private Button panelPreset3Button;
    private Button panelRowsMinusButton;
    private Button panelRowsValueButton;
    private Button panelRowsPlusButton;
    private Button panelColsMinusButton;
    private Button panelColsValueButton;
    private Button panelColsPlusButton;
    private Button panelCellMinusButton;
    private Button panelCellValueButton;
    private Button panelCellPlusButton;
    private StringWidget panelInfo;
    private Button panelCancelButton;
    private Button panelApplyButton;
    private StringWidget infoLine;
    private String lastInfo = "";

    public ImageCropScreen(File sourceFile, String uploadName) {
        this(sourceFile, uploadName, null);
    }

    public ImageCropScreen(File sourceFile, String uploadName, Screen menuParent) {
        super(Component.literal("Bild zuschneiden · 2/2"));
        this.sourceFile = sourceFile;
        this.uploadName = uploadName;
        this.menuParent = menuParent;
    }

    /** Sets the picker instance to return to (keeps its state); see picker. */
    public void setUploadScreen(ImageUploadScreen uploadScreen) {
        this.uploadScreen = uploadScreen;
    }

    @Override
    protected void init() {
        if (this.previewTexture == null && this.loadError == null && !this.loadingPreview) {
            this.startLoading();
        }
        String savedInfo = this.lastInfo;
        this.clearWidgets();

        // Scale the button rows down on narrow GUI widths (see UiFit):
        // 4:3/5:4 screens or large GUI scale make the GUI much narrower than
        // the 16:9 layout the fixed rows were designed for.
        int[] bottom = UiFit.fit(new int[]{110, 110}, 8, Math.max(1, this.width - 20), 30, 2);
        int[] split = UiFit.fit(new int[]{118}, 8, Math.max(1, this.width - 20), 30, 2);

        // The one line under the preview: selection measurements (or, during
        // an upload, the progress). The file name sits at the top instead.
        this.infoLine = new StringWidget(20, this.height - 80, this.width - 40, 12,
                Component.literal(savedInfo), this.font);
        this.addRenderableWidget(this.infoLine);

        // Split control lives in the popover panel (see createSplitPanelWidgets);
        // this bottom-row button only opens/closes it and shows the live grid.
        this.splitButton = Button.builder(Component.literal(splitToggleLabel()),
                button -> this.onSplitButton()).bounds(20, this.height - 60, split[0], 20).build();
        this.splitButton.setTooltip(Tooltip.create(Component.literal(
                "Aufteilung einrichten")));
        this.addRenderableWidget(this.splitButton);
        this.createSplitPanelWidgets();

        // Bottom row: "Einrasten" toggle · "Hochladen", centred as a pair.
        // Resizing is done by dragging corners / mouse wheel / −/+ keys, and
        // back navigation is the top-left back icon (plus ESC). The whole
        // frame is reached by dragging/snapping to the edges (split presets
        // select it directly).
        int buttonWidth = bottom[0];
        int gap = bottom[2];
        int rowWidth = bottom[0] + bottom[1] + gap;
        int buttonX = (this.width - rowWidth) / 2;
        int buttonY = this.height - 30;
        this.snapToggleButton = Button.builder(Component.literal(snapToggleLabel()),
                button -> {
                    this.snappingEnabled = !this.snappingEnabled;
                    this.snapGuideX = null;
                    this.snapGuideY = null;
                    button.setMessage(Component.literal(snapToggleLabel()));
                })
                .bounds(buttonX, buttonY, buttonWidth, 20).build();
        this.snapToggleButton.setTooltip(Tooltip.create(
                Component.literal("Beim Ziehen an Kanten/Mitten einrasten")));
        this.addRenderableWidget(this.snapToggleButton);
        this.confirmButton = Button.builder(Component.literal("Hochladen"),
                button -> this.onConfirm())
                .bounds(buttonX + buttonWidth + gap, buttonY, bottom[1], 20).build();
        this.confirmButton.setTooltip(Tooltip.create(
                Component.literal("Upload starten")));
        this.addRenderableWidget(this.confirmButton);

        // Back (upper-left) returns to the picker step; close (upper-right)
        // closes the whole dialog to the game. See CloseButton.
        this.addRenderableWidget(CloseButton.createBack(b -> this.backToUpload()));
        this.addRenderableWidget(CloseButton.create(b -> this.closeDialog()));

        // Slot accounting for the split warning: refresh the cached gallery
        // section (the server pre-check stays authoritative).
        if (MenuCache.get("image", "0") == null) {
            MenuCache.fetch("image", "0");
        }

        // Load-error retry, shown centered under the error text while broken.
        int retryLoadW = Math.min(110, Math.max(60, this.width - 20));
        this.retryLoadButton = Button.builder(Component.literal("Erneut laden"),
                button -> {
                    this.loadError = null;
                    this.lastInfo = "";
                    this.startLoading();
                })
                .bounds((this.width - retryLoadW) / 2, this.height / 2 + 16, retryLoadW, 20).build();
        this.retryLoadButton.visible = false;
        this.addRenderableWidget(this.retryLoadButton);

        // Upload-finished actions, shown inside the still-open dialog: a
        // centered pair (retry / new upload) next to the back-to-list button.
        int[] pair = UiFit.fit(new int[]{130, 110}, 8, Math.max(1, this.width - 20), 30, 4);
        int pairX = (this.width - (pair[0] + pair[1] + pair[2])) / 2;
        this.backToMenuButton = Button.builder(Component.literal("Zur Bildliste"),
                button -> this.openParentMenu())
                .bounds(pairX, buttonY, pair[0], 20).build();
        this.backToMenuButton.visible = false;
        this.addRenderableWidget(this.backToMenuButton);
        this.newUploadButton = Button.builder(Component.literal("Weiteres Bild"),
                button -> this.openNewUpload())
                .bounds(pairX + pair[0] + pair[2], buttonY, pair[1], 20).build();
        this.newUploadButton.visible = false;
        this.addRenderableWidget(this.newUploadButton);
        this.retryButton = Button.builder(Component.literal("Erneut versuchen"),
                button -> this.onRetry())
                .bounds(pairX + pair[0] + pair[2], buttonY, pair[1], 20).build();
        this.retryButton.setTooltip(Tooltip.create(
                Component.literal("Gleiche Auswahl erneut senden")));
        this.retryButton.visible = false;
        this.addRenderableWidget(this.retryButton);
        this.cancelButton = Button.builder(Component.literal("Abbrechen"),
                button -> this.onCancelUpload())
                .bounds(pairX, buttonY, pair[0], 20).build();
        this.cancelButton.visible = false;
        this.addRenderableWidget(this.cancelButton);
    }

    /**
     * Cuts a hint/info text with "…" so it cannot render past the right
     * edge on narrow GUI widths (StringWidget does not clip by itself).
     */
    private MutableComponent clippedText(String text) {
        int maxWidth = this.width - 40;
        if (this.font.width(text) <= maxWidth) {
            return Component.literal(text);
        }
        int usable = Math.max(10, maxWidth - this.font.width("…"));
        return Component.literal(this.font.plainSubstrByWidth(text, usable) + "…");
    }

    /** Dashed rectangle outline (split frame), distinct from the solid selection. */
    private void drawDashedOutline(GuiGraphicsExtractor extractor, int x0, int y0, int x1, int y1, int color) {
        int dash = 6;
        int gap = 4;
        for (int x = x0; x < x1; x += dash + gap) {
            int xe = Math.min(x1, x + dash);
            extractor.fill(x, y0, xe, y0 + 1, color);
            extractor.fill(x, y1 - 1, xe, y1, color);
        }
        for (int y = y0; y < y1; y += dash + gap) {
            int ye = Math.min(y1, y + dash);
            extractor.fill(x0, y, x0 + 1, ye, color);
            extractor.fill(x1 - 1, y, x1, ye, color);
        }
    }

    /** Draws an 8px checkerboard (transparency cue) clipped to the rect. */
    private void fillChecker(GuiGraphicsExtractor extractor, int x0, int y0, int x1, int y1) {
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        int cell = 8;
        int row = 0;
        for (int y = y0; y < y1; y += cell, row++) {
            int col = 0;
            for (int x = x0; x < x1; x += cell, col++) {
                int color = (row + col) % 2 == 0 ? 0xFF2E2E2E : 0xFF1E1E1E;
                extractor.fill(x, y, Math.min(x1, x + cell), Math.min(y1, y + cell), color);
            }
        }
    }

    /**
     * Corner under the cursor in screen coords: 0 none, 1 TL, 2 TR, 3 BL, 4 BR.
     * Hit radius follows the drawn handle (a few px), a bit generous.
     */
    private int dragCornerAt(double mouseX, double mouseY) {
        if (this.previewTexture == null) {
            return 0;
        }
        int drawX = this.previewX();
        int drawY = this.previewY();
        double scale = this.previewScale();
        double off = this.originOff();
        int sx0 = drawX + (int) Math.round((this.selX + off) * scale);
        int sy0 = drawY + (int) Math.round((this.selY + off) * scale);
        int sx1 = drawX + (int) Math.round((this.selX + this.selW + off) * scale);
        int sy1 = drawY + (int) Math.round((this.selY + this.selH + off) * scale);
        int[][] corners = {{sx0, sy0}, {sx1, sy0}, {sx0, sy1}, {sx1, sy1}};
        for (int i = 0; i < corners.length; i++) {
            if (Math.abs(mouseX - corners[i][0]) <= 9 && Math.abs(mouseY - corners[i][1]) <= 9) {
                return i + 1;
            }
        }
        return 0;
    }

    /**
     * Resizes by dragging a corner; the opposite corner anchors. The new
     * size comes from the grab-point movement projected onto the drag
     * direction (both axes averaged), NOT from the mouse distance to the
     * anchor: with distance/max() a full-size selection (mouse still near
     * one edge) or a mostly single-axis drag would not shrink at all, and
     * only the −/+ buttons could resize it back down.
     */
    private void resizeFromCorner(int corner, double canvasX, double canvasY) {
        boolean right = corner == 2 || corner == 4;
        boolean bottom = corner == 3 || corner == 4;
        double growX = right ? canvasX - this.dragStartX : this.dragStartX - canvasX;
        double growY = bottom ? canvasY - this.dragStartY : this.dragStartY - canvasY;
        if (this.splitUploads) {
            double cellDelta = (growX / Math.max(1, this.gridCols)
                    + growY / Math.max(1, this.gridRows)) / 2.0;
            int rawCell = clamp(this.dragStartCell + (int) Math.round(cellDelta),
                    this.minCellSide(), this.maxCellSide());
            // Snap: cell sizes that put the dragged edge exactly on a target
            // (image edge, frame edge/centre, cell line) within ~7 screen px.
            // A target hit wins over the 8px rounding below.
            double threshold = this.snapThresholdCanvas();
            this.snapGuideX = null;
            this.snapGuideY = null;
            double bestCell = rawCell;
            boolean found = false;
            double bestDiff = Double.MAX_VALUE;
            int bestTarget = 0;
            boolean bestIsX = true;
            for (int target : this.snapTargetsX()) {
                double candidate = right
                        ? (target - this.dragAnchorX) / (double) Math.max(1, this.gridCols)
                        : (this.dragAnchorX - target) / (double) Math.max(1, this.gridCols);
                double diff = Math.abs(candidate - rawCell);
                if (candidate >= this.minCellSide() && candidate <= this.maxCellSide()
                        && threshold > 0 && diff <= threshold / Math.max(1, this.gridCols) && diff < bestDiff) {
                    bestDiff = diff;
                    bestCell = candidate;
                    bestTarget = target;
                    bestIsX = true;
                    found = true;
                }
            }
            for (int target : this.snapTargetsY()) {
                double candidate = bottom
                        ? (target - this.dragAnchorY) / (double) Math.max(1, this.gridRows)
                        : (this.dragAnchorY - target) / (double) Math.max(1, this.gridRows);
                double diff = Math.abs(candidate - rawCell);
                if (candidate >= this.minCellSide() && candidate <= this.maxCellSide()
                        && threshold > 0 && diff <= threshold / Math.max(1, this.gridRows) && diff < bestDiff) {
                    bestDiff = diff;
                    bestCell = candidate;
                    bestTarget = target;
                    bestIsX = false;
                    found = true;
                }
            }
            if (found) {
                this.cellSize = clamp((int) Math.round(bestCell), this.minCellSide(), this.maxCellSide());
                if (bestIsX) {
                    this.snapGuideX = bestTarget;
                } else {
                    this.snapGuideY = bestTarget;
                }
                this.snapGuideUntil = System.currentTimeMillis() + 180;
            } else {
                this.cellSize = rawCell >= this.maxCellSide()
                        ? this.maxCellSide()
                        : clamp(Math.round(rawCell / 8.0f) * 8, this.minCellSide(), this.maxCellSide());
            }
            this.selW = this.cellSize * this.gridCols;
            this.selH = this.cellSize * this.gridRows;
        } else {
            int delta = (int) Math.round((growX + growY) / 2.0);
            int size = clamp(this.dragStartSelW + delta, MIN_SIZE, this.canvasSide);
            size = this.snapCornerSize(size, right, bottom);
            this.selW = size;
            this.selH = size;
        }
        this.selX = right ? this.dragAnchorX : this.dragAnchorX - this.selW;
        this.selY = bottom ? this.dragAnchorY : this.dragAnchorY - this.selH;
        this.clampSelectionPos();
    }

    // ---- snapping (mouse move + corner resize) ----

    /** Snap radius in canvas pixels: ~7px on screen at the current zoom. */
    private double snapThresholdCanvas() {
        if (!this.snappingEnabled) {
            return 0;
        }
        double scale = this.previewScale();
        return scale > 0 ? 7.0 / scale : 0;
    }

    /** Sensible X coordinates (canvas space) selection points snap to. */
    private List<Integer> snapTargetsX() {
        List<Integer> targets = new ArrayList<>();
        targets.add(0);
        targets.add(this.canvasSide);
        targets.add(this.canvasSide / 2);
        targets.add(this.imageOffsetX());
        targets.add(this.imageOffsetX() + this.imageWidth);
        if (this.splitUploads) {
            targets.add(this.frameX0());
            targets.add(this.frameX0() + this.frameW() / 2);
            targets.add(this.frameX0() + this.frameW());
            for (int i = 1; i < this.gridCols; i++) {
                targets.add(this.frameX0() + i * this.cellSize);
            }
        }
        return targets;
    }

    /** Sensible Y coordinates (canvas space) selection points snap to. */
    private List<Integer> snapTargetsY() {
        List<Integer> targets = new ArrayList<>();
        targets.add(0);
        targets.add(this.canvasSide);
        targets.add(this.canvasSide / 2);
        targets.add(this.imageOffsetY());
        targets.add(this.imageOffsetY() + this.imageHeight);
        if (this.splitUploads) {
            targets.add(this.frameY0());
            targets.add(this.frameY0() + this.frameH() / 2);
            targets.add(this.frameY0() + this.frameH());
            for (int i = 1; i < this.gridRows; i++) {
                targets.add(this.frameY0() + i * this.cellSize);
            }
        }
        return targets;
    }

    /**
     * Snaps the moved selection: its left/centre/right (resp. top/centre/
     * bottom) point closest to a target within ~7 screen px wins; edges win
     * ties over centres. (Keyboard uses crossing-snap, see snapKeyboardMove.)
     */
    private void snapMovedSelection() {
        double threshold = this.snapThresholdCanvas();
        this.snapGuideX = null;
        this.snapGuideY = null;
        if (threshold <= 0 || this.canvasSide <= 0) {
            return;
        }
        int bestDelta = 0;
        boolean found = false;
        int bestTarget = 0;
        int[] pointsX = {this.selX, this.selX + this.selW / 2, this.selX + this.selW};
        for (int point : pointsX) {
            for (int target : this.snapTargetsX()) {
                int delta = target - point;
                if (Math.abs(delta) <= threshold && (!found || Math.abs(delta) < Math.abs(bestDelta))) {
                    bestDelta = delta;
                    bestTarget = target;
                    found = true;
                }
            }
        }
        if (found) {
            this.selX += bestDelta;
            this.snapGuideX = bestTarget;
            this.snapGuideUntil = System.currentTimeMillis() + 180;
        }
        bestDelta = 0;
        found = false;
        int[] pointsY = {this.selY, this.selY + this.selH / 2, this.selY + this.selH};
        for (int point : pointsY) {
            for (int target : this.snapTargetsY()) {
                int delta = target - point;
                if (Math.abs(delta) <= threshold && (!found || Math.abs(delta) < Math.abs(bestDelta))) {
                    bestDelta = delta;
                    bestTarget = target;
                    found = true;
                }
            }
        }
        if (found) {
            this.selY += bestDelta;
            this.snapGuideY = bestTarget;
            this.snapGuideUntil = System.currentTimeMillis() + 180;
        }
    }

    /** Snaps a corner-dragged size so the dragged corner lands on a target. */
    private int snapCornerSize(int size, boolean right, boolean bottom) {
        double threshold = this.snapThresholdCanvas();
        this.snapGuideX = null;
        this.snapGuideY = null;
        if (threshold <= 0) {
            return size;
        }
        int best = size;
        boolean found = false;
        double bestDiff = Double.MAX_VALUE;
        int bestTarget = 0;
        boolean bestIsX = true;
        for (int target : this.snapTargetsX()) {
            int candidate = right ? target - this.dragAnchorX : this.dragAnchorX - target;
            double diff = Math.abs(candidate - size);
            if (candidate >= MIN_SIZE && candidate <= this.canvasSide
                    && diff <= threshold && diff < bestDiff) {
                bestDiff = diff;
                best = candidate;
                bestTarget = target;
                bestIsX = true;
                found = true;
            }
        }
        for (int target : this.snapTargetsY()) {
            int candidate = bottom ? target - this.dragAnchorY : this.dragAnchorY - target;
            double diff = Math.abs(candidate - size);
            if (candidate >= MIN_SIZE && candidate <= this.canvasSide
                    && diff <= threshold && diff < bestDiff) {
                bestDiff = diff;
                best = candidate;
                bestTarget = target;
                bestIsX = false;
                found = true;
            }
        }
        if (found) {
            if (bestIsX) {
                this.snapGuideX = bestTarget;
            } else {
                this.snapGuideY = bestTarget;
            }
            this.snapGuideUntil = System.currentTimeMillis() + 180;
            return best;
        }
        return size;
    }

    /**
     * Keyboard-move snapping by target crossing: if a moving point crossed
     * (or landed exactly on) a target during this step, stop exactly on it.
     * Unlike the mouse variant this cannot stick — the next step starts on
     * the target and the strict inequality lets it leave again.
     */
    private void snapKeyboardMove(int prevX, int prevY, int dx, int dy) {
        this.snapGuideX = null;
        this.snapGuideY = null;
        if (!this.snappingEnabled) {
            return;
        }
        if (dx != 0) {
            int bestDelta = 0;
            boolean found = false;
            int[][] pairs = {{prevX, this.selX},
                    {prevX + this.selW / 2, this.selX + this.selW / 2},
                    {prevX + this.selW, this.selX + this.selW}};
            for (int[] pair : pairs) {
                for (int target : this.snapTargetsX()) {
                    boolean crosses = dx > 0
                            ? target > pair[0] && target <= pair[1]
                            : target < pair[0] && target >= pair[1];
                    if (crosses) {
                        int delta = target - pair[1];
                        if (!found || Math.abs(delta) < Math.abs(bestDelta)) {
                            bestDelta = delta;
                            this.snapGuideX = target;
                            found = true;
                        }
                    }
                }
            }
            if (found) {
                this.selX += bestDelta;
                this.snapGuideUntil = System.currentTimeMillis() + 180;
            }
        }
        if (dy != 0) {
            int bestDelta = 0;
            boolean found = false;
            int[][] pairs = {{prevY, this.selY},
                    {prevY + this.selH / 2, this.selY + this.selH / 2},
                    {prevY + this.selH, this.selY + this.selH}};
            for (int[] pair : pairs) {
                for (int target : this.snapTargetsY()) {
                    boolean crosses = dy > 0
                            ? target > pair[0] && target <= pair[1]
                            : target < pair[0] && target >= pair[1];
                    if (crosses) {
                        int delta = target - pair[1];
                        if (!found || Math.abs(delta) < Math.abs(bestDelta)) {
                            bestDelta = delta;
                            this.snapGuideY = target;
                            found = true;
                        }
                    }
                }
            }
            if (found) {
                this.selY += bestDelta;
                this.snapGuideUntil = System.currentTimeMillis() + 180;
            }
        }
    }

    /** Moves the selection by a pixel delta (keyboard), clamped to its area. */
    private void moveSelection(int dx, int dy) {
        if (this.previewTexture == null) {
            return;
        }
        int prevX = this.selX;
        int prevY = this.selY;
        this.selX += dx;
        this.selY += dy;
        this.clampSelectionPos();
        this.snapKeyboardMove(prevX, prevY, dx, dy);
        this.clampSelectionPos();
    }

    private void startLoading() {
        this.loadingPreview = true;
        final File file = this.sourceFile;
        // Decode + re-encode off the UI thread ("Weiter" must not freeze
        // the game); only the GPU texture registration runs on the client
        // thread (see loadFinished).
        ImageUploader.runBackground(() -> {
            NativeImage image = null;
            String error = null;
            try {
                ImageUploader.validateSource(file);
            } catch (IOException e) {
                error = e.getMessage();
            }
            if (error == null) {
                try {
                    BufferedImage decoded = ImageIO.read(file);
                    if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) {
                        error = "Kein lesbares Bild (PNG/JPG/GIF/BMP).";
                    } else {
                        // Normalize to RGB first (same as the upload path):
                        // exotic color models (e.g. CMYK) and transparency
                        // would break PNG encoding.
                        BufferedImage rgb = new BufferedImage(decoded.getWidth(), decoded.getHeight(),
                                BufferedImage.TYPE_INT_RGB);
                        java.awt.Graphics2D g = rgb.createGraphics();
                        try {
                            g.drawImage(decoded, 0, 0, null);
                        } finally {
                            g.dispose();
                        }
                        ByteArrayOutputStream png = new ByteArrayOutputStream();
                        if (!ImageIO.write(rgb, "png", png)) {
                            throw new IOException("Kodieren fehlgeschlagen.");
                        }
                        image = NativeImage.read(new ByteArrayInputStream(png.toByteArray()));
                        if (image.getWidth() < 1 || image.getHeight() < 1) {
                            image.close();
                            image = null;
                            error = "Kein lesbares Bild (PNG/JPG/GIF/BMP).";
                        }
                    }
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    error = "Vorschau fehlgeschlagen – evtl. zu groß.";
                }
            }
            final NativeImage loaded = image;
            final String loadError = error;
            this.minecraft.execute(() -> this.loadFinished(loaded, loadError));
        });
    }

    /** Installs the decoded preview on the client thread. */
    private void loadFinished(NativeImage image, String error) {
        this.loadingPreview = false;
        if (this.screenRemoved) {
            if (image != null) {
                image.close();
            }
            return;
        }
        if (image == null) {
            this.loadError = error != null ? error : "Vorschau fehlgeschlagen.";
            return;
        }
        this.imageWidth = image.getWidth();
        this.imageHeight = image.getHeight();
        this.minecraft.getTextureManager().release(PREVIEW_ID);
        this.previewTexture = new DynamicTexture(() -> "diawars crop preview", image);
        this.minecraft.getTextureManager().register(PREVIEW_ID, this.previewTexture);

        // The selectable canvas is the smallest square that fits the whole
        // image; the image is centred inside it. Anything the selection
        // covers outside the image becomes transparent, so the whole image
        // can be fitted without cutting it off.
        this.canvasSide = Math.max(this.imageWidth, this.imageHeight);
        int size = Math.min(this.imageWidth, this.imageHeight);
        this.selW = size;
        this.selH = size;
        this.selX = (this.canvasSide - size) / 2;
        this.selY = (this.canvasSide - size) / 2;
        this.cellSize = size;
    }

    @Override
    public void removed() {
        super.removed();
        this.screenRemoved = true;
        if (this.previewTexture != null) {
            // DynamicTexture.close also frees its pixels.
            this.previewTexture.close();
            this.minecraft.getTextureManager().release(PREVIEW_ID);
            this.previewTexture = null;
        }
    }

    @Override
    public void tick() {
        boolean ready = this.previewTexture != null;
        this.updateSlotInfo();
        if (this.retryLoadButton != null) {
            this.retryLoadButton.visible = !ready && this.loadError != null
                    && !this.loadingPreview && !this.uploadActive;
        }
        if (this.uploadActive) {
            this.confirmButton.active = false;
            this.confirmButton.visible = false;
            if (this.splitButton != null) this.splitButton.active = false;
            if (this.snapToggleButton != null) this.snapToggleButton.visible = false;
            tickUpload();
            return;
        }
        if (this.snapToggleButton != null) this.snapToggleButton.visible = true;
        if (this.backToMenuButton != null) this.backToMenuButton.visible = false;
        if (this.newUploadButton != null) this.newUploadButton.visible = false;
        if (this.retryButton != null) this.retryButton.visible = false;
        if (this.cancelButton != null) this.cancelButton.visible = false;
        this.confirmButton.visible = true;
        this.confirmButton.active = ready && !this.uploadActive;
        if (this.splitButton != null) {
            this.splitButton.active = ready;
        }
        if (ready) {
            String info = this.currentInfoText();
            if (!info.equals(this.lastInfo)) {
                this.lastInfo = info;
                this.infoLine.setMessage(this.slotShortage()
                        ? this.clippedText(info).withStyle(ChatFormatting.RED)
                        : this.clippedText(info));
            }
        } else if (this.loadingPreview) {
            if (!this.lastInfo.isEmpty()) {
                this.lastInfo = "";
                this.infoLine.setMessage(Component.literal("Bild wird geladen …"));
            }
        } else if (this.loadError != null && !this.loadError.equals(this.lastInfo)) {
            this.lastInfo = this.loadError;
            this.infoLine.setMessage(this.clippedText(this.loadError).withStyle(ChatFormatting.RED));
        }
    }

    /** The measurements line under the preview (selection size / split result). */
    private String currentInfoText() {
        if (this.splitUploads) {
            int count = this.gridRows * this.gridCols;
            String text = this.gridRows + "×" + this.gridCols + " → " + count
                    + " Bilder · Zelle " + this.cellSize + "×" + this.cellSize;
            if (this.slotLimit > 0 && this.slotCount >= 0) {
                int free = this.slotLimit - this.slotCount;
                if (count > free) {
                    text += " · Plätze fehlen (" + free + " frei)";
                } else if (free - count <= 2) {
                    text += " · noch " + free + " Plätze frei";
                }
            }
            return text;
        }
        return "Auswahl " + this.selW + "×" + this.selH;
    }

    /** True when the cached gallery counts cannot hold the current split. */
    private boolean slotShortage() {
        return this.splitUploads && this.slotLimit > 0 && this.slotCount >= 0
                && this.gridRows * this.gridCols > this.slotLimit - this.slotCount;
    }

    /** Polls the cached gallery section for count/limit (split warning). */
    private void updateSlotInfo() {
        JsonObject data = MenuCache.get("image", "0");
        if (data == null || data == this.lastSlotData) {
            return;
        }
        this.lastSlotData = data;
        if (data.has("count") && data.get("count").isJsonPrimitive()) {
            this.slotCount = data.get("count").getAsInt();
        }
        if (data.has("limit") && data.get("limit").isJsonPrimitive()) {
            this.slotLimit = data.get("limit").getAsInt();
        }
        this.lastInfo = "";
    }

    private void tickUpload() {
        if (this.uploadDone) {
            // still show final choice; error/completion text already set
        } else {
            String offerError = ImageUploader.consumeOfferError();
            if (offerError != null) {
                this.uploadError = offerError;
                this.uploadDone = true;
                this.wasBusy = false;
            }
            String overlayError = ImageUploader.overlayErrorSince(this.uploadStartedAt);
            if (overlayError != null && this.uploadError == null) {
                this.uploadError = overlayError;
                this.uploadDone = true;
                this.wasBusy = false;
            }
            boolean busy = ImageUploader.uploadBusy();
            if (busy) {
                this.wasBusy = true;
            } else if (this.wasBusy && this.uploadError == null) {
                this.uploadDone = true;
            }
        }
        String text = progressLabel();
        this.lastInfo = text;
        this.infoLine.setMessage(this.clippedText(text).withStyle(this.uploadError != null ? ChatFormatting.RED
                : this.uploadDone ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        boolean failed = this.uploadDone && this.uploadError != null;
        if (this.backToMenuButton != null) this.backToMenuButton.visible = this.uploadDone;
        if (this.newUploadButton != null) this.newUploadButton.visible = this.uploadDone && !failed;
        if (this.retryButton != null) this.retryButton.visible = failed;
        if (this.cancelButton != null) this.cancelButton.visible = !this.uploadDone;
    }

    private String progressLabel() {
        if (this.uploadError != null) {
            return this.uploadError;
        }
        if (this.uploadDone) {
            return "Fertig.";
        }
        return ImageUploader.uploadStatusLabel();
    }

    /**
     * Returns to the picker step, reusing its instance when one was passed
     * so folder/path/name/selection survive. Cancels a running upload first.
     */
    private void backToUpload() {
        if (this.minecraft == null) return;
        if (this.uploadActive && !this.uploadDone) {
            ImageUploader.cancelUpload();
        }
        if (this.uploadScreen != null) {
            this.minecraft.gui.setScreen(this.uploadScreen);
        } else {
            ImageUploadScreen upload = new ImageUploadScreen();
            upload.setParent(this.menuParent);
            this.minecraft.gui.setScreen(upload);
        }
    }

    @Override
    public void onClose() {
        // ESC steps back to the picker (like the back icon), it does not
        // throw the player out of the upload flow entirely.
        this.backToUpload();
    }

    /** After a successful upload: fresh picker for the next image. */
    private void openNewUpload() {
        if (this.minecraft == null) return;
        ImageUploadScreen upload = new ImageUploadScreen();
        upload.setParent(this.menuParent);
        this.minecraft.gui.setScreen(upload);
    }

    /** Retry after a failed upload with the unchanged selection. */
    private void onRetry() {
        if (ImageUploader.uploadBusy()) {
            this.showConfirmError("Upload läuft noch.");
            return;
        }
        this.uploadActive = false;
        this.uploadDone = false;
        this.uploadError = null;
        this.wasBusy = false;
        this.onConfirm();
    }

    /** Cancel button during an upload: drop queue/batch, keep the selection. */
    private void onCancelUpload() {
        ImageUploader.cancelUpload();
        this.uploadActive = false;
        this.uploadDone = false;
        this.uploadError = null;
        this.wasBusy = false;
        // Keep the note in the measurements line until the selection changes:
        // tick() only overwrites it when the measurements text differs.
        this.lastInfo = this.currentInfoText();
        this.infoLine.setMessage(this.clippedText("Abgebrochen.")
                .withStyle(ChatFormatting.YELLOW));
    }

    private void closeDialog() {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        }
    }

    private void openParentMenu() {
        if (this.minecraft == null) return;
        if (this.menuParent instanceof MenuImageScreen) {
            this.minecraft.gui.setScreen(this.menuParent);
        } else {
            this.minecraft.gui.setScreen(new MenuImageScreen(this.menuParent));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        // Widgets render LAST (super at the end): the split popover box is
        // drawn over the preview but under its buttons. Preview/widgets do
        // not overlap elsewhere, so this is safe for the rest of the screen.
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
        // Upload name at the top, under the title.
        String displayName = this.uploadName;
        int nameMaxW = Math.max(10, this.width - 40);
        if (this.font.width(displayName) > nameMaxW) {
            displayName = this.font.plainSubstrByWidth(displayName,
                    Math.max(1, nameMaxW - this.font.width("…"))) + "…";
        }
        extractor.centeredText(this.font, Component.literal(displayName), this.width / 2, 24, 0xFFAAAAAA);
        if (this.previewTexture == null) {
            if (this.loadError != null) {
                extractor.centeredText(this.font, Component.literal(this.loadError).withStyle(ChatFormatting.RED),
                        this.width / 2, this.height / 2, 0xFFFFFFFF);
            } else if (this.loadingPreview) {
                extractor.centeredText(this.font, Component.literal("Bild wird geladen …"),
                        this.width / 2, this.height / 2, 0xFFB0B0B0);
            }
            super.extractRenderState(extractor, mouseX, mouseY, partialTick);
            return;
        }

        int drawX = this.previewX();
        int drawY = this.previewY();
        int drawW = this.previewDrawW();
        int drawH = this.previewDrawH();
        double scale = this.previewScale();
        double off = this.originOff();

        // Canvas background: stands in for the transparent padding around the
        // image (anything outside the image in the selection uploads as
        // transparent). The canvas is the square around the image; in split
        // mode the selectable grid frame may reach beyond it.
        int canvasX0 = drawX + (int) Math.round(off * scale);
        int canvasY0 = drawY + (int) Math.round(off * scale);
        int canvasDraw = (int) Math.round(this.canvasSide * scale);
        extractor.fill(canvasX0, canvasY0, canvasX0 + canvasDraw, canvasY0 + canvasDraw, 0xFF1E1E1E);

        // Grid frame outline: the area the split selection can cover.
        if (this.splitUploads) {
            int fx0 = canvasX0 + (int) Math.round(this.frameX0() * scale);
            int fy0 = canvasY0 + (int) Math.round(this.frameY0() * scale);
            int fx1 = canvasX0 + (int) Math.round((this.frameX0() + this.frameW()) * scale);
            int fy1 = canvasY0 + (int) Math.round((this.frameY0() + this.frameH()) * scale);
            this.drawDashedOutline(extractor, fx0, fy0, fx1, fy1, 0xFF909090);
        }

        // Image drawn inside the canvas at its centred offset.
        int imgX = canvasX0 + (int) Math.round(this.imageOffsetX() * scale);
        int imgY = canvasY0 + (int) Math.round(this.imageOffsetY() * scale);
        int imgW = Math.max(1, (int) Math.round(this.imageWidth * scale));
        int imgH = Math.max(1, (int) Math.round(this.imageHeight * scale));
        extractor.blit(RenderPipelines.GUI_TEXTURED, PREVIEW_ID,
                imgX, imgY, 0.0F, 0.0F, imgW, imgH,
                this.imageWidth, this.imageHeight, this.imageWidth, this.imageHeight);

        // Checkerboard over the transparent padding (canvas around the image,
        // plus the split-mode overhang beyond the canvas) so it cannot be
        // mistaken for black image content.
        int canvasX1 = canvasX0 + canvasDraw;
        int canvasY1 = canvasY0 + canvasDraw;
        this.fillChecker(extractor, canvasX0, canvasY0, canvasX1, imgY);
        this.fillChecker(extractor, canvasX0, imgY + imgH, canvasX1, canvasY1);
        this.fillChecker(extractor, canvasX0, imgY, imgX, imgY + imgH);
        this.fillChecker(extractor, imgX + imgW, imgY, canvasX1, imgY + imgH);
        if (this.splitUploads) {
            this.fillChecker(extractor, drawX, drawY, drawX + drawW, canvasY0);
            this.fillChecker(extractor, drawX, canvasY1, drawX + drawW, drawY + drawH);
            this.fillChecker(extractor, drawX, canvasY0, canvasX0, canvasY1);
            this.fillChecker(extractor, canvasX1, canvasY0, drawX + drawW, canvasY1);
        }

        int sx0 = drawX + (int) Math.round((this.selX + off) * scale);
        int sy0 = drawY + (int) Math.round((this.selY + off) * scale);
        int sx1 = drawX + (int) Math.round((this.selX + this.selW + off) * scale);
        int sy1 = drawY + (int) Math.round((this.selY + this.selH + off) * scale);

        int dim = 0x80000000;
        if (sy0 > drawY) {
            extractor.fill(drawX, drawY, drawX + drawW, sy0, dim);
        }
        if (sy1 < drawY + drawH) {
            extractor.fill(drawX, sy1, drawX + drawW, drawY + drawH, dim);
        }
        if (sx0 > drawX) {
            extractor.fill(drawX, sy0, sx0, sy1, dim);
        }
        if (sx1 < drawX + drawW) {
            extractor.fill(sx1, sy0, drawX + drawW, sy1, dim);
        }
        // NOTE: outline takes x/y plus width/height (not two corners).
        extractor.outline(sx0, sy0, sx1 - sx0, sy1 - sy0, 0xFFFFFFFF);

        // Corner resize handles (draggable; highlighted under the cursor).
        if (!this.uploadActive) {
            int hoveredCorner = this.dragCornerAt(mouseX, mouseY);
            int[][] corners = {{sx0, sy0}, {sx1, sy0}, {sx0, sy1}, {sx1, sy1}};
            for (int i = 0; i < corners.length; i++) {
                int cx = corners[i][0];
                int cy = corners[i][1];
                int half = hoveredCorner == i + 1 ? 4 : 3;
                int color = hoveredCorner == i + 1 ? 0xFFFFFF55 : 0xFFFFFFFF;
                extractor.fill(cx - half, cy - half, cx + half, cy + half, color);
            }
        }
        // Canvas border marks the bounds of the (square) upload.
        extractor.outline(drawX, drawY, drawW, drawH, 0xFF808080);

        // Snap guides: aqua line on the target the selection just snapped to.
        if (this.dragging || System.currentTimeMillis() < this.snapGuideUntil) {
            if (this.snapGuideX != null) {
                int gx = drawX + (int) Math.round((this.snapGuideX + off) * scale);
                if (gx >= drawX && gx < drawX + drawW) {
                    extractor.fill(gx, drawY, gx + 1, drawY + drawH, 0xFF55FFFF);
                }
            }
            if (this.snapGuideY != null) {
                int gy = drawY + (int) Math.round((this.snapGuideY + off) * scale);
                if (gy >= drawY && gy < drawY + drawH) {
                    extractor.fill(drawX, gy, drawX + drawW, gy + 1, 0xFF55FFFF);
                }
            }
        }

        if (this.splitUploads) {
            // Grid lines across the selection: every square cell uploads on its own.
            int cellDraw = (int) Math.round(this.cellSize * scale);
            int imgX0 = this.imageOffsetX();
            int imgY0 = this.imageOffsetY();
            int imgX1 = imgX0 + this.imageWidth;
            int imgY1 = imgY0 + this.imageHeight;
            for (int row = 0; row < this.gridRows; row++) {
                for (int col = 0; col < this.gridCols; col++) {
                    int cx0 = sx0 + col * cellDraw;
                    int cy0 = sy0 + row * cellDraw;
                    int cx1 = Math.min(sx1, cx0 + cellDraw);
                    int cy1 = Math.min(sy1, cy0 + cellDraw);
                    int cellCanvasX0 = this.selX + col * this.cellSize;
                    int cellCanvasY0 = this.selY + row * this.cellSize;
                    boolean fullyTransparent = cellCanvasX0 + this.cellSize <= imgX0
                            || cellCanvasX0 >= imgX1
                            || cellCanvasY0 + this.cellSize <= imgY0
                            || cellCanvasY0 >= imgY1;
                    if (fullyTransparent && cx1 > cx0 && cy1 > cy0) {
                        // Entirely outside the image: dim + X so the wasted
                        // (fully transparent) upload is obvious up front.
                        extractor.fill(cx0, cy0, cx1, cy1, 0x55000000);
                        int step = Math.max(2, (cx1 - cx0) / 16);
                        int s = Math.max(2, (cx1 - cx0) / 18);
                        for (int d = 0; d < cx1 - cx0; d += step) {
                            int dy = (int) ((long) d * (cy1 - cy0) / Math.max(1, cx1 - cx0));
                            extractor.fill(cx0 + d, cy0 + dy, Math.min(cx1, cx0 + d + s), Math.min(cy1, cy0 + dy + s), 0x90FFFFFF);
                            extractor.fill(cx0 + d, Math.max(cy0, cy1 - dy - s), Math.min(cx1, cx0 + d + s), Math.max(cy0, cy1 - dy), 0x90FFFFFF);
                        }
                    }
                }
            }
            int gridColor = 0x90FFFFFF;
            for (int i = 1; i < this.gridCols; i++) {
                int vx = sx0 + i * cellDraw;
                if (vx > sx0 && vx < sx1) {
                    extractor.fill(vx, sy0, vx + 1, sy1, gridColor);
                }
            }
            for (int i = 1; i < this.gridRows; i++) {
                int hy = sy0 + i * cellDraw;
                if (hy > sy0 && hy < sy1) {
                    extractor.fill(sx0, hy, sx1, hy + 1, gridColor);
                }
            }
            // Cell numbers (upload order base (k), row-major) when cells are
            // drawn large enough to carry them without clutter.
            if (cellDraw >= 28) {
                for (int row = 0; row < this.gridRows; row++) {
                    for (int col = 0; col < this.gridCols; col++) {
                        int n = row * this.gridCols + col + 1;
                        extractor.text(this.font, Component.literal(String.valueOf(n)),
                                sx0 + col * cellDraw + 3, sy0 + row * cellDraw + 3, 0xAAFFFFFF);
                    }
                }
            }
        }

        if (this.uploadActive) {
            int barX = 20;
            int barW = Math.max(1, this.width - 40);
            int barY = this.height - 88;
            extractor.fill(barX, barY, barX + barW, barY + 4, 0xFF2E2E2E);
            extractor.outline(barX - 1, barY - 1, barW + 2, 6, 0xFF808080);
            double progress = ImageUploader.uploadProgress();
            if (this.uploadDone) progress = this.uploadError != null ? 0.0 : 1.0;
            int accent = this.uploadError != null ? 0xFFFF5555 : 0xFF62E05F;
            if (progress >= 0.0) {
                int filled = (int) Math.round(barW * Math.max(0.0, Math.min(1.0, progress)));
                if (filled > 0) extractor.fill(barX, barY, barX + filled, barY + 4, accent);
            } else {
                // Indeterminate: a moving segment, not a full bar.
                int segW = Math.max(8, barW / 4);
                int phase = (int) ((System.currentTimeMillis() / 25) % (barW + segW));
                int segX0 = barX + phase - segW;
                int segX1 = Math.min(barX + barW, segX0 + segW);
                if (segX1 > barX) {
                    extractor.fill(Math.max(barX, segX0), barY, segX1, barY + 4, accent);
                }
            }
        }

        if (this.splitPanelOpen) {
            // Modal dim + panel box; the panel widgets render on top via super.
            extractor.fill(0, 0, this.width, this.height, 0x99000000);
            extractor.fill(this.panelX, this.panelY, this.panelX + this.panelW,
                    this.panelY + this.panelH, 0xFF1A1A1A);
            extractor.outline(this.panelX, this.panelY, this.panelW, this.panelH, 0xFF808080);
            extractor.centeredText(this.font, Component.literal("Aufteilen"),
                    this.panelX + this.panelW / 2, this.panelY + 10, 0xFFFFFFFF);
        }
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClicked) {
        if (event.button() == 0 && this.previewTexture != null && !this.uploadActive
                && !this.splitPanelOpen) {
            // Corners first (also a few px outside the preview edge, where
            // the right/bottom handles of a full-size selection sit).
            this.dragCorner = this.dragCornerAt(event.x(), event.y());
            if (this.dragCorner != 0 || this.inPreview(event.x(), event.y())) {
                double canvasX = this.canvasMouseX(event.x());
                double canvasY = this.canvasMouseY(event.y());
                if (this.dragCorner != 0) {
                    this.dragStartX = canvasX;
                    this.dragStartY = canvasY;
                    this.dragStartSelW = this.selW;
                    this.dragStartCell = this.cellSize;
                    this.dragAnchorX = (this.dragCorner == 2 || this.dragCorner == 4)
                            ? this.selX : this.selX + this.selW;
                    this.dragAnchorY = (this.dragCorner == 3 || this.dragCorner == 4)
                            ? this.selY : this.selY + this.selH;
                } else {
                    if (canvasX < this.selX || canvasX >= this.selX + this.selW
                            || canvasY < this.selY || canvasY >= this.selY + this.selH) {
                        this.centerOn(canvasX, canvasY);
                    }
                    this.grabDX = canvasX - this.selX;
                    this.grabDY = canvasY - this.selY;
                }
                this.dragging = true;
            }
        }
        return super.mouseClicked(event, doubleClicked);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (this.dragging && this.previewTexture != null) {
            if (this.dragCorner != 0) {
                this.resizeFromCorner(this.dragCorner,
                        this.canvasMouseX(event.x()), this.canvasMouseY(event.y()));
            } else {
                this.selX = (int) Math.round(this.canvasMouseX(event.x()) - this.grabDX);
                this.selY = (int) Math.round(this.canvasMouseY(event.y()) - this.grabDY);
                this.snapMovedSelection();
                this.clampSelectionPos();
            }
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.dragging = false;
        this.dragCorner = 0;
        this.snapGuideX = null;
        this.snapGuideY = null;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // The wheel sizes the selection from anywhere on this screen (there
        // is no scrollable content here); requiring the cursor over the
        // preview made wheel-resizing feel dead at full-size selections
        // whose preview does not cover the whole window.
        if (this.previewTexture != null && scrollY != 0.0 && !this.uploadActive
                && !this.splitPanelOpen) {
            this.resizeBy(scrollY > 0 ? 1 : -1, true);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.splitPanelOpen) {
            // Modal panel: ESC cancels, Enter applies, everything else is
            // swallowed so the selection behind the panel cannot move.
            if (event.isEscape()) {
                this.closeSplitPanel();
            } else if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                this.applySplitPanel();
            }
            return true;
        }
        if (this.previewTexture != null && !this.uploadActive) {
            if (event.hasAltDown() && this.splitUploads) {
                switch (event.key()) {
                    case GLFW.GLFW_KEY_UP -> {
                        this.onAltGridDelta(true, -1);
                        return true;
                    }
                    case GLFW.GLFW_KEY_DOWN -> {
                        this.onAltGridDelta(true, 1);
                        return true;
                    }
                    case GLFW.GLFW_KEY_LEFT -> {
                        this.onAltGridDelta(false, -1);
                        return true;
                    }
                    case GLFW.GLFW_KEY_RIGHT -> {
                        this.onAltGridDelta(false, 1);
                        return true;
                    }
                    default -> {
                    }
                }
            }
            int step = event.hasShiftDown() ? 10 : 1;
            switch (event.key()) {
                case GLFW.GLFW_KEY_LEFT -> {
                    this.moveSelection(-step, 0);
                    return true;
                }
                case GLFW.GLFW_KEY_RIGHT -> {
                    this.moveSelection(step, 0);
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    this.moveSelection(0, -step);
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    this.moveSelection(0, step);
                    return true;
                }
                case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> {
                    this.resizeBy(-1);
                    return true;
                }
                // EQUAL is the US =/+ key, KP_ADD the numpad +; RIGHT_BRACKET
                // is the physical position of '+' on DE layouts (GLFW key
                // codes follow US positions), so DE users grow with '+' too.
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD, GLFW.GLFW_KEY_RIGHT_BRACKET -> {
                    this.resizeBy(1);
                    return true;
                }
                default -> {
                }
            }
        }
        return super.keyPressed(event);
    }

    /** Grows (dir > 0) or shrinks the selection around its centre. */
    private void resizeBy(int dir) {
        this.resizeBy(dir, false);
    }

    /**
     * Wheel / −/+ keys resize around the centre, with snapping: if an edge
     * of the resized selection lands within ~7 screen px of a target, the
     * size becomes the exact target-aligned size (mouse snapping alone left
     * wheel/keyboard resizing unsnapped, which reads as "no snapping").
     */
    private void resizeBy(int dir, boolean fine) {
        if (this.previewTexture == null) {
            return;
        }
        this.snapGuideX = null;
        this.snapGuideY = null;
        double threshold = this.snapThresholdCanvas();
        if (this.splitUploads) {
            // Fixed rows×cols aspect: the wheel/+/- change the square cell size.
            int cellStep = fine ? Math.max(2, this.cellSize / 16) : Math.max(8, this.cellSize / 8);
            int rawCell = clamp(this.cellSize + dir * cellStep, this.minCellSide(), this.maxCellSide());
            int centerX = this.selX + this.selW / 2;
            int centerY = this.selY + this.selH / 2;
            double bestCell = rawCell;
            boolean found = false;
            double bestDiff = Double.MAX_VALUE;
            int bestTarget = 0;
            boolean bestIsX = true;
            for (int target : this.snapTargetsX()) {
                double[] candidates = {
                        2.0 * (centerX - target) / Math.max(1, this.gridCols),
                        2.0 * (target - centerX) / Math.max(1, this.gridCols)};
                for (double candidate : candidates) {
                    double diff = Math.abs(candidate - rawCell);
                    if (candidate >= this.minCellSide() && candidate <= this.maxCellSide()
                            && threshold > 0 && diff <= threshold / Math.max(1, this.gridCols) && diff < bestDiff) {
                        bestDiff = diff;
                        bestCell = candidate;
                        bestTarget = target;
                        bestIsX = true;
                        found = true;
                    }
                }
            }
            for (int target : this.snapTargetsY()) {
                double[] candidates = {
                        2.0 * (centerY - target) / Math.max(1, this.gridRows),
                        2.0 * (target - centerY) / Math.max(1, this.gridRows)};
                for (double candidate : candidates) {
                    double diff = Math.abs(candidate - rawCell);
                    if (candidate >= this.minCellSide() && candidate <= this.maxCellSide()
                            && threshold > 0 && diff <= threshold / Math.max(1, this.gridRows) && diff < bestDiff) {
                        bestDiff = diff;
                        bestCell = candidate;
                        bestTarget = target;
                        bestIsX = false;
                        found = true;
                    }
                }
            }
            if (found) {
                // Exact target alignment wins over the 8px cell rounding.
                this.cellSize = clamp((int) Math.round(bestCell), this.minCellSide(), this.maxCellSide());
                if (bestIsX) {
                    this.snapGuideX = bestTarget;
                } else {
                    this.snapGuideY = bestTarget;
                }
                this.snapGuideUntil = System.currentTimeMillis() + 180;
                this.selW = this.cellSize * this.gridCols;
                this.selH = this.cellSize * this.gridRows;
                this.selX = centerX - this.selW / 2;
                this.selY = centerY - this.selH / 2;
                this.clampSelectionPos();
            } else {
                this.cellSize = rawCell;
                this.applyShape();
            }
            return;
        }
        int step = fine ? Math.max(2, this.selW / 16) : Math.max(8, this.selW / 8);
        int newSize = clamp(this.selW + dir * step, MIN_SIZE, this.canvasSide);
        if (newSize == this.selW) {
            return;
        }
        int centerX = this.selX + this.selW / 2;
        int centerY = this.selY + this.selH / 2;
        if (threshold > 0) {
            int best = newSize;
            boolean found = false;
            double bestDiff = Double.MAX_VALUE;
            int bestTarget = 0;
            boolean bestIsX = true;
            for (int target : this.snapTargetsX()) {
                int[] candidates = {2 * (centerX - target), 2 * (target - centerX)};
                for (int candidate : candidates) {
                    double diff = Math.abs(candidate - newSize);
                    if (candidate >= MIN_SIZE && candidate <= this.canvasSide
                            && diff <= threshold && diff < bestDiff) {
                        bestDiff = diff;
                        best = candidate;
                        bestTarget = target;
                        bestIsX = true;
                        found = true;
                    }
                }
            }
            for (int target : this.snapTargetsY()) {
                int[] candidates = {2 * (centerY - target), 2 * (target - centerY)};
                for (int candidate : candidates) {
                    double diff = Math.abs(candidate - newSize);
                    if (candidate >= MIN_SIZE && candidate <= this.canvasSide
                            && diff <= threshold && diff < bestDiff) {
                        bestDiff = diff;
                        best = candidate;
                        bestTarget = target;
                        bestIsX = false;
                        found = true;
                    }
                }
            }
            if (found) {
                newSize = best;
                if (bestIsX) {
                    this.snapGuideX = bestTarget;
                } else {
                    this.snapGuideY = bestTarget;
                }
                this.snapGuideUntil = System.currentTimeMillis() + 180;
            }
        }
        this.selW = newSize;
        this.selH = newSize;
        this.selX = clamp(centerX - newSize / 2, 0, this.canvasSide - newSize);
        this.selY = clamp(centerY - newSize / 2, 0, this.canvasSide - newSize);
    }

    /**
     * Recomputes the rows×cols selection rectangle from the cell size.
     * In split mode the selection slides inside the grid frame (which can
     * reach beyond the canvas); otherwise it is clamped to the canvas. The
     * selection centre is preserved.
     */
    private void applyShape() {
        int clamped = clamp(this.cellSize, minCellSide(), maxCellSide());
        // Snap to round sizes (…128, 256, 512…), but keep an exact max cell:
        // only maxCellSide() covers the whole image, a snapped-down value
        // would silently shrink the frame below the image.
        this.cellSize = clamped >= maxCellSide()
                ? maxCellSide()
                : clamp(Math.round(clamped / 8.0f) * 8, minCellSide(), maxCellSide());
        int centerX = this.selX + this.selW / 2;
        int centerY = this.selY + this.selH / 2;
        this.selW = this.cellSize * this.gridCols;
        this.selH = this.cellSize * this.gridRows;
        this.selX = centerX - this.selW / 2;
        this.selY = centerY - this.selH / 2;
        this.clampSelectionPos();
    }

    /** Clamps the selection position into its selectable area. */
    private void clampSelectionPos() {
        if (this.splitUploads) {
            this.selX = clamp(this.selX, this.frameX0(), this.frameX0() + this.frameW() - this.selW);
            this.selY = clamp(this.selY, this.frameY0(), this.frameY0() + this.frameH() - this.selH);
        } else {
            this.selX = clamp(this.selX, 0, this.canvasSide - this.selW);
            this.selY = clamp(this.selY, 0, this.canvasSide - this.selH);
        }
    }

    /** Grows cells to the 64px preferred size when the canvas allows it. */
    private void applyGridClamp() {
        this.cellSize = Math.max(this.cellSize, Math.min(64, maxCellSide()));
        this.applyShape();
    }

    private String snapToggleLabel() {
        return this.snappingEnabled ? "Einrasten: An" : "Einrasten: Aus";
    }

    private String splitToggleLabel() {
        return this.splitUploads
                ? "Aufteilen: " + this.gridRows + "×" + this.gridCols
                : "Aufteilen: Aus";
    }

    /** Cell-size ladder for the panel stepper (plus the exact cover size). */
    private static final int[] CELL_LADDER = {32, 64, 128, 256, 512, 1024, 2048};

    /**
     * Creates the split popover widgets (hidden until opened). The panel is
     * rebuilt by every init() like the other widgets; open state and the
     * pending values live in fields, so a resize keeps the panel as-is.
     */
    private void createSplitPanelWidgets() {
        this.panelW = Math.min(320, Math.max(200, this.width - 40));
        this.panelH = 178;
        this.panelX = (this.width - this.panelW) / 2;
        this.panelY = Math.max(36, (this.height - this.panelH) / 2);
        int x = this.panelX + 12;
        int contentW = this.panelW - 24;

        int[] chips = UiFit.fit(new int[]{64, 64, 64}, 6, contentW, 30, 2);
        int chipY = this.panelY + 28;
        int chipX = x;
        this.panelPresetOffButton = Button.builder(Component.literal("Aus"),
                button -> this.onPanelPreset(0)).bounds(chipX, chipY, chips[0], 20).build();
        this.panelPreset2Button = Button.builder(Component.literal("2×2"),
                button -> this.onPanelPreset(1)).bounds(chipX + chips[0] + chips[3], chipY, chips[1], 20).build();
        this.panelPreset3Button = Button.builder(Component.literal("3×3"),
                button -> this.onPanelPreset(2)).bounds(chipX + (chips[0] + chips[3]) * 2, chipY, chips[2], 20).build();
        this.addRenderableWidget(this.panelPresetOffButton);
        this.addRenderableWidget(this.panelPreset2Button);
        this.addRenderableWidget(this.panelPreset3Button);

        int[] stepper = UiFit.fit(new int[]{30, 140, 30}, 6, contentW, 24, 2);
        int stepGap = stepper[3];
        this.panelRowsMinusButton = Button.builder(Component.literal("−"),
                button -> this.onPanelDelta(true, -1))
                .bounds(x, this.panelY + 54, stepper[0], 20).build();
        this.panelRowsMinusButton.setTooltip(Tooltip.create(Component.literal("Weniger Zeilen (Alt+↑)")));
        this.panelRowsValueButton = Button.builder(Component.literal("Zeilen: 2"), button -> {
                }).bounds(x + stepper[0] + stepGap, this.panelY + 54, stepper[1], 20).build();
        this.panelRowsValueButton.active = false;
        this.panelRowsPlusButton = Button.builder(Component.literal("+"),
                button -> this.onPanelDelta(true, 1))
                .bounds(x + (stepper[0] + stepGap) * 2 + stepper[1] - stepGap, this.panelY + 54, stepper[2], 20).build();
        this.panelRowsPlusButton.setTooltip(Tooltip.create(Component.literal("Mehr Zeilen (Alt+↓)")));
        this.panelColsMinusButton = Button.builder(Component.literal("−"),
                button -> this.onPanelDelta(false, -1))
                .bounds(x, this.panelY + 80, stepper[0], 20).build();
        this.panelColsMinusButton.setTooltip(Tooltip.create(Component.literal("Weniger Spalten (Alt+←)")));
        this.panelColsValueButton = Button.builder(Component.literal("Spalten: 2"), button -> {
                }).bounds(x + stepper[0] + stepGap, this.panelY + 80, stepper[1], 20).build();
        this.panelColsValueButton.active = false;
        this.panelColsPlusButton = Button.builder(Component.literal("+"),
                button -> this.onPanelDelta(false, 1))
                .bounds(x + (stepper[0] + stepGap) * 2 + stepper[1] - stepGap, this.panelY + 80, stepper[2], 20).build();
        this.panelColsPlusButton.setTooltip(Tooltip.create(Component.literal("Mehr Spalten (Alt+→)")));
        this.panelCellMinusButton = Button.builder(Component.literal("−"),
                button -> this.onPanelCellStep(-1))
                .bounds(x, this.panelY + 106, stepper[0], 20).build();
        this.panelCellMinusButton.setTooltip(Tooltip.create(Component.literal("Kleinere Zelle")));
        this.panelCellValueButton = Button.builder(Component.literal("Zelle: 128"), button -> {
                }).bounds(x + stepper[0] + stepGap, this.panelY + 106, stepper[1], 20).build();
        this.panelCellValueButton.active = false;
        this.panelCellPlusButton = Button.builder(Component.literal("+"),
                button -> this.onPanelCellStep(1))
                .bounds(x + (stepper[0] + stepGap) * 2 + stepper[1] - stepGap, this.panelY + 106, stepper[2], 20).build();
        this.panelCellPlusButton.setTooltip(Tooltip.create(Component.literal("Größere Zelle")));
        this.addRenderableWidget(this.panelRowsMinusButton);
        this.addRenderableWidget(this.panelRowsValueButton);
        this.addRenderableWidget(this.panelRowsPlusButton);
        this.addRenderableWidget(this.panelColsMinusButton);
        this.addRenderableWidget(this.panelColsValueButton);
        this.addRenderableWidget(this.panelColsPlusButton);
        this.addRenderableWidget(this.panelCellMinusButton);
        this.addRenderableWidget(this.panelCellValueButton);
        this.addRenderableWidget(this.panelCellPlusButton);

        this.panelInfo = new StringWidget(x, this.panelY + 132, contentW, 12,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.panelInfo);

        int[] pair = UiFit.fit(new int[]{110, 110}, 8, contentW, 30, 2);
        int buttonsY = this.panelY + 150;
        this.panelCancelButton = Button.builder(Component.literal("Abbrechen"),
                button -> this.closeSplitPanel())
                .bounds(x, buttonsY, pair[0], 20).build();
        this.panelApplyButton = Button.builder(Component.literal("Übernehmen"),
                button -> this.applySplitPanel())
                .bounds(x + pair[0] + pair[2], buttonsY, pair[1], 20).build();
        this.addRenderableWidget(this.panelCancelButton);
        this.addRenderableWidget(this.panelApplyButton);

        this.refreshSplitPanel();
    }

    /** Bottom-row split button: opens the panel, or closes it (cancel). */
    private void onSplitButton() {
        if (this.splitPanelOpen) {
            this.closeSplitPanel();
        } else {
            this.openSplitPanel();
        }
    }

    private void openSplitPanel() {
        if (this.uploadActive || this.previewTexture == null) {
            return;
        }
        this.splitPanelOpen = true;
        this.panelRows = this.gridRows;
        this.panelCols = this.gridCols;
        if (this.splitUploads) {
            this.panelCell = this.cellSize;
            this.panelPreset = this.derivePanelPreset();
        } else {
            // First activation defaults to the 2×2 full-frame preset.
            this.panelPreset = 1;
            this.panelRows = 2;
            this.panelCols = 2;
            this.panelCell = this.maxCellSide(2, 2);
        }
        this.refreshSplitPanel();
    }

    private void closeSplitPanel() {
        this.splitPanelOpen = false;
        this.refreshSplitPanel();
    }

    /** Applies the pending panel values (or turns splitting off). */
    private void applySplitPanel() {
        if (!this.splitPanelOpen) {
            return;
        }
        if (this.panelPreset == 0) {
            this.splitUploads = false;
            // Restore a square selection for the single upload path.
            int side = clamp(Math.min(this.selW, this.selH), MIN_SIZE, this.canvasSide);
            int centerX = this.selX + this.selW / 2;
            int centerY = this.selY + this.selH / 2;
            this.selW = side;
            this.selH = side;
            this.selX = clamp(centerX - side / 2, 0, this.canvasSide - side);
            this.selY = clamp(centerY - side / 2, 0, this.canvasSide - side);
        } else {
            this.splitUploads = true;
            this.gridRows = this.panelRows;
            this.gridCols = this.panelCols;
            this.cellSize = clamp(this.panelCell, this.minCellSide(), this.maxCellSide());
            this.applyShape();
        }
        if (this.splitButton != null) {
            this.splitButton.setMessage(Component.literal(splitToggleLabel()));
        }
        this.closeSplitPanel();
    }

    /** Preset chips: 0 = Aus, 1 = 2×2 full frame, 2 = 3×3 full frame. */
    private void onPanelPreset(int preset) {
        if (!this.splitPanelOpen) {
            return;
        }
        this.panelPreset = preset;
        if (preset == 1) {
            this.panelRows = 2;
            this.panelCols = 2;
            this.panelCell = this.maxCellSide(2, 2);
        } else if (preset == 2) {
            this.panelRows = 3;
            this.panelCols = 3;
            this.panelCell = this.maxCellSide(3, 3);
        }
        this.refreshSplitPanel();
    }

    /** Panel Zeilen/Spalten steppers (pending values, clamped 1..MAX_GRID). */
    private void onPanelDelta(boolean rows, int delta) {
        if (!this.splitPanelOpen) {
            return;
        }
        if (rows) {
            this.panelRows = clamp(this.panelRows + delta, 1, ImageUploader.MAX_GRID);
        } else {
            this.panelCols = clamp(this.panelCols + delta, 1, ImageUploader.MAX_GRID);
        }
        this.panelCell = clamp(this.panelCell, this.minCellSide(),
                this.maxCellSide(this.panelRows, this.panelCols));
        this.panelPreset = this.derivePanelPreset();
        this.refreshSplitPanel();
    }

    /** Panel cell ladder: round sizes, with the exact cover size on top. */
    private void onPanelCellStep(int dir) {
        if (!this.splitPanelOpen) {
            return;
        }
        int max = this.maxCellSide(this.panelRows, this.panelCols);
        java.util.List<Integer> values = new java.util.ArrayList<>();
        values.add(this.minCellSide());
        for (int value : CELL_LADDER) {
            if (value < max && !values.contains(value)) {
                values.add(value);
            }
        }
        if (!values.contains(max)) {
            values.add(max);
        }
        Integer next = null;
        for (int value : values) {
            if (dir > 0 && value > this.panelCell && (next == null || value < next)) {
                next = value;
            } else if (dir < 0 && value < this.panelCell && (next == null || value > next)) {
                next = value;
            }
        }
        if (next != null) {
            this.panelCell = next;
        }
        this.panelPreset = this.derivePanelPreset();
        this.refreshSplitPanel();
    }

    /** 1/2 when the pending values are exactly a preset, else 3 (frei). */
    private int derivePanelPreset() {
        int max = this.maxCellSide(this.panelRows, this.panelCols);
        if (this.panelCell >= max && this.panelRows == 2 && this.panelCols == 2) {
            return 1;
        }
        if (this.panelCell >= max && this.panelRows == 3 && this.panelCols == 3) {
            return 2;
        }
        return 3;
    }

    /** Syncs panel widget labels/visibility with the pending values. */
    private void refreshSplitPanel() {
        boolean visible = this.splitPanelOpen;
        if (this.panelPresetOffButton == null) {
            return;
        }
        this.panelPresetOffButton.visible = visible;
        this.panelPreset2Button.visible = visible;
        this.panelPreset3Button.visible = visible;
        this.panelRowsMinusButton.visible = visible;
        this.panelRowsValueButton.visible = visible;
        this.panelRowsPlusButton.visible = visible;
        this.panelColsMinusButton.visible = visible;
        this.panelColsValueButton.visible = visible;
        this.panelColsPlusButton.visible = visible;
        this.panelCellMinusButton.visible = visible;
        this.panelCellValueButton.visible = visible;
        this.panelCellPlusButton.visible = visible;
        this.panelInfo.visible = visible;
        this.panelCancelButton.visible = visible;
        this.panelApplyButton.visible = visible;
        if (!visible) {
            return;
        }
        this.panelPresetOffButton.active = this.panelPreset != 0;
        this.panelPreset2Button.active = this.panelPreset != 1;
        this.panelPreset3Button.active = this.panelPreset != 2;
        this.panelRowsValueButton.setMessage(Component.literal("Zeilen: " + this.panelRows));
        this.panelColsValueButton.setMessage(Component.literal("Spalten: " + this.panelCols));
        this.panelCellValueButton.setMessage(Component.literal("Zelle: " + this.panelCell));
        String text;
        boolean shortage = false;
        if (this.panelPreset == 0) {
            text = "Keine Aufteilung.";
        } else {
            int count = this.panelRows * this.panelCols;
            text = count + " Bilder · Zelle " + this.panelCell + "×" + this.panelCell;
            if (this.slotLimit > 0 && this.slotCount >= 0) {
                int free = this.slotLimit - this.slotCount;
                if (count > free) {
                    text += " · Plätze fehlen (" + free + " frei)";
                    shortage = true;
                } else if (free - count <= 2) {
                    text += " · noch " + free + " Plätze frei";
                }
            }
        }
        this.panelInfo.setMessage(Component.literal(text)
                .withStyle(shortage ? ChatFormatting.RED : ChatFormatting.GRAY));
    }

    /** Alt+arrows outside the panel: adjust the applied grid directly. */
    private void onAltGridDelta(boolean rows, int delta) {
        if (!this.splitUploads) {
            return;
        }
        if (rows) {
            this.gridRows = clamp(this.gridRows + delta, 1, ImageUploader.MAX_GRID);
        } else {
            this.gridCols = clamp(this.gridCols + delta, 1, ImageUploader.MAX_GRID);
        }
        this.applyGridClamp();
        if (this.splitButton != null) {
            this.splitButton.setMessage(Component.literal(splitToggleLabel()));
        }
    }

    private void onConfirm() {
        // Cheap pre-checks up front (file present, name resolvable); the
        // expensive encoding runs asynchronously and nothing (decode or
        // upload) starts before the server confirmed the name(s)/limit.
        ImageUploader.CropArea crop = new ImageUploader.CropArea(this.selX - this.imageOffsetX(),
                this.selY - this.imageOffsetY(), this.selW, this.selH);
        try {
            ImageUploader.validateSource(this.sourceFile);
        } catch (Exception e) {
            this.showConfirmError(e.getMessage());
            return;
        }
        boolean started = this.splitUploads
                ? ImageUploader.requestSplitUploadAsync(this.sourceFile, this.uploadName, crop,
                        this.gridRows, this.gridCols)
                : ImageUploader.requestUploadAsync(this.sourceFile, this.uploadName, crop);
        if (!started) {
            String error = ImageUploader.consumeOfferError();
            this.showConfirmError(error != null ? error : "Upload bereits aktiv.");
            return;
        }
        // Keep the dialog open and show progress inside it; no screen close.
        this.uploadActive = true;
        this.uploadDone = false;
        this.wasBusy = false;
        this.uploadError = null;
        this.uploadStartedAt = System.currentTimeMillis();
        this.confirmButton.active = false;
        this.confirmButton.visible = false;
        this.infoLine.setMessage(this.clippedText("Sende …").withStyle(ChatFormatting.YELLOW));
    }

    private void showConfirmError(String message) {
        this.lastInfo = "";
        this.infoLine.setMessage(this.clippedText(message != null ? message : "Unbekannter Fehler.")
                .withStyle(ChatFormatting.RED));
    }

    /** Horizontal offset of the image inside the square canvas. */
    private int imageOffsetX() {
        return (this.canvasSide - this.imageWidth) / 2;
    }

    /** Vertical offset of the image inside the square canvas. */
    private int imageOffsetY() {
        return (this.canvasSide - this.imageHeight) / 2;
    }

    /**
     * Side of the square preview area. In split mode the rows×cols grid
     * frame can reach beyond the square canvas, so the preview zooms out to
     * show the frame; the canvas stays centred in both cases.
     */
    private int boundSide() {
        if (!this.splitUploads) {
            return this.canvasSide;
        }
        return Math.max(this.canvasSide, Math.max(this.frameW(), this.frameH()));
    }

    /** Offset of the canvas origin inside the preview area (split overhang). */
    private double originOff() {
        return (this.boundSide() - this.canvasSide) / 2.0;
    }

    /** Canvas-space X of a mouse position inside the preview. */
    private double canvasMouseX(double mouseX) {
        return (mouseX - this.previewX()) / this.previewScale() - this.originOff();
    }

    /** Canvas-space Y of a mouse position inside the preview. */
    private double canvasMouseY(double mouseY) {
        return (mouseY - this.previewY()) / this.previewScale() - this.originOff();
    }

    /**
     * Max cell side in split mode: the smallest cell whose rows×cols frame
     * still covers the entire image (the image may be centred with
     * transparent bands where the aspects differ).
     */
    private int maxCellSide() {
        return this.maxCellSide(this.gridRows, this.gridCols);
    }

    /** Cover cell side for an arbitrary grid shape (split panel presets). */
    private int maxCellSide(int rows, int cols) {
        int fitW = ceilDiv(this.imageWidth, cols);
        int fitH = ceilDiv(this.imageHeight, rows);
        return Math.max(Math.max(fitW, fitH), MIN_SIZE);
    }

    /** Smallest sensible cell side. */
    private int minCellSide() {
        return MIN_SIZE;
    }

    /**
     * Side of the rows×cols frame: the grid rectangle covering the whole
     * image (see {@link #maxCellSide()}).
     */
    private int frameW() {
        return this.maxCellSide() * this.gridCols;
    }

    private int frameH() {
        return this.maxCellSide() * this.gridRows;
    }

    /** Left edge of the frame in canvas coordinates (may be negative). */
    private int frameX0() {
        return (this.canvasSide - this.frameW()) / 2;
    }

    /** Top edge of the frame in canvas coordinates (may be negative). */
    private int frameY0() {
        return (this.canvasSide - this.frameH()) / 2;
    }

    private static int ceilDiv(int value, int divisor) {
        return (value + divisor - 1) / divisor;
    }

    private double previewScale() {
        int availW = this.width - 40;
        int availH = (this.height - 96) - 38;
        return Math.min((double) availW / this.boundSide(), (double) availH / this.boundSide());
    }

    private int previewDrawW() {
        return Math.max(1, (int) Math.round(this.boundSide() * this.previewScale()));
    }

    private int previewDrawH() {
        return this.previewDrawW();
    }

    private int previewX() {
        return (this.width - this.previewDrawW()) / 2;
    }

    private int previewY() {
        return 38 + (((this.height - 96) - 38) - this.previewDrawH()) / 2;
    }

    private boolean inPreview(double mouseX, double mouseY) {
        int drawW = this.previewDrawW();
        int drawH = this.previewDrawH();
        int drawX = this.previewX();
        int drawY = this.previewY();
        return mouseX >= drawX && mouseX < drawX + drawW && mouseY >= drawY && mouseY < drawY + drawH;
    }

    private void centerOn(double canvasX, double canvasY) {
        this.selX = (int) Math.round(canvasX - this.selW / 2.0);
        this.selY = (int) Math.round(canvasY - this.selH / 2.0);
        this.clampSelectionPos();
    }

    private static int clamp(long value, int min, int max) {
        return Math.max(min, Math.min(max, (int) value));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}

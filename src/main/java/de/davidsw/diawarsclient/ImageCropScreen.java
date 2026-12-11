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
    /** Gallery slot accounting from the cached "image" section, -1 = unknown. */
    private int slotCount = -1;
    private int slotLimit;
    private JsonObject lastSlotData;
    /** Source format from the header probe (PNG/JPG/GIF/…), may be null. */
    private String imageFormat;

    /** Split mode: the selection yields a rows×cols grid of images. */
    private boolean splitUploads;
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

    private Button confirmButton;
    private Button backToCropButton;
    private Button wholeImageButton;
    private Button minusButton;
    private Button plusButton;
    private Button splitButton;
    private Button rowsMinusButton;
    private Button rowsValueButton;
    private Button rowsPlusButton;
    private Button colsMinusButton;
    private Button colsValueButton;
    private Button colsPlusButton;
    /** Left edges and widths of the split stepper groups, laid out in init(). */
    private int rowsX;
    private int colsX;
    private int stepperWidth;
    /** False after an init() re-run until the steppers are re-added. */
    private boolean steppersAttached;
    private StringWidget infoLine;
    private StringWidget detailLine;
    private String lastDetail = "";
    private String lastInfo = "";

    public ImageCropScreen(File sourceFile, String uploadName) {
        this(sourceFile, uploadName, null);
    }

    public ImageCropScreen(File sourceFile, String uploadName, Screen menuParent) {
        super(Component.literal("Bild zuschneiden · Schritt 2/2"));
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
        this.steppersAttached = false;

        // Scale the two button rows down on narrow GUI widths (see UiFit):
        // 4:3/5:4 screens or large GUI scale make the GUI much narrower than
        // the 16:9 layout the fixed rows were designed for.
        int[] bottom = UiFit.fit(new int[]{44, 44, 110, 110, 110}, 8, Math.max(1, this.width - 20), 30, 2);
        int[] split = UiFit.fit(new int[]{118, 132, 132}, 6, Math.max(1, this.width - 20), 40, 4);

        this.infoLine = new StringWidget(20, this.height - 92, this.width - 40, 12,
                Component.literal(savedInfo), this.font);
        this.addRenderableWidget(this.infoLine);
        this.detailLine = new StringWidget(20, this.height - 80, this.width - 40, 12,
                Component.literal(this.lastDetail), this.font);
        this.addRenderableWidget(this.detailLine);
        this.addRenderableWidget(new StringWidget(20, this.height - 68, this.width - 40, 12,
                this.clippedText("Ziehen: verschieben · Ecken ziehen / Mausrad / − / +: Größe · Pfeiltasten: fein verschieben"),
                this.font));

        this.splitButton = Button.builder(Component.literal(splitToggleLabel()),
                button -> this.onSplitToggle()).bounds(20, this.height - 52, split[0], 20).build();
        this.splitButton.setTooltip(Tooltip.create(Component.literal(
                "Teilt die Auswahl in Zeilen×Spalten gleich große Bilder auf (jedes wird einzeln hochgeladen)")));
        this.addRenderableWidget(this.splitButton);
        this.rowsX = 20 + split[0] + split[3];
        this.colsX = this.rowsX + split[1] + split[3];
        this.stepperWidth = split[1];
        if (this.splitUploads) {
            this.addShapeButtons();
        }

        int smallWidth = bottom[0];
        int buttonWidth = bottom[2];
        int gap = bottom[5];
        int rowWidth = bottom[0] + bottom[1] + bottom[2] + bottom[3] + bottom[4] + gap * 4;
        int buttonX = (this.width - rowWidth) / 2;
        int buttonY = this.height - 30;
        this.minusButton = Button.builder(Component.literal("−"),
                button -> this.resizeBy(-1)).bounds(buttonX, buttonY, smallWidth, 20).build();
        this.minusButton.setTooltip(Tooltip.create(Component.literal("Auswahl kleiner (auch Mausrad)")));
        this.addRenderableWidget(this.minusButton);
        this.plusButton = Button.builder(Component.literal("+"),
                button -> this.resizeBy(1)).bounds(buttonX + smallWidth + gap, buttonY, bottom[1], 20).build();
        this.plusButton.setTooltip(Tooltip.create(Component.literal("Auswahl größer (auch Mausrad)")));
        this.addRenderableWidget(this.plusButton);
        this.wholeImageButton = Button.builder(Component.literal("Ganzes Bild"),
                button -> this.fitWholeImage())
                .bounds(buttonX + (smallWidth + gap) * 2, buttonY, buttonWidth, 20).build();
        this.wholeImageButton.setTooltip(Tooltip.create(Component.literal(
                "Gesamtes Bild übernehmen – Bereiche außerhalb des Bildes werden transparent aufgefüllt")));
        this.addRenderableWidget(this.wholeImageButton);
        this.backToCropButton = Button.builder(Component.literal("Zurück"),
                button -> this.backToUpload())
                .bounds(buttonX + (smallWidth + gap) * 2 + buttonWidth + gap, buttonY, bottom[3], 20).build();
        this.backToCropButton.setTooltip(Tooltip.create(
                Component.literal("Zurück zur Dateiauswahl (Ordner, Pfad und Name bleiben erhalten)")));
        this.addRenderableWidget(this.backToCropButton);
        this.confirmButton = Button.builder(Component.literal("Hochladen"),
                button -> this.onConfirm())
                .bounds(buttonX + (smallWidth + gap) * 2 + (buttonWidth + gap) * 2, buttonY, bottom[4], 20).build();
        this.confirmButton.setTooltip(Tooltip.create(
                Component.literal("Die Auswahl jetzt hochladen (Details siehe Zeile darüber)")));
        this.addRenderableWidget(this.confirmButton);

        // Back (upper-left) returns to the picker step; close (upper-right)
        // closes the whole dialog to the game. See CloseButton.
        this.addRenderableWidget(CloseButton.createBack(b -> this.backToUpload()));
        this.addRenderableWidget(CloseButton.create(b -> this.closeDialog()));

        // Slot accounting (count/limit) from the cached gallery section; if
        // this screen was opened via /image upload there is none yet, so fetch it.
        if (MenuCache.get("image", "0") == null) {
            MenuCache.fetch("image", "0");
        }

        // Load-error retry, shown centered under the error text while broken.
        int retryLoadW = Math.min(110, Math.max(60, this.width - 20));
        this.retryLoadButton = Button.builder(Component.literal("Erneut laden"),
                button -> {
                    this.loadError = null;
                    this.lastInfo = "";
                    this.lastDetail = "";
                    this.startLoading();
                })
                .bounds((this.width - retryLoadW) / 2, this.height / 2 + 16, retryLoadW, 20).build();
        this.retryLoadButton.visible = false;
        this.addRenderableWidget(this.retryLoadButton);

        // Upload-finished actions, shown inside the still-open dialog: a
        // centered pair (retry / new upload) next to the back-to-list button.
        int[] pair = UiFit.fit(new int[]{130, 110}, 8, Math.max(1, this.width - 20), 30, 4);
        int pairX = (this.width - (pair[0] + pair[1] + pair[2])) / 2;
        this.backToMenuButton = Button.builder(Component.literal("Zurück zur Bildliste"),
                button -> this.openParentMenu())
                .bounds(pairX, buttonY, pair[0], 20).build();
        this.backToMenuButton.setTooltip(Tooltip.create(
                Component.literal("Zurück zur Bildergalerie")));
        this.backToMenuButton.visible = false;
        this.addRenderableWidget(this.backToMenuButton);
        this.newUploadButton = Button.builder(Component.literal("Weiteres Bild"),
                button -> this.openNewUpload())
                .bounds(pairX + pair[0] + pair[2], buttonY, pair[1], 20).build();
        this.newUploadButton.setTooltip(Tooltip.create(
                Component.literal("Ein weiteres Bild hochladen (Dateiauswahl)")));
        this.newUploadButton.visible = false;
        this.addRenderableWidget(this.newUploadButton);
        this.retryButton = Button.builder(Component.literal("Erneut versuchen"),
                button -> this.onRetry())
                .bounds(pairX + pair[0] + pair[2], buttonY, pair[1], 20).build();
        this.retryButton.setTooltip(Tooltip.create(
                Component.literal("Upload mit derselben Auswahl erneut starten")));
        this.retryButton.visible = false;
        this.addRenderableWidget(this.retryButton);
        this.cancelButton = Button.builder(Component.literal("Abbrechen"),
                button -> this.onCancelUpload())
                .bounds(pairX, buttonY, pair[0], 20).build();
        this.cancelButton.setTooltip(Tooltip.create(
                Component.literal("Laufenden Upload abbrechen (bereits gesendete Teile bleiben unvollständig)")));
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
            this.cellSize = clamp(this.dragStartCell + (int) Math.round(cellDelta),
                    this.minCellSide(), this.maxCellSide());
            this.selW = this.cellSize * this.gridCols;
            this.selH = this.cellSize * this.gridRows;
        } else {
            int delta = (int) Math.round((growX + growY) / 2.0);
            int size = clamp(this.dragStartSelW + delta, MIN_SIZE, this.canvasSide);
            this.selW = size;
            this.selH = size;
        }
        this.selX = right ? this.dragAnchorX : this.dragAnchorX - this.selW;
        this.selY = bottom ? this.dragAnchorY : this.dragAnchorY - this.selH;
        this.clampSelectionPos();
    }

    /** Moves the selection by a pixel delta (keyboard), clamped to its area. */
    private void moveSelection(int dx, int dy) {
        if (this.previewTexture == null) {
            return;
        }
        this.selX += dx;
        this.selY += dy;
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
                        error = "Datei ist kein lesbares Bild (PNG/JPG/GIF/BMP erwartet).";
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
                            throw new IOException("encode failed");
                        }
                        image = NativeImage.read(new ByteArrayInputStream(png.toByteArray()));
                        if (image.getWidth() < 1 || image.getHeight() < 1) {
                            image.close();
                            image = null;
                            error = "Datei ist kein lesbares Bild (PNG/JPG/GIF/BMP erwartet).";
                        }
                    }
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    error = "Vorschau konnte nicht erstellt werden (Bild zu groß?).";
                }
            }
            final NativeImage loaded = image;
            final String loadError = error;
            final String format = ImageUploader.probeImage(file).format();
            this.minecraft.execute(() -> this.loadFinished(loaded, loadError, format));
        });
    }

    /** Installs the decoded preview on the client thread. */
    private void loadFinished(NativeImage image, String error, String format) {
        this.loadingPreview = false;
        if (this.screenRemoved) {
            if (image != null) {
                image.close();
            }
            return;
        }
        if (image == null) {
            this.loadError = error != null ? error : "Vorschau konnte nicht erstellt werden.";
            return;
        }
        this.imageWidth = image.getWidth();
        this.imageHeight = image.getHeight();
        this.imageFormat = format;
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
            this.minusButton.active = false;
            this.plusButton.active = false;
            if (this.splitButton != null) this.splitButton.active = false;
            this.setSteppersActive(false);
            if (this.minusButton != null) this.minusButton.visible = false;
            if (this.plusButton != null) this.plusButton.visible = false;
            if (this.wholeImageButton != null) this.wholeImageButton.visible = false;
            if (this.backToCropButton != null) this.backToCropButton.visible = false;
            tickUpload();
            return;
        }
        if (this.minusButton != null) this.minusButton.visible = true;
        if (this.plusButton != null) this.plusButton.visible = true;
        if (this.wholeImageButton != null) this.wholeImageButton.visible = true;
        if (this.backToCropButton != null) this.backToCropButton.visible = true;
        if (this.backToMenuButton != null) this.backToMenuButton.visible = false;
        if (this.newUploadButton != null) this.newUploadButton.visible = false;
        if (this.retryButton != null) this.retryButton.visible = false;
        if (this.cancelButton != null) this.cancelButton.visible = false;
        this.confirmButton.visible = true;
        this.confirmButton.active = ready && !this.uploadActive;
        this.minusButton.active = ready;
        this.plusButton.active = ready;
        if (this.splitButton != null) {
            this.splitButton.active = ready;
        }
        this.setSteppersActive(ready);
        if (ready) {
            String info;
            if (this.splitUploads) {
                int count = this.gridRows * this.gridCols;
                info = "\"" + this.uploadName + "\" · " + this.gridRows + "×" + this.gridCols
                        + " Aufteilung → " + count + " Bilder "
                        + ImageUploader.segmentName(this.uploadName, 1) + " … "
                        + ImageUploader.segmentName(this.uploadName, count)
                        + " · Zelle " + this.cellSize + "x" + this.cellSize;
            } else {
                info = "\"" + this.uploadName + "\" · Auswahl "
                        + this.selW + "x" + this.selH + " (volle Auflösung)";
            }
            if (!info.equals(this.lastInfo)) {
                this.lastInfo = info;
                this.infoLine.setMessage(this.clippedText(info));
            }
            String detail = this.detailText();
            if (!detail.equals(this.lastDetail)) {
                this.lastDetail = detail;
                this.detailLine.setMessage(this.clippedText(detail).withStyle(ChatFormatting.GRAY));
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

    /** Second info line: source facts, downscale warnings, free gallery slots. */
    private String detailText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Bild: ").append(this.imageWidth).append("×").append(this.imageHeight);
        if (this.imageFormat != null && !this.imageFormat.isBlank()) {
            sb.append(" · ").append(this.imageFormat.toUpperCase(java.util.Locale.ROOT));
            if (this.imageFormat.equalsIgnoreCase("gif")) {
                sb.append(" (nur 1. Bild)");
            }
        }
        sb.append(" · ").append(ImageUploader.formatBytes(this.sourceFile.length()));
        if (this.splitUploads) {
            if (this.cellSize > ImageUploader.SPLIT_MAX_CELL) {
                sb.append(" · Zellen werden auf ").append(ImageUploader.SPLIT_MAX_CELL).append("px verkleinert");
            }
        } else if (this.selW > ImageUploader.MAX_DIMENSION) {
            sb.append(" · wird auf ").append(ImageUploader.MAX_DIMENSION).append("px verkleinert");
        }
        if (this.slotLimit > 0 && this.slotCount >= 0) {
            int needed = this.splitUploads ? this.gridRows * this.gridCols : 1;
            sb.append(" · Plätze: ").append(this.slotCount).append("/").append(this.slotLimit)
                    .append(" belegt, Upload braucht ").append(needed);
            if (this.slotCount + needed > this.slotLimit) {
                sb.append(" – nicht genug frei!");
            }
        }
        return sb.toString();
    }

    /** Polls the cached gallery section for count/limit (slot accounting). */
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
        this.lastDetail = "";
    }

    private void setSteppersActive(boolean active) {
        if (this.rowsMinusButton != null) this.rowsMinusButton.active = active;
        if (this.rowsPlusButton != null) this.rowsPlusButton.active = active;
        if (this.colsMinusButton != null) this.colsMinusButton.active = active;
        if (this.colsPlusButton != null) this.colsPlusButton.active = active;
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
            return "Fehler: " + this.uploadError;
        }
        if (this.uploadDone) {
            return "Fertig! Upload abgeschlossen.";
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
            this.showConfirmError("Ein Upload läuft noch, bitte warten.");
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
        this.lastInfo = "";
        this.infoLine.setMessage(this.clippedText("Upload abgebrochen.")
                .withStyle(ChatFormatting.YELLOW));
        // Detail line keeps the note: its text only refreshes on change.
        if (this.detailLine != null) {
            this.detailLine.setMessage(Component.literal("Upload abgebrochen – Auswahl unverändert.")
                    .withStyle(ChatFormatting.YELLOW));
        }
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
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
        if (this.previewTexture == null) {
            if (this.loadError != null) {
                extractor.centeredText(this.font, Component.literal(this.loadError).withStyle(ChatFormatting.RED),
                        this.width / 2, this.height / 2, 0xFFFFFFFF);
            } else if (this.loadingPreview) {
                extractor.centeredText(this.font, Component.literal("Bild wird geladen …"),
                        this.width / 2, this.height / 2, 0xFFB0B0B0);
            }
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
            extractor.outline(fx0, fy0, fx1 - fx0, fy1 - fy0, 0xFF606060);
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

        if (!this.splitUploads) {
            // Faint thirds grid helps composing the square cut.
            int thirdColor = 0x40FFFFFF;
            int tw = Math.max(1, (sx1 - sx0) / 3);
            int th = Math.max(1, (sy1 - sy0) / 3);
            for (int i = 1; i <= 2; i++) {
                extractor.fill(sx0 + tw * i, sy0, sx0 + tw * i + 1, sy1, thirdColor);
                extractor.fill(sx0, sy0 + th * i, sx1, sy0 + th * i + 1, thirdColor);
            }
        }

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

        if (this.splitUploads) {
            // Grid lines across the selection: every square cell uploads on its own.
            int gridColor = 0x90FFFFFF;
            for (int i = 1; i < this.gridCols; i++) {
                int vx = sx0 + i * (int) Math.round(this.cellSize * scale);
                if (vx > sx0 && vx < sx1) {
                    extractor.fill(vx, sy0, vx + 1, sy1, gridColor);
                }
            }
            for (int i = 1; i < this.gridRows; i++) {
                int hy = sy0 + i * (int) Math.round(this.cellSize * scale);
                if (hy > sy0 && hy < sy1) {
                    extractor.fill(sx0, hy, sx1, hy + 1, gridColor);
                }
            }
        }

        if (this.uploadActive) {
            int barX = 20;
            int barW = Math.max(1, this.width - 40);
            int barY = this.height - 100;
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
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClicked) {
        if (event.button() == 0 && this.previewTexture != null && !this.uploadActive) {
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
                this.clampSelectionPos();
            }
        }
        return super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.dragging = false;
        this.dragCorner = 0;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // The wheel sizes the selection from anywhere on this screen (there
        // is no scrollable content here); requiring the cursor over the
        // preview made wheel-resizing feel dead at full-size selections
        // whose preview does not cover the whole window.
        if (this.previewTexture != null && scrollY != 0.0 && !this.uploadActive) {
            this.resizeBy(scrollY > 0 ? 1 : -1, true);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.previewTexture != null && !this.uploadActive) {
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
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> {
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

    /** Wheel steps are finer than the −/+ buttons. */
    private void resizeBy(int dir, boolean fine) {
        if (this.previewTexture == null) {
            return;
        }
        if (this.splitUploads) {
            // Fixed rows×cols aspect: the wheel/+/- change the square cell size.
            int cellStep = fine ? Math.max(2, this.cellSize / 16) : Math.max(8, this.cellSize / 8);
            this.cellSize += dir * cellStep;
            this.applyShape();
            return;
        }
        int step = fine ? Math.max(2, this.selW / 16) : Math.max(8, this.selW / 8);
        int newSize = clamp(this.selW + dir * step, MIN_SIZE, this.canvasSide);
        if (newSize == this.selW) {
            return;
        }
        int centerX = this.selX + this.selW / 2;
        int centerY = this.selY + this.selH / 2;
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
        this.cellSize = clamp(this.cellSize, minCellSide(), maxCellSide());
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

    private String splitToggleLabel() {
        return this.splitUploads ? "Aufteilen: An" : "Aufteilen: Aus";
    }

    /**
     * Creates (or re-shows) the rows/cols steppers when split mode turns
     * on. Positions come from init()'s row layout; after an init() re-run
     * (i.e. a window resize) the buttons are re-added, since clearWidgets
     * detached them.
     */
    private void addShapeButtons() {
        if (this.rowsMinusButton == null) {
            this.rowsMinusButton = Button.builder(Component.literal("−"),
                    button -> this.onShapeDelta(true, -1)).build();
            this.rowsMinusButton.setTooltip(Tooltip.create(Component.literal("Eine Zeile weniger (1–5)")));
            this.rowsValueButton = Button.builder(Component.literal(rowsValueLabel()),
                    button -> {
                    }).build();
            this.rowsValueButton.active = false;
            this.rowsPlusButton = Button.builder(Component.literal("+"),
                    button -> this.onShapeDelta(true, 1)).build();
            this.rowsPlusButton.setTooltip(Tooltip.create(Component.literal("Eine Zeile mehr (1–5)")));
            this.colsMinusButton = Button.builder(Component.literal("−"),
                    button -> this.onShapeDelta(false, -1)).build();
            this.colsMinusButton.setTooltip(Tooltip.create(Component.literal("Eine Spalte weniger (1–5)")));
            this.colsValueButton = Button.builder(Component.literal(colsValueLabel()),
                    button -> {
                    }).build();
            this.colsValueButton.active = false;
            this.colsPlusButton = Button.builder(Component.literal("+"),
                    button -> this.onShapeDelta(false, 1)).build();
            this.colsPlusButton.setTooltip(Tooltip.create(Component.literal("Eine Spalte mehr (1–5)")));
        }
        int y = this.height - 52;
        int[] sub = UiFit.fit(new int[]{26, 80, 26}, 4, Math.max(1, this.stepperWidth), 18, 2);
        int subGap = sub[3];
        this.rowsMinusButton.setPosition(this.rowsX, y);
        this.rowsMinusButton.setWidth(sub[0]);
        this.rowsValueButton.setPosition(this.rowsX + sub[0] + subGap, y);
        this.rowsValueButton.setWidth(sub[1]);
        this.rowsPlusButton.setPosition(this.rowsX + sub[0] + subGap + sub[1] + subGap, y);
        this.rowsPlusButton.setWidth(sub[2]);
        this.colsMinusButton.setPosition(this.colsX, y);
        this.colsMinusButton.setWidth(sub[0]);
        this.colsValueButton.setPosition(this.colsX + sub[0] + subGap, y);
        this.colsValueButton.setWidth(sub[1]);
        this.colsPlusButton.setPosition(this.colsX + sub[0] + subGap + sub[1] + subGap, y);
        this.colsPlusButton.setWidth(sub[2]);
        if (!this.steppersAttached) {
            this.addRenderableWidget(this.rowsMinusButton);
            this.addRenderableWidget(this.rowsValueButton);
            this.addRenderableWidget(this.rowsPlusButton);
            this.addRenderableWidget(this.colsMinusButton);
            this.addRenderableWidget(this.colsValueButton);
            this.addRenderableWidget(this.colsPlusButton);
            this.steppersAttached = true;
        }
        this.setShapeButtonsVisible(true);
    }

    private void setShapeButtonsVisible(boolean visible) {
        if (this.rowsMinusButton != null) this.rowsMinusButton.visible = visible;
        if (this.rowsValueButton != null) this.rowsValueButton.visible = visible;
        if (this.rowsPlusButton != null) this.rowsPlusButton.visible = visible;
        if (this.colsMinusButton != null) this.colsMinusButton.visible = visible;
        if (this.colsValueButton != null) this.colsValueButton.visible = visible;
        if (this.colsPlusButton != null) this.colsPlusButton.visible = visible;
    }

    private void onSplitToggle() {
        this.splitUploads = !this.splitUploads;
        if (this.splitButton != null) {
            this.splitButton.setMessage(Component.literal(splitToggleLabel()));
        }
        if (this.splitUploads) {
            this.addShapeButtons();
            // Default to the full grid frame: the whole image is covered.
            this.cellSize = this.maxCellSide();
            this.applyShape();
        } else {
            this.setShapeButtonsVisible(false);
            // Restore a square selection for the single upload path.
            int side = clamp(Math.min(this.selW, this.selH), MIN_SIZE, this.canvasSide);
            int centerX = this.selX + this.selW / 2;
            int centerY = this.selY + this.selH / 2;
            this.selW = side;
            this.selH = side;
            this.selX = clamp(centerX - side / 2, 0, this.canvasSide - side);
            this.selY = clamp(centerY - side / 2, 0, this.canvasSide - side);
        }
    }

    private String rowsValueLabel() {
        return "Zeilen: " + this.gridRows;
    }

    private String colsValueLabel() {
        return "Spalten: " + this.gridCols;
    }

    /** Stepper: clamped to 1..MAX_GRID (no wrap-around). */
    private void onShapeDelta(boolean rows, int delta) {
        if (rows) {
            this.gridRows = clamp(this.gridRows + delta, 1, ImageUploader.MAX_GRID);
            if (this.rowsValueButton != null) {
                this.rowsValueButton.setMessage(Component.literal(rowsValueLabel()));
            }
        } else {
            this.gridCols = clamp(this.gridCols + delta, 1, ImageUploader.MAX_GRID);
            if (this.colsValueButton != null) {
                this.colsValueButton.setMessage(Component.literal(colsValueLabel()));
            }
        }
        this.applyGridClamp();
    }

    /** Selects the whole canvas: the entire image plus transparent padding. */
    private void fitWholeImage() {
        if (this.previewTexture == null) {
            return;
        }
        if (this.splitUploads) {
            this.cellSize = maxCellSide();
            this.applyShape();
            return;
        }
        this.selW = this.canvasSide;
        this.selH = this.canvasSide;
        this.selX = 0;
        this.selY = 0;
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
        this.infoLine.setMessage(this.clippedText("Fehler: " + (message != null ? message : "unbekannt"))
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
        int fitW = ceilDiv(this.imageWidth, this.gridCols);
        int fitH = ceilDiv(this.imageHeight, this.gridRows);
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
        int availH = (this.height - 104) - 30;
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
        return 30 + (((this.height - 104) - 30) - this.previewDrawH()) / 2;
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

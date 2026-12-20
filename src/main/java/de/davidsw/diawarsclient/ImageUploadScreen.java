package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;

/**
 * Lets the player pick an image from the local file system and upload it to
 * the Diawars server as a chunked {@code diawars:image} payload.
 *
 * <p>Files can be chosen from the {@code diawars-images} folder inside the
 * game directory (refreshable list with thumbnails) or via an arbitrary path
 * typed into the path field. The upload name defaults to the file name and
 * can be edited (validated inline, resettable to the file name). Splitting
 * into a grid happens on the next screen (see ImageCropScreen). Opened from
 * the server (images menu upload button, {@code /image upload}).
 */
public class ImageUploadScreen extends Screen {
    private static final int LIST_ITEM_HEIGHT = 30;
    private static final int THUMB_SIZE = 26;
    private static final int FIELD_HEIGHT = 20;
    /** How long the server name check on "Weiter" may go unanswered. */
    private static final long NAME_CHECK_TIMEOUT_MILLIS = 15_000;
    /** Thumbnail cache cap; oldest entries are evicted beyond this. */
    private static final int MAX_THUMBNAILS = 120;

    private static final Logger LOGGER = LoggerFactory.getLogger("Diawars Upload Icons");
    /** Sync-arrows icon for the refresh button (32x32 white on transparency). */
    private static final Identifier REFRESH_ICON =
            Identifier.fromNamespaceAndPath(CloseButton.NAMESPACE, "menu_refresh");
    private static boolean refreshRegistered;

    private File folder;
    private FileList fileList;
    private EditBox pathField;
    private EditBox nameField;
    private Button uploadButton;
    private Button gameFolderButton;
    private Button picturesButton;
    private Button downloadsButton;
    private Button refreshButton;
    private Button resetNameButton;
    private StringWidget folderLabel;
    private StringWidget statusLine;
    private StringWidget selectedLine;
    private StringWidget nameCounter;
    private StringWidget emptyLabel;
    private File lastSelectedFile;
    private boolean nameTouched;
    private boolean applyingAutofill;
    /** True while the server name check on "Weiter" is in flight. */
    private boolean checkingName;
    /** When the current name check was sent (see NAME_CHECK_TIMEOUT_MILLIS). */
    private long nameCheckSentAt;
    private Screen parent;
    private String lastSelectedText = "";
    private String lastStatusText = "";

    // Lazily decoded row thumbnails + header facts, keyed by path|size|mtime.
    // Populated off-thread by requestThumbnail(); textures live on this screen
    // instance and are released in removed().
    private final LinkedHashMap<String, Identifier> thumbTextures = new LinkedHashMap<>();
    private final Map<String, DynamicTexture> thumbDynamics = new HashMap<>();
    private final Set<String> thumbPending = new HashSet<>();
    private final Map<String, ImageUploader.ImageInfo> infoCache = new HashMap<>();
    private int thumbEpoch;
    private int nextThumbId;

    public void setParent(Screen parent) {
        this.parent = parent;
    }

    /** Optional upload name pre-filled from a routed `target` (diawars:menu_open). */
    private String initialName = "";

    /** Sets a routed target; used as the pre-filled upload name when present. */
    public void setInitialName(String name) {
        this.initialName = name == null ? "" : name;
    }

    private boolean wasSending;

    public ImageUploadScreen() {
        super(Component.literal("Bild wählen · 1/2"));
    }

    @Override
    protected void init() {
        File gameFolder = ImageUploader.getFolder(this.minecraft);
        if (this.folder == null) {
            this.folder = gameFolder;
        }
        String savedPath = this.pathField != null ? this.pathField.getValue() : "";
        String savedName = this.nameField != null ? this.nameField.getValue() : this.initialName;
        boolean savedNameTouched = this.nameTouched;
        this.clearWidgets();

        int margin = 20;
        // Scale the preset row down on narrow GUI widths (see UiFit).
        int[] presets = UiFit.fit(new int[]{90, 70, 90}, 8, this.width - margin * 2, 30, 4);
        int presetRowWidth = presets[0] + presets[1] + presets[2] + presets[3] * 2;
        int presetX = (this.width - presetRowWidth) / 2;
        this.gameFolderButton = Button.builder(Component.literal("Game-Ordner"),
                button -> this.setFolder(gameFolder)).bounds(presetX, 28, presets[0], 20).build();
        this.gameFolderButton.setTooltip(Tooltip.create(Component.literal(gameFolder.getAbsolutePath())));
        this.picturesButton = Button.builder(Component.literal("Bilder"),
                button -> this.setFolder(ImageUploader.getPicturesFolder()))
                .bounds(presetX + presets[0] + presets[3], 28, presets[1], 20).build();
        this.picturesButton.setTooltip(Tooltip.create(Component.literal(
                folderTooltip(ImageUploader.getPicturesFolder()))));
        this.downloadsButton = Button.builder(Component.literal("Downloads"),
                button -> this.setFolder(ImageUploader.getDownloadsFolder()))
                .bounds(presetX + presets[0] + presets[3] + presets[1] + presets[3], 28, presets[2], 20).build();
        this.downloadsButton.setTooltip(Tooltip.create(Component.literal(
                folderTooltip(ImageUploader.getDownloadsFolder()))));
        this.addRenderableWidget(this.gameFolderButton);
        this.addRenderableWidget(this.picturesButton);
        this.addRenderableWidget(this.downloadsButton);

        this.folderLabel = new StringWidget(margin, 52, this.width - margin * 2 - 28, 12,
                Component.literal("Ordner: ..."), this.font);
        this.addRenderableWidget(this.folderLabel);
        ensureRefreshRegistered();
        this.refreshButton = new IconButton(this.width - margin - CloseButton.SIZE, 46,
                CloseButton.SIZE, Component.literal("Neu laden"),
                button -> this.refreshList(), REFRESH_ICON);
        this.refreshButton.setTooltip(Tooltip.create(
                Component.literal("Liste neu laden")));
        this.addRenderableWidget(this.refreshButton);

        int listTop = 70;
        int listBottom = this.height - 122;
        this.fileList = new FileList(this.minecraft, this.width, Math.max(10, listBottom - listTop), listTop);
        this.addRenderableWidget(this.fileList);
        this.emptyLabel = new StringWidget(margin, listTop + 12, this.width - margin * 2, 12,
                Component.literal(""), this.font);
        this.emptyLabel.visible = false;
        this.addRenderableWidget(this.emptyLabel);

        int y = this.height - 114;
        this.addRenderableWidget(new StringWidget(margin, y, this.width - margin * 2, 10,
                Component.literal("Pfad (optional):"), this.font));
        y += 12;
        String home = System.getProperty("user.home");
        String examplePath = new File(home, "Bild.png").getAbsolutePath();
        this.pathField = new EditBox(this.font, margin, y, this.width - margin * 2, FIELD_HEIGHT,
                Component.literal("Pfad"));
        this.pathField.setMaxLength(260);
        this.pathField.setHint(Component.literal("z. B. " + examplePath));
        this.pathField.setValue(savedPath);
        // A typed path wins over the list selection: clear the selection so
        // it is always obvious which file "Weiter" will use.
        this.pathField.setResponder(value -> {
            if (!value.isBlank() && this.fileList != null) {
                this.fileList.setSelected(null);
            }
        });
        this.addRenderableWidget(this.pathField);
        y += 24;
        this.addRenderableWidget(new StringWidget(margin, y + 4, 50, 12,
                Component.literal("Name:"), this.font));
        int[] nameFit = UiFit.fit(new int[]{160, 72}, 8, Math.max(60, this.width - margin * 2 - 54), 50, 4);
        int resetW = nameFit[1];
        int nameFieldW = nameFit[0];
        this.nameField = new EditBox(this.font, margin + 54, y, nameFieldW, FIELD_HEIGHT,
                Component.literal("Name"));
        this.nameField.setMaxLength(32);
        this.nameField.setHint(Component.literal("Name auf dem Server"));
        this.nameField.setValue(savedName);
        this.nameField.setResponder(value -> {
            if (!this.applyingAutofill) {
                this.nameTouched = true;
            }
        });
        this.nameTouched = savedNameTouched;
        this.addRenderableWidget(this.nameField);
        this.resetNameButton = Button.builder(Component.literal("Dateiname"),
                button -> this.resetNameFromFile())
                .bounds(margin + 54 + nameFieldW + nameFit[nameFit.length - 1], y, resetW, FIELD_HEIGHT).build();
        this.resetNameButton.setTooltip(Tooltip.create(
                Component.literal("Name aus Dateiname übernehmen")));
        this.addRenderableWidget(this.resetNameButton);
        y += 22;
        this.selectedLine = new StringWidget(margin, y, this.width - margin * 2, 10,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.selectedLine);
        y += 12;
        this.statusLine = new StringWidget(margin, y, this.width - margin * 2 - 44, 12,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.statusLine);
        this.nameCounter = new StringWidget(this.width - margin - 40, y, 40, 12,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.nameCounter);

        // Scale the button row down on narrow GUI widths (see UiFit).
        // back (upper-left icon -> image list)
        this.addRenderableWidget(CloseButton.createBack(button -> this.openImageList()));
        int buttonCount = 1;
        int[] widths = new int[buttonCount];
        java.util.Arrays.fill(widths, 110);
        int[] buttons = UiFit.fit(widths, 8, this.width - 20, 30, 4);
        int buttonX = (this.width - buttons[0]) / 2;
        int buttonY = this.height - 30;
        this.uploadButton = Button.builder(Component.literal("Weiter"),
                button -> this.onUpload())
                .bounds(buttonX, buttonY, buttons[0], 20).build();
        this.uploadButton.setTooltip(Tooltip.create(
                Component.literal("Name prüfen, dann zuschneiden")));
        this.addRenderableWidget(this.uploadButton);
        this.addRenderableWidget(CloseButton.create(b -> this.closeDialog()));

        this.refreshList();
    }

    private static String folderTooltip(File folder) {
        return folder.getAbsolutePath() + (folder.isDirectory() ? "" : " (fehlt)");
    }

    @Override
    public void tick() {
        this.uploadButton.active = canSendNow() && !this.checkingName;

        FileList.Entry selected = this.fileList.getSelected();
        File selectedFile = selected != null ? selected.file() : null;
        if (selectedFile != null && !selectedFile.equals(this.lastSelectedFile)) {
            this.lastSelectedFile = selectedFile;
            this.pathField.setValue("");
            if (!this.nameTouched) {
                this.applyDerivedName(selectedFile);
            }
        } else if (selectedFile == null) {
            this.lastSelectedFile = null;
        }

        this.updateNameFeedback();
        this.updateSelectedLine(selectedFile);

        if (this.checkingName) {
            if (System.currentTimeMillis() - this.nameCheckSentAt > NAME_CHECK_TIMEOUT_MILLIS) {
                this.checkingName = false;
                ImageUploader.cancelNameCheck();
                this.setStatus("Keine Antwort vom Server (Namensprüfung).", ChatFormatting.RED);
            } else {
                this.setStatus("Prüfe Namen …", ChatFormatting.YELLOW);
            }
        } else if (ImageUploader.uploadBusy()) {
            this.wasSending = true;
            this.setStatus(ImageUploader.uploadStatusLabel(), ChatFormatting.YELLOW);
        } else if (this.wasSending) {
            this.wasSending = false;
            this.setStatus("Fertig – Antwort im Chat.", ChatFormatting.GREEN);
        }
        String offerError = ImageUploader.consumeOfferError();
        if (offerError != null) {
            this.wasSending = false;
            this.setStatus(offerError, ChatFormatting.RED);
        }
    }

    /** Live name feedback: length counter, red text while invalid. */
    private void updateNameFeedback() {
        String value = this.nameField.getValue();
        String counter = value.length() + "/32";
        if (!counter.equals(this.lastStatusText)) {
            // lastStatusText guards the counter only; status text uses setStatus.
            this.lastStatusText = counter;
            this.nameCounter.setMessage(Component.literal(counter));
        }
        String problem = nameProblem(value);
        this.nameField.setTextColor(problem != null ? 0xFFFF5555 : EditBox.DEFAULT_TEXT_COLOR);
    }

    /** Why the typed name would be rejected, or null when it is usable/empty. */
    private static String nameProblem(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || ImageUploader.sanitize(name) != null) {
            return null;
        }
        if (name.equalsIgnoreCase("all")) {
            return "„all“ ist reserviert.";
        }
        if (name.equals(".") || name.equals("..")) {
            return "„" + name + "“ ist ungültig.";
        }
        return "Nur A–Z, 0–9, . _ - und Leerzeichen.";
    }

    private void applyDerivedName(File file) {
        String derived = ImageUploader.deriveName(file);
        if (derived != null) {
            this.applyingAutofill = true;
            try {
                this.nameField.setValue(derived);
            } finally {
                this.applyingAutofill = false;
            }
        }
    }

    /** "Dateiname" button: take the upload name from the effective source file. */
    private void resetNameFromFile() {
        File source = this.effectiveSourceFile();
        if (source == null) {
            this.setStatus("Datei wählen oder Pfad eingeben.", ChatFormatting.RED);
            return;
        }
        this.nameTouched = false;
        this.applyDerivedName(source);
        this.setStatus("Name übernommen.", ChatFormatting.GREEN);
    }

    /** The file "Weiter" would use right now: typed path wins over the list. */
    private File effectiveSourceFile() {
        String manual = this.pathField.getValue().trim();
        if (!manual.isEmpty()) {
            File typed = new File(manual);
            return typed.isAbsolute() ? typed : new File(this.folder, manual);
        }
        FileList.Entry selected = this.fileList.getSelected();
        return selected != null ? selected.file() : null;
    }

    /** One line naming the effective source (list pick or typed path). */
    private void updateSelectedLine(File selectedFile) {
        String text;
        String manual = this.pathField.getValue().trim();
        if (!manual.isEmpty()) {
            text = "Pfad: " + manual;
        } else if (selectedFile != null) {
            ImageUploader.ImageInfo info = this.infoCache.get(thumbKey(selectedFile));
            String meta = info != null && info.width() > 0
                    ? " · " + info.width() + "×" + info.height() + " · " + ImageUploader.formatBytes(info.bytes())
                    : " · " + ImageUploader.formatBytes(selectedFile.length());
            text = selectedFile.getName() + meta;
        } else {
            text = "Datei wählen oder Pfad eingeben.";
        }
        if (!text.equals(this.lastSelectedText)) {
            this.lastSelectedText = text;
            boolean none = selectedFile == null && manual.isEmpty();
            this.selectedLine.setMessage(this.clipped(text)
                    .withStyle(none ? ChatFormatting.GRAY : ChatFormatting.WHITE));
        }
    }

    private MutableComponent clipped(String text) {
        int maxWidth = this.width - 40;
        if (this.font.width(text) <= maxWidth) {
            return Component.literal(text);
        }
        return Component.literal(this.font.plainSubstrByWidth(text,
                Math.max(10, maxWidth - this.font.width("…"))) + "…");
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if ((event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
                && (this.pathField != null && this.pathField.isFocused()
                || this.nameField != null && this.nameField.isFocused())) {
            this.onUpload();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void removed() {
        super.removed();
        this.thumbEpoch++;
        this.releaseThumbnails();
    }

    /** Registers the refresh icon texture once (see VaultIcons pattern). */
    private static void ensureRefreshRegistered() {
        if (refreshRegistered) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null) return;
        String path = "/assets/" + CloseButton.NAMESPACE + "/textures/gui/menu_refresh.png";
        try (InputStream in = ImageUploadScreen.class.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.warn("Missing Diawars refresh icon {}", path);
                return;
            }
            NativeImage image = NativeImage.read(in);
            client.getTextureManager().register(REFRESH_ICON,
                    new DynamicTexture(() -> "diawars refresh icon", image));
        } catch (Exception e) {
            LOGGER.warn("Could not load Diawars refresh icon {}", path, e.getMessage());
        }
        refreshRegistered = true;
    }

    /** Frees every thumbnail texture created for list rows. */
    private void releaseThumbnails() {
        if (this.minecraft != null) {
            for (Identifier id : this.thumbTextures.values()) {
                this.minecraft.getTextureManager().release(id);
            }
        }
        for (DynamicTexture texture : this.thumbDynamics.values()) {
            texture.close();
        }
        this.thumbTextures.clear();
        this.thumbDynamics.clear();
        this.thumbPending.clear();
    }

    @Override
    public void onClose() {
        this.checkingName = false;
        ImageUploader.cancelNameCheck();
        if (this.parent != null && this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    /** Closes the dialog completely. */
    private void closeDialog() {
        this.checkingName = false;
        ImageUploader.cancelNameCheck();
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(null);
        } else {
            super.onClose();
        }
    }

    /** Returns to the menu this screen was opened from, when available. */
    private void openImageList() {
        if (this.minecraft == null) return;
        this.checkingName = false;
        ImageUploader.cancelNameCheck();
        if (this.parent instanceof MenuImageScreen) {
            this.minecraft.gui.setScreen(this.parent);
        } else {
            this.minecraft.gui.setScreen(new MenuImageScreen(this.parent));
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        // NOTE: do NOT call extractBackground here: the Gui already extracts
        // the screen background before this runs, and extracting it again
        // throws "Can only blur once per frame".
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void refreshList() {
        // Invalidate queued thumbnail jobs from the previous list state so
        // the prepare thread does not decode rows nobody sees anymore.
        this.thumbEpoch++;
        this.thumbPending.clear();
        File previousSelection = this.lastSelectedFile;
        List<File> files = ImageUploader.listImages(this.folder);
        String info = this.folder.isDirectory() ? files.size() + " Bilder" : "Ordner fehlt";
        this.folderLabel.setMessage(Component.literal(shortenFolderText(
                this.folder.getAbsolutePath() + " (" + info + ")")));
        List<FileList.Entry> entries = new ArrayList<>();
        for (File file : files) {
            entries.add(this.fileList.new Entry(this.font, file));
        }
        this.fileList.replaceEntries(entries);
        this.fileList.setScrollAmount(0.0);
        this.lastSelectedFile = null;
        if (previousSelection != null) {
            for (FileList.Entry entry : entries) {
                if (previousSelection.equals(entry.file())) {
                    this.fileList.setSelected(entry);
                    this.lastSelectedFile = previousSelection;
                    break;
                }
            }
        }
        if (!this.folder.isDirectory()) {
            this.emptyLabel.setMessage(Component.literal(
                    "Ordner fehlt. Pfad eingeben oder anderen Ordner wählen."));
            this.emptyLabel.visible = true;
        } else if (files.isEmpty()) {
            this.emptyLabel.setMessage(Component.literal(
                    "Keine Bilder. Dateien kopieren oder Pfad eingeben."));
            this.emptyLabel.visible = true;
        } else {
            this.emptyLabel.visible = false;
        }
        this.updateFolderButtons();
    }

    private void setFolder(File folder) {
        this.folder = folder;
        this.nameTouched = false;
        this.refreshList();
    }

    private void updateFolderButtons() {
        String current = this.folder.getAbsolutePath();
        this.gameFolderButton.active = !current.equals(ImageUploader.getFolder(this.minecraft).getAbsolutePath());
        this.picturesButton.active = !current.equals(ImageUploader.getPicturesFolder().getAbsolutePath());
        this.downloadsButton.active = !current.equals(ImageUploader.getDownloadsFolder().getAbsolutePath());
    }

    private void onUpload() {
        if (this.checkingName) {
            return;
        }
        File source = this.effectiveSourceFile();
        if (source == null) {
            this.setStatus("Datei wählen oder Pfad eingeben.", ChatFormatting.RED);
            return;
        }

        String name = this.nameField.getValue().trim();
        String problem = nameProblem(name);
        if (problem != null) {
            this.setStatus("Ungültiger Name: " + problem, ChatFormatting.RED);
            return;
        }
        String effectiveName;
        try {
            ImageUploader.validateSource(source);
            effectiveName = ImageUploader.resolveName(source, name.isEmpty() ? null : name);
        } catch (Exception e) {
            this.setStatus(e.getMessage(), ChatFormatting.RED);
            return;
        }

        // Check for name conflicts on the server BEFORE going on:
        // only a free, valid name reaches the crop screen; a conflict
        // shows the server's message here and stays on this screen.
        // (The upload itself re-checks every name before anything is sent.)
        final File checkedSource = source;
        final String checkedName = effectiveName;
        this.checkingName = true;
        this.nameCheckSentAt = System.currentTimeMillis();
        boolean started = ImageUploader.requestNameCheck(checkedName, (ok, error) -> {
            this.checkingName = false;
            if (ok) {
                if (this.minecraft != null) {
                    ImageCropScreen crop = new ImageCropScreen(checkedSource, checkedName, this.parent);
                    // Back from the crop screen reopens THIS instance, so
                    // folder/path/name/selection survive the round trip.
                    crop.setUploadScreen(this);
                    this.minecraft.gui.setScreen(crop);
                }
            } else {
                this.setStatus(error != null && !error.isBlank() ? error : "Name vergeben oder ungültig.",
                        ChatFormatting.RED);
            }
        });
        if (!started) {
            this.checkingName = false;
            this.setStatus("Namensprüfung fehlgeschlagen (keine Verbindung).", ChatFormatting.RED);
        } else {
            this.setStatus("Prüfe Namen …", ChatFormatting.YELLOW);
        }
    }

    private void setStatus(String text, ChatFormatting color) {
        this.statusLine.setMessage(this.clipped(text).withStyle(color));
    }

    /** Shortens the folder label from the front so it fits its widget width. */
    private String shortenFolderText(String text) {
        // The label widget stops short of the refresh icon button on its
        // right; shortening to the full screen width let long paths render
        // underneath that button.
        int maxWidth = this.folderLabel != null ? this.folderLabel.getWidth() : this.width - 68;
        if (this.font.width(text) <= maxWidth) {
            return text;
        }
        String tail = text;
        while (tail.length() > 1 && this.font.width("..." + tail) > maxWidth) {
            tail = tail.substring(1);
        }
        return "..." + tail;
    }

    private boolean canSendNow() {
        return this.minecraft.getConnection() != null && ClientPlayNetworking.canSend(ImagePayload.TYPE);
    }

    // ---- lazy row thumbnails + header facts (prepare thread) ----

    private static String thumbKey(File file) {
        return file.getAbsolutePath() + "|" + file.length() + "|" + file.lastModified();
    }

    /**
     * Queues a header probe + 48px thumbnail for a visible row, once per file
     * version. Decoding runs on the single prepare thread; the texture is
     * registered on the client thread and dropped when the epoch moves on
     * (screen removed) or the cache overflows.
     */
    private void requestThumbnail(File file) {
        String key = thumbKey(file);
        if (this.thumbPending.contains(key) || this.thumbTextures.containsKey(key)) {
            return;
        }
        boolean hasInfo = this.infoCache.containsKey(key);
        if (hasInfo && file.length() > ImageUploader.MAX_SOURCE_BYTES) {
            return;
        }
        if (!this.thumbPending.add(key)) {
            return;
        }
        final int epoch = this.thumbEpoch;
        ImageUploader.runBackground(() -> {
            if (epoch != this.thumbEpoch) {
                if (this.minecraft != null) {
                    this.minecraft.execute(() -> this.thumbPending.remove(key));
                }
                return;
            }
            ImageUploader.ImageInfo info = ImageUploader.probeImage(file);
            NativeImage thumb = null;
            if (file.length() <= ImageUploader.MAX_SOURCE_BYTES) {
                try {
                    BufferedImage decoded = ImageIO.read(file);
                    if (decoded != null && decoded.getWidth() > 0 && decoded.getHeight() > 0) {
                        thumb = toThumbnail(decoded);
                    }
                } catch (Exception | OutOfMemoryError ignored) {
                    thumb = null;
                }
            }
            final NativeImage result = thumb;
            if (this.minecraft != null) {
                this.minecraft.execute(() -> {
                    this.thumbPending.remove(key);
                    if (epoch != this.thumbEpoch) {
                        if (result != null) result.close();
                        return;
                    }
                    this.infoCache.put(key, info);
                    if (result == null) {
                        return;
                    }
                    Identifier id = Identifier.fromNamespaceAndPath(CloseButton.NAMESPACE,
                            "upload_thumb/" + (++this.nextThumbId));
                    DynamicTexture texture = new DynamicTexture(() -> "diawars upload thumb", result);
                    this.minecraft.getTextureManager().register(id, texture);
                    this.thumbTextures.put(key, id);
                    this.thumbDynamics.put(key, texture);
                    while (this.thumbTextures.size() > MAX_THUMBNAILS) {
                        Iterator<Map.Entry<String, Identifier>> it = this.thumbTextures.entrySet().iterator();
                        Map.Entry<String, Identifier> oldest = it.next();
                        it.remove();
                        this.minecraft.getTextureManager().release(oldest.getValue());
                        DynamicTexture evicted = this.thumbDynamics.remove(oldest.getKey());
                        if (evicted != null) evicted.close();
                    }
                });
            } else if (result != null) {
                result.close();
            }
        });
    }

    /** Centre-crops to a square, scales to 48px and wraps it as a NativeImage. */
    private static NativeImage toThumbnail(BufferedImage decoded) throws Exception {
        int side = Math.min(decoded.getWidth(), decoded.getHeight());
        int x0 = (decoded.getWidth() - side) / 2;
        int y0 = (decoded.getHeight() - side) / 2;
        BufferedImage square = new BufferedImage(48, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = square.createGraphics();
        try {
            g.drawImage(decoded, 0, 0, 48, 48, x0, y0, x0 + side, y0 + side, null);
        } finally {
            g.dispose();
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        if (!ImageIO.write(square, "png", png)) {
            return null;
        }
        return NativeImage.read(new ByteArrayInputStream(png.toByteArray()));
    }

    private final class FileList extends ObjectSelectionList<FileList.Entry> {
        FileList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, LIST_ITEM_HEIGHT);
        }

        final class Entry extends ObjectSelectionList.Entry<FileList.Entry> {
            private final Font font;
            private final File file;

            Entry(Font font, File file) {
                this.font = font;
                this.file = file;
            }

            File file() {
                return this.file;
            }

            @Override
            public Component getNarration() {
                return Component.literal(this.file.getName());
            }

            @Override
            public boolean mouseClicked(MouseButtonEvent event, boolean doubleClicked) {
                boolean handled = super.mouseClicked(event, doubleClicked);
                if (handled && doubleClicked && event.button() == 0) {
                    ImageUploadScreen.this.onUpload();
                }
                return handled;
            }

            @Override
            public void extractContent(GuiGraphicsExtractor extractor, int x, int y, boolean hovered, float partialTick) {
                // NOTE: use the entry's own content coords like vanilla does;
                // the x/y parameters are not the row position.
                ImageUploadScreen.this.requestThumbnail(this.file);
                int contentX = this.getContentX();
                int contentY = this.getContentY();
                int textX = contentX + THUMB_SIZE + 6;
                int availW = Math.max(10, this.getContentWidth() - THUMB_SIZE - 10);
                String rowKey = thumbKey(this.file);
                Identifier thumb = ImageUploadScreen.this.thumbTextures.get(rowKey);
                if (thumb != null) {
                    extractor.blit(RenderPipelines.GUI_TEXTURED, thumb,
                            contentX + 2, contentY + 2, 0.0F, 0.0F, THUMB_SIZE, THUMB_SIZE, 48, 48, 48, 48);
                } else {
                    extractor.fill(contentX + 2, contentY + 2,
                            contentX + 2 + THUMB_SIZE, contentY + 2 + THUMB_SIZE, 0xFF333333);
                    extractor.centeredText(this.font, Component.literal("?"),
                            contentX + 2 + THUMB_SIZE / 2, contentY + 2 + (THUMB_SIZE - this.font.lineHeight) / 2,
                            0xFFAAAAAA);
                }
                extractor.text(this.font, Component.literal(shortenToFit(this.file.getName(), availW)),
                        textX, contentY + 4, hovered ? 0xFFFFFFA0 : 0xFFFFFFFF);
                ImageUploader.ImageInfo info = ImageUploadScreen.this.infoCache.get(rowKey);
                String meta = info != null && info.width() > 0
                        ? info.format() + " · " + info.width() + "×" + info.height()
                                + " · " + ImageUploader.formatBytes(info.bytes())
                        : ImageUploader.formatBytes(this.file.length());
                extractor.text(this.font, Component.literal(shortenToFit(meta, availW)),
                        textX, contentY + 17, 0xFFAAAAAA);
            }

            /** Cuts text with "..." so it stays inside the list row. */
            private String shortenToFit(String text, int maxWidth) {
                if (this.font.width(text) <= maxWidth) {
                    return text;
                }
                // Binary search the longest fitting prefix (the old loop
                // re-measured the whole string per removed character).
                int lo = 1;
                int hi = text.length();
                while (lo < hi) {
                    int mid = (lo + hi + 1) / 2;
                    if (this.font.width(text.substring(0, mid) + "...") <= maxWidth) {
                        lo = mid;
                    } else {
                        hi = mid - 1;
                    }
                }
                return text.substring(0, lo) + "...";
            }
        }
    }
}

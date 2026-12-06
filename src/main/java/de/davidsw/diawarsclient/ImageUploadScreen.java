package de.davidsw.diawarsclient;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Lets the player pick an image from the local file system and upload it to
 * the Diawars server as a chunked {@code diawars:image} payload.
 *
 * <p>Files can be chosen from the {@code diawars-images} folder inside the
 * game directory (refreshable list) or via an arbitrary path typed into the
 * path field. The upload name defaults to the file name and can be edited.
 * Splitting into a grid happens on the next screen (see ImageCropScreen).
 * Opened from the server (images menu upload button, {@code /image upload}).
 */
public class ImageUploadScreen extends Screen {
    private static final int LIST_ITEM_HEIGHT = 20;
    private static final int FIELD_HEIGHT = 20;
    /** How long the server name check on "Weiter" may go unanswered. */
    private static final long NAME_CHECK_TIMEOUT_MILLIS = 15_000;

    private File folder;
    private FileList fileList;
    private EditBox pathField;
    private EditBox nameField;
    private Button uploadButton;
    private Button backButton;
    private Button gameFolderButton;
    private Button picturesButton;
    private Button downloadsButton;
    private StringWidget folderLabel;
    private StringWidget statusLine;
    private File lastSelectedFile;
    private boolean nameTouched;
    private boolean applyingAutofill;
    /** True while the server name check on "Weiter" is in flight. */
    private boolean checkingName;
    /** When the current name check was sent (see NAME_CHECK_TIMEOUT_MILLIS). */
    private long nameCheckSentAt;
    private Screen parent;

    public void setParent(Screen parent) {
        this.parent = parent;
    }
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
        super(Component.literal("Bilder hochladen"));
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
        this.picturesButton = Button.builder(Component.literal("Bilder"),
                button -> this.setFolder(ImageUploader.getPicturesFolder()))
                .bounds(presetX + presets[0] + presets[3], 28, presets[1], 20).build();
        this.downloadsButton = Button.builder(Component.literal("Downloads"),
                button -> this.setFolder(ImageUploader.getDownloadsFolder()))
                .bounds(presetX + presets[0] + presets[3] + presets[1] + presets[3], 28, presets[2], 20).build();
        this.addRenderableWidget(this.gameFolderButton);
        this.addRenderableWidget(this.picturesButton);
        this.addRenderableWidget(this.downloadsButton);

        this.folderLabel = new StringWidget(margin, 52, this.width - margin * 2, 12,
                Component.literal("Ordner: ..."), this.font);
        this.addRenderableWidget(this.folderLabel);

        int listTop = 66;
        int listBottom = this.height - 108;
        this.fileList = new FileList(this.minecraft, this.width, listBottom - listTop, listTop);
        this.addRenderableWidget(this.fileList);

        int y = this.height - 100;
        this.addRenderableWidget(new StringWidget(margin, y, this.width - margin * 2, 10,
                Component.literal("Eigener Pfad (optional, sonst Auswahl aus der Liste):"), this.font));
        y += 12;
        String home = System.getProperty("user.home");
        String examplePath = new File(home, "Bild.png").getAbsolutePath();
        this.pathField = new EditBox(this.font, margin, y, this.width - margin * 2, FIELD_HEIGHT,
                Component.literal("Pfad"));
        this.pathField.setMaxLength(260);
        this.pathField.setHint(Component.literal("z. B. " + examplePath));
        this.pathField.setValue(savedPath);
        this.addRenderableWidget(this.pathField);
        y += 24;
        this.addRenderableWidget(new StringWidget(margin, y + 4, 50, 12,
                Component.literal("Name:"), this.font));
        this.nameField = new EditBox(this.font, margin + 54, y, this.width - margin * 2 - 54, FIELD_HEIGHT,
                Component.literal("Name"));
        this.nameField.setMaxLength(32);
        this.nameField.setHint(Component.literal("Dateiname auf dem Server"));
        this.nameField.setValue(savedName);
        this.nameField.setResponder(value -> {
            if (!this.applyingAutofill) {
                this.nameTouched = true;
            }
        });
        this.nameTouched = savedNameTouched;
        this.addRenderableWidget(this.nameField);
        y += 20;
        this.statusLine = new StringWidget(margin, y, this.width - margin * 2, 12,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.statusLine);

        // Scale the button row down on narrow GUI widths (see UiFit).
        int buttonCount = 2;
        int[] widths = new int[buttonCount];
        java.util.Arrays.fill(widths, 110);
        int[] buttons = UiFit.fit(widths, 8, this.width - 20, 30, 4);
        int rowWidth = 0;
        for (int i = 0; i < buttonCount; i++) rowWidth += buttons[i];
        rowWidth += buttons[buttonCount] * (buttonCount - 1);
        int buttonX = (this.width - rowWidth) / 2;
        int buttonY = this.height - 30;
        int cursor = buttonX;
        // back (Zurück -> image list)
        this.backButton = Button.builder(Component.literal("Zurück"),
                button -> this.openImageList())
                .bounds(cursor, buttonY, buttons[0], 20).build();
        this.addRenderableWidget(this.backButton);
        cursor += buttons[0] + buttons[buttonCount];
        this.uploadButton = Button.builder(Component.literal("Weiter"),
                button -> this.onUpload())
                .bounds(cursor, buttonY, buttons[buttonCount - 1], 20).build();
        this.addRenderableWidget(this.uploadButton);
        // Close lives in the upper-left corner as an X; see CloseButton.
        this.addRenderableWidget(CloseButton.create(b -> this.closeDialog()));

        this.refreshList();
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
                String derived = ImageUploader.deriveName(selectedFile);
                if (derived != null) {
                    this.applyingAutofill = true;
                    try {
                        this.nameField.setValue(derived);
                    } finally {
                        this.applyingAutofill = false;
                    }
                }
            }
        } else if (selectedFile == null) {
            this.lastSelectedFile = null;
        }

        if (this.checkingName) {
            if (System.currentTimeMillis() - this.nameCheckSentAt > NAME_CHECK_TIMEOUT_MILLIS) {
                this.checkingName = false;
                ImageUploader.cancelNameCheck();
                this.setStatus("Fehler: Der Server antwortet nicht (Namensprüfung).", ChatFormatting.RED);
            } else {
                this.setStatus("Prüfe Namen ...", ChatFormatting.YELLOW);
            }
        } else if (ImageUploader.isCheckingNames()) {
            this.wasSending = true;
            this.setStatus("Prüfe Namen der Aufteilung ...", ChatFormatting.YELLOW);
        } else {
            int segments = ImageUploader.batchSegmentCount();
            String batchSuffix = segments > 0 ? " (Teil " + ImageUploader.batchCurrentSegment() + "/" + segments + ")" : "";
            if (ImageUploader.isWaitingForAccept()) {
                this.wasSending = true;
                this.setStatus("Warte auf Server ..." + (segments > 0 ? batchSuffix : " (Umfang wird vereinbart)"), ChatFormatting.YELLOW);
            } else if (ImageUploader.hasQueued()) {
                this.wasSending = true;
                this.setStatus("Sende" + batchSuffix + " (" + ImageUploader.queuedCount() + " Teile übrig)", ChatFormatting.YELLOW);
            } else if (segments > 0) {
                this.wasSending = true;
                this.setStatus("Sende" + batchSuffix + " ...", ChatFormatting.YELLOW);
            } else if (this.wasSending) {
                this.wasSending = false;
                this.setStatus("Fertig! Die Antwort des Servers kommt im Chat.", ChatFormatting.GREEN);
            }
        }
        String offerError = ImageUploader.consumeOfferError();
        if (offerError != null) {
            this.wasSending = false;
            this.setStatus("Fehler: " + offerError, ChatFormatting.RED);
        }
    }

    @Override
    public void onClose() {
        // A late server answer must not pull the user onto the crop screen.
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
        List<File> files = ImageUploader.listImages(this.folder);
        String info = this.folder.isDirectory() ? files.size() + " Bilder" : "Ordner fehlt";
        this.folderLabel.setMessage(Component.literal(shortenFolderText(
                this.folder.getAbsolutePath() + " (" + info + ")")));
        List<FileList.Entry> entries = new ArrayList<>();
        for (File file : files) {
            entries.add(new FileList.Entry(this.font, file));
        }
        this.fileList.replaceEntries(entries);
        this.fileList.setScrollAmount(0.0);
        this.lastSelectedFile = null;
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
        String manual = this.pathField.getValue().trim();
        File source;
        if (!manual.isEmpty()) {
            File typed = new File(manual);
            source = typed.isAbsolute() ? typed : new File(this.folder, manual);
        } else {
            FileList.Entry selected = this.fileList.getSelected();
            if (selected == null) {
                this.setStatus("Fehler: Wähle zuerst eine Datei aus der Liste oder gib einen Pfad ein.", ChatFormatting.RED);
                return;
            }
            source = selected.file();
        }

        String name = this.nameField.getValue().trim();
        String effectiveName;
        try {
            ImageUploader.validateSource(source);
            effectiveName = ImageUploader.resolveName(source, name.isEmpty() ? null : name);
        } catch (Exception e) {
            this.setStatus("Fehler: " + e.getMessage(), ChatFormatting.RED);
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
                    this.minecraft.gui.setScreen(new ImageCropScreen(checkedSource, checkedName, this.parent));
                }
            } else {
                this.setStatus("Fehler: " + (error != null && !error.isBlank() ? error : "Der Name ist bereits vergeben oder ungültig."),
                        ChatFormatting.RED);
            }
        });
        if (!started) {
            this.checkingName = false;
            this.setStatus("Fehler: Der Name konnte nicht geprüft werden (keine Verbindung?).", ChatFormatting.RED);
        } else {
            this.setStatus("Prüfe Namen ...", ChatFormatting.YELLOW);
        }
    }

    private void setStatus(String text, ChatFormatting color) {
        this.statusLine.setMessage(Component.literal(text).withStyle(color));
    }

    /** Shortens the folder label from the front so it fits the screen width. */
    private String shortenFolderText(String text) {
        int maxWidth = this.width - 40;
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

    private static final class FileList extends ObjectSelectionList<FileList.Entry> {
        FileList(Minecraft minecraft, int width, int height, int y) {
            super(minecraft, width, height, y, LIST_ITEM_HEIGHT);
        }

        static final class Entry extends ObjectSelectionList.Entry<FileList.Entry> {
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
            public void extractContent(GuiGraphicsExtractor extractor, int x, int y, boolean hovered, float partialTick) {
                // NOTE: use the entry's own content coords like vanilla does;
                // the x/y parameters are not the row position.
                extractor.text(this.font, Component.literal(shortenToFit(this.file.getName())),
                        this.getContentX() + 2, this.getContentY() + 6, hovered ? 0xFFFFFFA0 : 0xFFFFFFFF);
            }

            /** Cuts the file name with "..." so it stays inside the list. */
            private String shortenToFit(String name) {
                int maxWidth = this.getContentWidth() - 4;
                if (this.font.width(name) <= maxWidth) {
                    return name;
                }
                while (name.length() > 1 && this.font.width(name + "...") > maxWidth) {
                    name = name.substring(0, name.length() - 1);
                }
                return name + "...";
            }
        }
    }
}

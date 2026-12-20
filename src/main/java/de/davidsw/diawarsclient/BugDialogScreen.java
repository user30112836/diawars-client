package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Server-requested bug dialog — the "Bug melden" main-menu buttons open this
 * screen: a description field plus a screenshot checkbox (pre-checked: the
 * screenshot is usually taken). On submit the screen sends description and
 * checkbox to {@code diawars:bug_submit} via the loader-injected
 * {@link SubmitSender} (see {@link BugSubmitPayload}); the server creates the
 * bug and requests the screenshot through {@code diawars:screenshot} when
 * chosen. Enter submits, Esc cancels.
 *
 * <p>The dialog JSON ({@code {"descriptionMax": 240}}) comes from the
 * {@code diawars:bug_dialog} payload. Unlike the player report, a bug without
 * a description is meaningless, so Senden stays disabled while the field is
 * blank.</p>
 */
public class BugDialogScreen extends Screen {
    private static final Gson GSON = new Gson();
    private static final int FIELD_HEIGHT = 20;

    /** Sends the submit JSON on the bug_submit channel; false = dropped. */
    public interface SubmitSender {
        boolean send(String json);
    }

    private static volatile SubmitSender submitSender;

    public static void initSubmitSender(SubmitSender sender) {
        submitSender = sender;
    }

    private final int descriptionMax;

    private EditBox descriptionBox;
    private Checkbox screenshotBox;
    private Button sendButton;
    private Screen parent;

    public void setParent(Screen parent) {
        this.parent = parent;
    }

    /**
     * Parses the {@code diawars:bug_dialog} JSON document and builds the
     * screen, or returns null when the payload is broken (then the dialog
     * simply does not open).
     */
    public static BugDialogScreen parseOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc == null) {
                return null;
            }
            int descriptionMax = doc.has("descriptionMax") && doc.get("descriptionMax").getAsJsonPrimitive().isNumber()
                    ? doc.get("descriptionMax").getAsInt() : 200;
            return new BugDialogScreen(descriptionMax);
        } catch (Exception e) {
            return null;
        }
    }

    private BugDialogScreen(int descriptionMax) {
        super(Component.literal("Bug melden"));
        this.descriptionMax = Math.max(1, descriptionMax);
    }

    @Override
    protected void init() {
        int margin = 20;
        // init() re-runs on resize: keep typed text / checkbox state.
        String savedDescription = this.descriptionBox != null ? this.descriptionBox.getValue() : "";
        boolean savedShot = this.screenshotBox == null || this.screenshotBox.selected();

        this.addRenderableWidget(new StringWidget(margin, scaledY(40), this.width - margin * 2, 10,
                Component.literal("Beschreibe den Fehler"), this.font));
        this.descriptionBox = new EditBox(this.font, margin, scaledY(56), this.width - margin * 2, FIELD_HEIGHT,
                Component.literal(""));
        this.descriptionBox.setMaxLength(this.descriptionMax);
        this.descriptionBox.setValue(savedDescription);
        this.descriptionBox.setHint(Component.literal("Was funktioniert nicht?"));
        this.descriptionBox.setResponder(value -> this.updateSendButton());
        this.addRenderableWidget(this.descriptionBox);

        this.screenshotBox = Checkbox.builder(Component.literal("Screenshot anhängen"), this.font)
                .pos(margin, scaledY(82))
                .selected(savedShot)
                .build();
        this.addRenderableWidget(this.screenshotBox);

        int[] row = UiFit.fit(new int[]{110}, 8, Math.max(40, this.width - 40), 60, 4);
        int buttonX = (this.width - row[0]) / 2;
        int buttonY = this.height - 30;
        this.sendButton = Button.builder(Component.literal("Senden"),
                button -> this.onSubmit()).bounds(buttonX, buttonY, row[0], 20).build();
        this.addRenderableWidget(this.sendButton);
        // Back lives in the upper-left corner as an icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createBack(
                button -> MenuScreens.openClientMenu(this.minecraft, this.parent)));
        // Close lives in the upper-right corner as a close icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createClose());

        this.updateSendButton();
        this.setInitialFocus(this.descriptionBox);
    }

    private void updateSendButton() {
        if (this.sendButton != null && this.descriptionBox != null) {
            this.sendButton.active = !this.descriptionBox.getValue().isBlank();
        }
    }

    @Override
    public void tick() {
        this.updateSendButton();
    }

    private void onSubmit() {
        String description = this.descriptionBox.getValue().trim();
        if (description.isEmpty()) {
            return;
        }
        JsonObject doc = new JsonObject();
        doc.addProperty("description", description);
        doc.addProperty("shot", this.screenshotBox.selected());
        try {
            if (this.submitSender != null) {
                this.submitSender.send(doc.toString());
            }
        } catch (Exception e) {
            LogUtils.getLogger().warn("Failed to send bug submit.", e);
        }
        this.onClose();
    }

    /** Compresses the fixed dialog layout on short screens (send row stays at the bottom). */
    private int scaledY(int baseY) {
        double available = Math.max(20, this.height - 30 - 40);
        double scale = Math.min(1.0, Math.max(0.5, available / 62.0));
        return 40 + (int) ((baseY - 40) * scale);
    }

    @Override
        public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
            // Enter on a focused checkbox toggles it; Enter submits only via
            // the (enabled) send button path.
            if (this.getFocused() instanceof Checkbox) {
                return super.keyPressed(event);
            }
            if (this.sendButton != null && this.sendButton.active) {
                this.onSubmit();
                return true;
            }
            return super.keyPressed(event);
        }
        return super.keyPressed(event);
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
        // NOTE: do NOT call extractBackground here, see ImageUploadScreen.
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

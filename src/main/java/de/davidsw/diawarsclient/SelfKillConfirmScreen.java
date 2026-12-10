package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * Confirmation dialog for the Self-kill button in the client menu.
 *
 * <p>Without this dialog a single click on the menu button kills the player.
 * The menu action is held here until the player confirms it; cancelling via
 * the upper-left back arrow (or Esc) only returns to the menu. The server
 * still checks the fight state when
 * the action finally arrives.</p>
 */
public class SelfKillConfirmScreen extends Screen {
    private static final List<String> WARNING = List.of(
            "Möchtest du dich wirklich selbst killen?",
            "Nur verwenden, wenn du feststeckst. Im Kampf ist",
            "Self-kill deaktiviert - der Server lehnt es dann ab."
    );

    private final Screen parent;
    private final JsonObject action;

    public SelfKillConfirmScreen(Screen parent, JsonObject action) {
        super(Component.literal("Self-kill bestätigen"));
        this.parent = parent;
        this.action = action.deepCopy();
    }

    @Override
    protected void init() {
        this.clearWidgets();
        int[] row = UiFit.fit(new int[]{130}, 8, Math.max(40, this.width - 40), 60, 4);
        int x = (this.width - row[0]) / 2;
        int y = this.height - 30;
        this.addRenderableWidget(Button.builder(Component.literal("Ja, selbst killen"),
                button -> this.confirm()).bounds(x, y, row[0], 20).build());
        // Back lives in the upper-left corner as an icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createBack(button -> this.onClose()));
        // Close lives in the upper-right corner as a close icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createClose());
    }

    private void confirm() {
        MenuCache.action(this.action);
        this.onClose();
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
        int y = 52;
        for (String line : WARNING) {
            extractor.centeredText(this.font, Component.literal(cut(line, this.width - 40)),
                    this.width / 2, y, 0xFFFFAA55);
            y += 14;
        }
    }

    private String cut(String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (this.font.width(text) <= maxWidth) return text;
        int dots = this.font.width("…");
        return this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - dots)) + "…";
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

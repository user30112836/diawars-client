package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The standard confirmation dialog: yellow message lines, one confirm
 * button and the back arrow to the parent. A confirmation either sends a
 * server menu action (vault/event actions) or runs a local callback
 * (client-only resets).
 */
public class MenuVaultConfirmScreen extends MenuBaseScreen {
    private final String message;
    private final String confirmLabel;
    private final JsonObject action;
    private final Runnable onConfirm;
    private final List<String> lines = new ArrayList<>();

    public MenuVaultConfirmScreen(Screen parent, String title, String message, String confirmLabel, JsonObject action) {
        super(title, parent);
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.action = action;
        this.onConfirm = null;
    }

    /** Confirmation for a purely client-side action (runs locally, no server action). */
    public MenuVaultConfirmScreen(Screen parent, String title, String message, String confirmLabel, Runnable onConfirm) {
        super(title, parent);
        this.message = message;
        this.confirmLabel = confirmLabel;
        this.action = null;
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        this.lines.addAll(Arrays.asList(message.split("\n", -1)));

        int w = Math.min(320, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int[] fit = UiFit.fit(new int[] { w / 2 }, 8, w, 60, 4);
        int y = this.height - 34;
        int bx = x + (w - fit[0]) / 2;
        this.addRenderableWidget(Button.builder(Component.literal(cut(confirmLabel, fit[0] - 10)),
            p -> {
                if (action != null) {
                    MenuCache.action(action);
                }
                if (onConfirm != null) {
                    onConfirm.run();
                }
                this.onClose();
            }).bounds(bx, y, fit[0], 20).build());
        addBackButton(y);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        int y = 52;
        for (String text : lines) {
            extractor.centeredText(this.font, Component.literal(cut(text, this.width - margin * 2)),
                this.width / 2, y, 0xFFFFAA55);
            y += 14;
        }
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}

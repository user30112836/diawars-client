package de.davidsw.diawarsclient;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Base for client menu GUI screens. */
public abstract class MenuBaseScreen extends Screen {
    protected final Screen parent;
    protected final int margin = 20;

    protected MenuBaseScreen(String title, Screen parent) {
        super(Component.literal(title));
        this.parent = parent;
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        boolean result = super.mouseClicked(event, doubleClick);
        if (this.getFocused() instanceof Button) {
            this.setFocused(null);
        }
        return result;
    }

    @Override
    public void onClose() {
        if (this.parent != null && this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    protected void openChild(Screen child) {
        if (this.minecraft != null) {
            this.minecraft.gui.setScreen(child);
        }
    }

    protected void addBackButton(int y) {
        int width = Math.min(120, this.width - margin * 2);
        int x = (this.width - width) / 2;
        this.addRenderableWidget(Button.builder(Component.literal(this.parent == null ? "Schließen" : "Zurück"),
                b -> this.onClose()).bounds(x, y, width, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

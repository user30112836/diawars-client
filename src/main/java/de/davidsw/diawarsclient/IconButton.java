package de.davidsw.diawarsclient;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Square button with the normal Minecraft button sprite and a custom
 * texture icon (centred, no text label). Keeps the button's click handling
 * and accessible label, and shows that label as a tooltip on hover (the
 * icon alone usually doesn't say what the button does); callers can still
 * override it with {@link #setTooltip}. The obvious back/close icons are
 * the exception — {@link CloseButton} clears their tooltip again.
 */
public final class IconButton extends Button {
    /** Texture edge length (square icon). */
    private static final int TEX_SIZE = 32;
    /** Padding around the icon inside the button. */
    private static final int PAD = 2;

    private final Identifier icon;
    private final int iconSize;

    public IconButton(int x, int y, int width, int height, Component message, OnPress press, Identifier icon, int iconSize) {
        super(x, y, width, height, message, press, DEFAULT_NARRATION);
        this.icon = icon;
        this.iconSize = iconSize;
        if (message != null && !message.getString().isBlank()) {
            this.setTooltip(Tooltip.create(message));
        }
    }

    /** Square icon button; icon fills the button minus {@link #PAD}. */
    public IconButton(int x, int y, int size, Component message, OnPress press, Identifier icon) {
        this(x, y, size, size, message, press, icon, size - PAD * 2);
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        extractDefaultSprite(extractor); // normal Minecraft button chrome
        if (this.icon == null) return;
        int size = Math.max(1, Math.min(this.iconSize, Math.min(this.getWidth() - PAD * 2, this.getHeight() - PAD * 2)));
        int ix = this.getX() + (this.getWidth() - size) / 2;
        int iy = this.getY() + (this.getHeight() - size) / 2;
        extractor.blit(RenderPipelines.GUI_TEXTURED, this.icon, ix, iy, 0.0F, 0.0F, size, size, TEX_SIZE, TEX_SIZE, TEX_SIZE, TEX_SIZE);
    }
}

package de.davidsw.diawarsclient;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/** Base for client menu GUI screens. */
public abstract class MenuBaseScreen extends Screen {
    protected final Screen parent;
    protected final int margin = 20;
    protected final List<IconEntry> iconEntries = new ArrayList<>();

    protected record IconEntry(Button button, ItemStack icon) {}

    protected MenuBaseScreen(String title, Screen parent) {
        super(Component.literal(title));
        this.parent = parent;
    }

    /**
     * Pressing the configured menu key while a menu screen is open closes the
     * whole menu back to the game (the tick-side opener in
     * {@link MenuKeyBinding#tick} only sees presses with no screen open).
     * Checked after {@code super} so focused widgets (text fields, buttons)
     * keep consuming their keys first.
     */
    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        boolean handled = super.keyPressed(event);
        if (!handled && MenuKeyBinding.matches(event)) {
            closeToGame();
            return true;
        }
        return handled;
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        // Keep keyboard focus on the clicked button: clearing it defeats
        // Space/Enter activation and the focus ring after any click.
        return super.mouseClicked(event, doubleClick);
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

    /**
     * Adds the upper-right {@link CloseButton close} icon (always) plus, when
     * there is a parent, an upper-left {@link CloseButton back} icon. Replaces
     * the old bottom "Schließen"/"Zurück" buttons. {@code y} is ignored; both
     * icons live in the top corners.
     */
    protected void addBackButton(int y) {
        addCloseButton();
        if (this.parent == null) {
            return;
        }
        this.addRenderableWidget(CloseButton.createBack(b -> this.onClose()));
    }

    /** Adds the small close icon in the upper-right corner. */
    protected void addCloseButton() {
        this.addRenderableWidget(CloseButton.createClose());
    }

    /** Closes the whole menu straight back to the game (not just one level). */
    public void closeToGame() {
        CloseButton.closeToGame();
    }

    protected Button addIconButton(Button button, String icon) {
        this.addRenderableWidget(button);
        this.iconEntries.add(new IconEntry(button, iconOf(icon)));
        return button;
    }

    protected void clearIcons() {
        this.iconEntries.clear();
    }

    protected static ItemStack iconOf(String icon) {
        if (icon == null || icon.isBlank()) return ItemStack.EMPTY;
        try {
            Identifier id = Identifier.fromNamespaceAndPath("minecraft", icon.toLowerCase(java.util.Locale.ROOT));
            return BuiltInRegistries.ITEM.getOptional(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
        } catch (Exception e) {
            return ItemStack.EMPTY;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        for (IconEntry entry : iconEntries) {
            if (entry.icon().isEmpty()) continue;
            Button b = entry.button();
            extractor.item(entry.icon(), b.getX() + 4, b.getY() + 2);
        }
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

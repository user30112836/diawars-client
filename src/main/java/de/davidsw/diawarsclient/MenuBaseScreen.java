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

    /**
     * Adds the upper-left {@link CloseButton close X} (always) plus, when
     * there is a parent, a bottom "Zurück" button at {@code y}. Replaces
     * the old bottom "Schließen" button; a screen with no parent only gets
     * the X.
     */
    protected void addBackButton(int y) {
        addCloseButton();
        if (this.parent == null) {
            return;
        }
        int width = Math.max(1, Math.min(120, this.width - margin * 2));
        int x = (this.width - width) / 2;
        this.addRenderableWidget(Button.builder(Component.literal("Zurück"),
                b -> this.onClose()).bounds(x, y, width, 20).build());
    }

    /** Adds the small X close button in the upper-left corner. */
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

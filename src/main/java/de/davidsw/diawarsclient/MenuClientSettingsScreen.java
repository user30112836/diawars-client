package de.davidsw.diawarsclient;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Client-side submenu for configuring the menu itself.
 *
 * <p>Currently only one option: use the inventory menu instead of the
 * client-mod menu when opening the main menu. Persisted via
 * {@link MenuPreferences}.
 *
 * <p>Aspect-ratio safe: centered, width capped, label clipped with
 * plainSubstrByWidth, widgets re-added on init()/rebuild.
 */
public class MenuClientSettingsScreen extends MenuBaseScreen {
    private static final int BUTTON_HEIGHT = 20;
    private static final String TOGGLE_LABEL = "Inventar-Menü statt Client-Mod-Menü verwenden";

    public MenuClientSettingsScreen(Screen parent) {
        super("Menü-Einstellungen", parent);
    }

    @Override
    protected void init() {
        rebuild();
    }

    private void rebuild() {
        this.clearWidgets();
        this.clearIcons();

        int buttonWidth = Math.max(1, Math.min(220, this.width - margin * 2));
        int x = (this.width - buttonWidth) / 2;

        boolean on = MenuPreferences.useInventoryMenu();
        String text = TOGGLE_LABEL + ": " + (on ? "An" : "Aus");

        Button toggle = Button.builder(
                        Component.literal(cut(text, Math.max(0, buttonWidth - 10))),
                        press -> {
                            MenuPreferences.setUseInventoryMenu(!MenuPreferences.useInventoryMenu());
                            rebuild();
                        })
                .bounds(x, this.height / 2 - BUTTON_HEIGHT / 2, buttonWidth, BUTTON_HEIGHT)
                .build();
        this.addRenderableWidget(toggle);

        addBackButton(this.height - 34);
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (maxWidth <= 0) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }
}

package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side submenu for configuring the menu itself.
 *
 * <p>Options: use the inventory menu instead of the client-mod menu when
 * opening the main menu, what a fresh menu open shows (resume the last
 * screen of the session or a fixed main-menu tab; both
 * {@link MenuPreferences}), and the key that opens the menu
 * ({@link MenuKeyBinding} — the same binding as in the vanilla control
 * settings). Persisted via {@link MenuPreferences} / vanilla
 * {@code options.txt} respectively.</p>
 *
 * <p>Aspect-ratio safe: centered, width capped, label clipped with
 * plainSubstrByWidth, widgets re-added on init()/rebuild.</p>
 */
public class MenuClientSettingsScreen extends MenuBaseScreen {
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_GAP = 6;
    private static final String TOGGLE_LABEL = "Inventar-Menü statt Client-Mod-Menü verwenden";
    private static final String START_LABEL = "Beim Öffnen";
    private static final String KEY_LABEL = "Menü-Taste";
    private static final String RESET_LABEL = "Standardtaste wiederherstellen";
    /** Ignore capture events right after arming (the arming click/release). */
    private static final long CAPTURE_GUARD_MILLIS = 250;

    private boolean listening;
    private long listeningSince;
    private int hintY = -1;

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
        int totalHeight = BUTTON_HEIGHT * 4 + ROW_GAP * 3;
        int y = Math.max(30, this.height / 2 - totalHeight / 2);
        hintY = y + totalHeight + 8;

        boolean on = MenuPreferences.useInventoryMenu();
        String text = TOGGLE_LABEL + ": " + (on ? "An" : "Aus");

        Button toggle = Button.builder(
                        Component.literal(cut(text, Math.max(0, buttonWidth - 10))),
                        press -> {
                            MenuPreferences.setUseInventoryMenu(!MenuPreferences.useInventoryMenu());
                            rebuild();
                        })
                .bounds(x, y, buttonWidth, BUTTON_HEIGHT)
                .build();
        this.addRenderableWidget(toggle);

        MenuPreferences.StartMode startMode = MenuPreferences.startMode();
        String startText = START_LABEL + ": " + startMode.label;
        Button startButton = Button.builder(
                        Component.literal(cut(startText, Math.max(0, buttonWidth - 10))),
                        press -> {
                            MenuPreferences.setStartMode(MenuPreferences.startMode().next());
                            rebuild();
                        })
                .bounds(x, y + BUTTON_HEIGHT + ROW_GAP, buttonWidth, BUTTON_HEIGHT)
                .build();
        this.addRenderableWidget(startButton);

        String keyText = KEY_LABEL + ": " + (listening
                ? "Bitte Taste drücken …"
                : MenuKeyBinding.isUnbound() ? "Nicht gebunden" : MenuKeyBinding.displayName());
        Button keyButton = Button.builder(
                        Component.literal(cut(keyText, Math.max(0, buttonWidth - 10))),
                        press -> {
                            listening = true;
                            listeningSince = System.currentTimeMillis();
                            rebuild();
                        })
                .bounds(x, y + BUTTON_HEIGHT * 2 + ROW_GAP * 2, buttonWidth, BUTTON_HEIGHT)
                .build();
        this.addRenderableWidget(keyButton);

        Button reset = Button.builder(
                        Component.literal(cut(RESET_LABEL, Math.max(0, buttonWidth - 10))),
                        press -> {
                            MenuKeyBinding.resetToDefault();
                            rebuild();
                        })
                .bounds(x, y + BUTTON_HEIGHT * 3 + ROW_GAP * 3, buttonWidth, BUTTON_HEIGHT)
                .build();
        // AbstractWidget.active is a public field; Button.Builder has no active() in 26.2.
        if (MenuKeyBinding.isUnbound() || MenuKeyBinding.isDefault()) {
            reset.active = false;
        }
        this.addRenderableWidget(reset);

        addBackButton(this.height - 34);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        if (hintY < 0) {
            return;
        }
        String hint = listening
                ? "Taste oder Maustaste drücken · ESC = entbinden"
                : "Auch in den Minecraft-Steuerungseinstellungen änderbar";
        extractor.centeredText(this.font, cut(hint, Math.max(0, this.width - margin * 2)),
                this.width / 2, hintY, 0xFFAAAAAA);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listening) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            listening = false;
            // Like the vanilla controls screen: ESC in capture mode unbinds.
            MenuKeyBinding.setKey(event.key() == GLFW.GLFW_KEY_ESCAPE
                    ? InputConstants.UNKNOWN
                    : InputConstants.getKey(event));
            rebuild();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listening) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            listening = false;
            MenuKeyBinding.setKey(InputConstants.Type.MOUSE.getOrCreate(event.button()));
            rebuild();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (maxWidth <= 0) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }
}

package de.davidsw.diawarsclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * Small square "X" close button placed in the upper-left corner of every
 * screen. Unlike "Zurück" (back to parent) or the old "Schließen" bottom
 * button this closes the whole menu straight back to the game. Keeps the
 * aspect-ratio rules: a fixed 20x20 square with a small margin, never
 * stretched, so it stays inside the GUI on narrow screens.
 */
public final class CloseButton {
    /** Square edge length of the close button. */
    public static final int SIZE = 20;
    /** Distance from the screen's top-left edges. */
    public static final int MARGIN = 6;

    /** Namespace this mod registers its GUI textures under. */
    public static final String NAMESPACE = "diawars-client";

    /** Label shown on the close button. */
    public static final String LABEL = "X";

    private CloseButton() {
    }

    /** Builds the upper-left close button that runs {@code press}. */
    public static Button create(Button.OnPress press) {
        return Button.builder(Component.literal(LABEL), press)
                .bounds(MARGIN, MARGIN, SIZE, SIZE)
                .build();
    }

    /** Builds the upper-left close button that closes the whole menu. */
    public static Button createClose() {
        return create(b -> closeToGame());
    }

    /** Closes the whole menu straight back to the game. */
    public static void closeToGame() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.gui != null) {
            client.gui.setScreen(null);
        }
    }
}

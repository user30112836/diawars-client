package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;

/**
 * Small square icon buttons: {@link #createClose close} (upper-right,
 * closes the whole menu back to the game) and {@link #createBack back}
 * (upper-left, back to the parent screen). Replaces the old textual
 * "Schließen"/"Zurück" buttons. Custom 32x32 textures, fixed size, never
 * stretched, so they stay inside the GUI on narrow screens.
 */
public final class CloseButton {
    private static final Logger LOGGER = LoggerFactory.getLogger("Diawars Menu Icons");

    /** Namespace this mod registers its GUI textures under. */
    public static final String NAMESPACE = "diawars-client";

    /** Square edge length of the button. */
    public static final int SIZE = 20;
    /** Distance from the screen edges. */
    public static final int MARGIN = 6;

    /** Close icon texture. */
    public static final Identifier CLOSE_ICON = Identifier.fromNamespaceAndPath(NAMESPACE, "menu_close");
    /** Back icon texture. */
    public static final Identifier BACK_ICON = Identifier.fromNamespaceAndPath(NAMESPACE, "menu_back");

    private static boolean closeRegistered;
    private static boolean backRegistered;

    private CloseButton() {
    }

    // ---- close (upper-right) -------------------------------------------------

    /** Builds the upper-right close button that closes the whole menu. */
    public static Button createClose() {
        return createClose(b -> closeToGame());
    }

    /** Builds the upper-right close button that runs {@code press}. */
    public static Button createClose(Button.OnPress press) {
        ensureRegistered();
        int screenW = screenWidth();
        int x = Math.max(MARGIN, screenW - SIZE - MARGIN);
        IconButton button = new IconButton(x, MARGIN, SIZE, Component.literal("Schließen"), press, CLOSE_ICON);
        button.setTooltip(null); // obvious × icon: no tooltip (unlike other IconButtons)
        return button;
    }

    /** Kept for callers: a close button (upper-right) that runs {@code press}. */
    public static Button create(Button.OnPress press) {
        return createClose(press);
    }

    // ---- back (upper-left) ---------------------------------------------------

    /** Builds the upper-left back button that runs {@code press}. */
    public static Button createBack(Button.OnPress press) {
        ensureRegistered();
        IconButton button = new IconButton(MARGIN, MARGIN, SIZE, Component.literal("Zurück"), press, BACK_ICON);
        button.setTooltip(null); // obvious ← icon: no tooltip (unlike other IconButtons)
        return button;
    }

    // ---- helpers -------------------------------------------------------------

    /** Closes the whole menu straight back to the game. */
    public static void closeToGame() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.gui != null) {
            client.gui.setScreen(null);
        }
    }

    private static int screenWidth() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) return SIZE + MARGIN * 2;
        return client.getWindow().getGuiScaledWidth();
    }

    /** Registers both icons as dynamic textures once. */
    public static void ensureRegistered() {
        Minecraft client = Minecraft.getInstance();
        if (client == null) return;
        // Register each icon independently and only mark it done on success,
        // so a one-time hiccup can't permanently lose the back icon.
        if (!closeRegistered) {
            closeRegistered = register(client, CLOSE_ICON, "menu_close.png");
        }
        if (!backRegistered) {
            backRegistered = register(client, BACK_ICON, "menu_back.png");
        }
    }

    private static boolean register(Minecraft client, Identifier id, String file) {
        String path = "/assets/" + NAMESPACE + "/textures/gui/" + file;
        try (InputStream in = CloseButton.class.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.warn("Missing Diawars menu icon {}", path);
                return false;
            }
            NativeImage image = NativeImage.read(in);
            client.getTextureManager().register(id, new DynamicTexture(() -> "diawars menu icon " + file, image));
            return true;
        } catch (Exception e) {
            LOGGER.warn("Could not load Diawars menu icon {}: {}", path, e.getMessage());
            return false;
        }
    }
}

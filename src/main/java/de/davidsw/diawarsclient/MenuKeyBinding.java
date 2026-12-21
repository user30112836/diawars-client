package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

/**
 * The key that opens the client-mod main menu.
 *
 * <p>Registered as a real Minecraft {@link KeyMapping} (loader-specific
 * registration happens in the mod entry point), so the binding shows up in the
 * vanilla control settings under its own "Diawars" category and persists in
 * {@code options.txt} like any vanilla binding. The Menü-Einstellungen screen
 * edits the very same mapping, so both UIs always agree.</p>
 *
 * <p>Opening is polled in the client tick ({@link #tick}): presses only count
 * while no screen is open, so typing the key into chat or a text field never
 * opens the menu, and clicks collected behind other screens are drained.
 * While a menu screen is open, {@link MenuBaseScreen} handles the same key
 * to close the menu again (keyboard events go to the screen, not to the
 * mapping, while a screen is open).</p>
 */
public final class MenuKeyBinding {
    private static volatile KeyMapping mapping;
    private static volatile KeyMapping.Category category;

    private MenuKeyBinding() {
    }

    /**
     * Creates the mapping (once) with the right-shift default. The caller
     * registers the returned mapping with its loader (Fabric
     * {@code KeyMappingHelper}, Forge {@code RegisterKeyMappingsEvent}).
     */
    public static KeyMapping create(String namespace) {
        if (mapping != null) {
            return mapping;
        }
        category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(namespace, "menu"));
        mapping = new KeyMapping(
                "key." + namespace + ".open_menu",
                InputConstants.Type.KEYSYM,
                InputConstants.KEY_RSHIFT,
                category);
        return mapping;
    }

    public static KeyMapping mapping() {
        return mapping;
    }

    /**
     * The Diawars keybind category, for {@link ToggleKeyBindings} to register
     * its mappings under the same category (registering it twice throws).
     */
    public static KeyMapping.Category category() {
        return category;
    }

    public static boolean isUnbound() {
        return mapping == null || mapping.isUnbound();
    }

    public static boolean isDefault() {
        return mapping != null && mapping.isDefault();
    }

    /** Display name of the default key (e.g. "Right Shift"). */
    public static String defaultDisplayName() {
        if (mapping == null) {
            return "";
        }
        return mapping.getDefaultKey().getDisplayName().getString();
    }

    /** Display name of the currently bound key (e.g. "Right Shift"). */
    public static String displayName() {
        if (mapping == null || mapping.isUnbound()) {
            return "";
        }
        return mapping.getTranslatedKeyMessage().getString();
    }

    /** Whether the given keyboard event is the bound menu key. */
    public static boolean matches(KeyEvent event) {
        return mapping != null && !mapping.isUnbound() && mapping.matches(event);
    }

    /** Binds a new key and persists it to {@code options.txt}. */
    public static void setKey(InputConstants.Key key) {
        if (mapping == null || key == null) {
            return;
        }
        mapping.setKey(key);
        saveOptions();
    }

    /** Restores the default key and persists it. */
    public static void resetToDefault() {
        if (mapping == null) {
            return;
        }
        mapping.setKey(mapping.getDefaultKey());
        saveOptions();
    }

    private static void saveOptions() {
        try {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.options != null) {
                client.options.save();
            }
        } catch (Exception ignored) {
            // keeping the in-memory binding is enough; vanilla saves on exit too
        }
    }

    /**
     * Polls the binding once per client tick. Opens the main menu through
     * {@link MenuScreens} on a fresh press while playing; only on servers
     * where the Diawars handshake
     * confirmed the plugin, like every other send path.
     */
    public static void tick(Minecraft client) {
        // Remember the shown menu screen for the resume start mode
        // (session only, cleared on disconnect; dialogs don't overwrite).
        MenuStartLocation.observe(client);
        if (mapping == null || client == null) {
            return;
        }
        if (client.gui.screen() != null
                || !ServerHandshake.isActive()
                || client.player == null
                || client.getConnection() == null) {
            // Never queue up an opener press behind another screen or while
            // the handshake has not confirmed this server.
            while (mapping.consumeClick()) {
                // drain
            }
            return;
        }
        if (mapping.consumeClick()) {
            MenuScreens.open(client, "{\"screen\":\"main\"}");
            while (mapping.consumeClick()) {
                // drain repeats from the same press burst
            }
        }
    }
}

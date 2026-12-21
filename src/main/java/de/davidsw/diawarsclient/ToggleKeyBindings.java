package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Optional keyboard shortcuts for the options of the main menu's
 * Trigger/Toggles tab (lobby, PvP, self-kill, night vision and opening the
 * held shulker box / ender chest).
 *
 * <p>Each option is a real Minecraft {@link KeyMapping} registered under the
 * same category as the menu key ({@link MenuKeyBinding}), so the bindings
 * show up in the vanilla control settings and persist in
 * {@code options.txt}. The client-menu settings screen
 * ({@link MenuClientSettingsScreen}) edits the very same mappings, so both
 * UIs always agree. Every mapping starts <b>unbound</b> — a key only does
 * something once the player binds one.</p>
 *
 * <p>A press sends exactly the menu action the corresponding tab button
 * sends ({@code menu=toggles}/{@code main}, {@code action=click},
 * {@code button=<id>}), so all server-side checks (fight state, forced PvP,
 * held item, lobby lock, …) apply unchanged. Self-kill goes through the
 * same confirmation dialog as the button. Presses are polled in the client
 * tick ({@link #tick}) and only count while no screen is open, so typing a
 * bound key into chat or a text field never triggers an option; clicks
 * collected behind other screens are drained.</p>
 */
public final class ToggleKeyBindings {

    /** One shortcut option: the menu button id it triggers and where it lives. */
    public record Def(String id, String label, String menu) {
    }

    /** The Trigger/Toggles options, in tab order (lobby first, then slot order). */
    public static final List<Def> DEFS = List.of(
            new Def("lobby", "Lobby", "main"),
            new Def("pvp", "PvP", "toggles"),
            new Def("selfkill", "Self-kill", "toggles"),
            new Def("nightvision", "Nachtsicht", "toggles"),
            new Def("inventory", "Inventar", "toggles"));

    private static final Map<String, KeyMapping> MAPPINGS = new LinkedHashMap<>();

    private ToggleKeyBindings() {
    }

    /**
     * Creates the mappings (once), all unbound. The caller registers the
     * returned mappings with its loader (Fabric {@code KeyMappingHelper},
     * Forge {@code RegisterKeyMappingsEvent}), as with the menu key.
     */
    public static List<KeyMapping> create(String namespace, KeyMapping.Category category) {
        List<KeyMapping> created = new ArrayList<>();
        if (!MAPPINGS.isEmpty()) {
            return created;
        }
        for (Def def : DEFS) {
            KeyMapping mapping = new KeyMapping(
                    "key." + namespace + ".toggle_" + def.id(),
                    InputConstants.Type.KEYSYM,
                    InputConstants.UNKNOWN.getValue(),
                    category);
            MAPPINGS.put(def.id(), mapping);
            created.add(mapping);
        }
        return created;
    }

    public static KeyMapping mappingFor(String id) {
        return MAPPINGS.get(id);
    }

    public static boolean isUnbound(String id) {
        KeyMapping mapping = MAPPINGS.get(id);
        return mapping == null || mapping.isUnbound();
    }

    /** Whether every toggle shortcut is unbound (the default state). */
    public static boolean allUnbound() {
        for (Def def : DEFS) {
            if (!isUnbound(def.id())) {
                return false;
            }
        }
        return true;
    }

    /** Display name of the key bound to an option, or "" when unbound. */
    public static String displayNameFor(String id) {
        KeyMapping mapping = MAPPINGS.get(id);
        if (mapping == null || mapping.isUnbound()) {
            return "";
        }
        return mapping.getTranslatedKeyMessage().getString();
    }

    /** Hint appended to the tab button label, e.g. "  [P]"; "" when unbound. */
    public static String keyHintFor(String id) {
        String name = displayNameFor(id);
        return name.isEmpty() ? "" : "  [" + name + "]";
    }

    /** Binds a new key and persists it to {@code options.txt}. */
    public static void setKey(String id, InputConstants.Key key) {
        KeyMapping mapping = MAPPINGS.get(id);
        if (mapping == null || key == null) {
            return;
        }
        mapping.setKey(key);
        saveOptions();
    }

    /** Removes every toggle shortcut (back to the unbound default). */
    public static void unbindAll() {
        for (KeyMapping mapping : MAPPINGS.values()) {
            mapping.setKey(InputConstants.UNKNOWN);
        }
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
     * Polls every shortcut once per client tick. A fresh press while playing
     * sends the option's menu action; only on servers where the Diawars
     * handshake confirmed the plugin, like every other send path.
     */
    public static void tick(Minecraft client) {
        if (MAPPINGS.isEmpty() || client == null) {
            return;
        }
        boolean canAct = client.gui.screen() == null
                && ServerHandshake.isActive()
                && client.player != null
                && client.getConnection() != null;
        for (Def def : DEFS) {
            KeyMapping mapping = MAPPINGS.get(def.id());
            boolean pressed = false;
            while (mapping.consumeClick()) {
                pressed = true;
            }
            if (pressed && canAct) {
                if (activate(client, def)) {
                    // Self-kill opened its confirmation screen; stop here so
                    // no further shortcut fires behind it this or any tick.
                    return;
                }
            }
        }
    }

    /** Sends the option's menu action. Returns true when a screen was opened. */
    private static boolean activate(Minecraft client, Def def) {
        JsonObject action = new JsonObject();
        action.addProperty("menu", def.menu());
        action.addProperty("action", "click");
        action.addProperty("button", def.id());
        if ("selfkill".equals(def.id())) {
            // Same confirmation as the menu button; cancelling returns to
            // the game (no parent screen here).
            client.gui.setScreen(new SelfKillConfirmScreen(null, action));
            return true;
        }
        MenuCache.action(action);
        return false;
    }
}

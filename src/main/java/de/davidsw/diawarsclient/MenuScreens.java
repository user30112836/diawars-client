package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Opens the client menu GUI screen requested by the plugin. */
public final class MenuScreens {
    private static final Gson GSON = new Gson();

    private MenuScreens() {
    }

    public static void open(Minecraft client, String json) {
        if (client == null) return;
        String screen = "main";
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc != null && doc.has("screen") && doc.get("screen").isJsonPrimitive()) {
                screen = doc.get("screen").getAsString();
            }
        } catch (Exception ignored) {
        }
        if ("close".equals(screen)) {
            if (client.gui.screen() instanceof MenuBaseScreen) {
                client.gui.setScreen(null);
            }
            return;
        }
        Screen current = client.gui.screen();
        Screen parent = null;
        if (!"main".equals(screen) && current instanceof MenuBaseScreen base) {
            // Keep navigation stack when moving between menu screens.
            parent = base;
        }
        Screen target = create(screen, "", parent);
        client.gui.setScreen(target);
    }

    private static Screen create(String screen, String filter, Screen parent) {
        return switch (screen) {
            case "settings" -> new MenuSimpleScreen("settings", "", "Einstellungen", parent);
            case "toggles" -> new MenuSimpleScreen("toggles", "", "Trigger/Toggles", parent);
            case "vault" -> new MenuSimpleScreen("vault", "", "Vault-Verwaltung", parent);
            case "vault_list" -> new MenuVaultListScreen(parent);
            case "border" -> new MenuBorderScreen(parent);
            case "scoreboard" -> new MenuScoreboardScreen(parent);
            case "events" -> new MenuEventsScreen(parent);
            case "event_config" -> new MenuEventConfigScreen(parent);
            case "image" -> new MenuImageScreen(parent);
            case "editor" -> new MenuEditorScreen(filter == null || filter.isEmpty() ? "main" : filter, parent);
            default -> new MenuTabbedMainScreen(parent);
        };
    }

    /**
     * Returns to the client menu a dialog was opened from. Dialogs opened by
     * command have no menu parent, so a fresh tabbed main menu is used instead.
     */
    public static void openClientMenu(Minecraft client, Screen parent) {
        if (client == null) return;
        if (parent instanceof MenuBaseScreen) {
            client.gui.setScreen(parent);
        } else {
            client.gui.setScreen(new MenuTabbedMainScreen(parent));
        }
    }

    public static void openChild(Minecraft client, Screen parent, String screen, String filter) {
        if (client == null) return;
        Screen target = switch (screen) {
            case "settings" -> new MenuSimpleScreen("settings", "", "Einstellungen", parent);
            case "toggles" -> new MenuSimpleScreen("toggles", "", "Trigger/Toggles", parent);
            case "vault" -> new MenuSimpleScreen("vault", "", "Vault-Verwaltung", parent);
            case "vault_list" -> new MenuVaultListScreen(parent);
            case "border" -> new MenuBorderScreen(parent);
            case "scoreboard" -> new MenuScoreboardScreen(parent);
            case "events" -> new MenuEventsScreen(parent);
            case "event_config" -> new MenuEventConfigScreen(parent);
            case "image" -> new MenuImageScreen(parent);
            case "editor" -> new MenuEditorScreen(filter == null || filter.isEmpty() ? "main" : filter, parent);
            case "main" -> new MenuTabbedMainScreen(parent);
            default -> new MenuSimpleScreen(screen, filter == null ? "" : filter, screen, parent);
        };
        client.gui.setScreen(target);
    }
}

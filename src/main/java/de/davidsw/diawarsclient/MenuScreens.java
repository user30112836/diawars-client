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
        String target = "";
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc != null) {
                if (doc.has("screen") && doc.get("screen").isJsonPrimitive()) {
                    screen = doc.get("screen").getAsString();
                }
                // Routing: a sender may tell the menu where to open. `target`
                // (alias `route`) is the in-screen destination; `screen` picks
                // the (separate, still-kept) screen to show.
                target = stringOf(doc, "target");
                if (target.isEmpty()) target = stringOf(doc, "route");
                if (target.isEmpty()) target = stringOf(doc, "filter");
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
        // A main/client open requested while no menu screen (or dialog on top
        // of one) is shown is a fresh open from the game — key press, /menu,
        // the inventory menu's Client-Menü button. Only those honor the
        // start-mode preference; in-menu navigation (server answers to actions,
        // returns from dialogs) keeps landing where it came from.
        boolean freshMainOpen = ("main".equals(screen) || "client".equals(screen))
                && !MenuStartLocation.isMenuScreen(current);
        Screen parent = null;
        if (!"main".equals(screen) && current instanceof MenuBaseScreen base) {
            // Keep navigation stack when moving between menu screens.
            parent = base;
        }
        if (isVaultDestination(screen)) {
            // A vault/vault_select open over a vault detail is the server
            // reopening the vault entry point after leaving/releasing that
            // vault (the confirm dialog has already returned to the now-stale
            // detail). Replace the whole vault visit in the history instead of
            // pushing the destination on top of it: skip the stale detail, its
            // selector and any nested vault screens so back goes straight to
            // the screen before the vault flow (usually the main menu) rather
            // than a "Kein Zugriff" detail or a duplicate selector. Opens from
            // the main menu are unaffected (current is not a vault detail).
            Screen cursor = current instanceof MenuVaultConfirmScreen
                ? ((MenuBaseScreen) current).parent : current;
            if (cursor instanceof MenuVaultScreen) {
                Screen p = ((MenuBaseScreen) cursor).parent;
                while (p instanceof MenuVaultScreen || p instanceof MenuVaultSelectScreen) {
                    p = ((MenuBaseScreen) p).parent;
                }
                parent = p;
            }
        }
        if ("main".equals(screen) && MenuPreferences.useInventoryMenu() && requestInventoryMenu(client)) {
            // Player prefers the inventory menu over the client-mod menu.
            return;
        }
        // `diawars:menu_open` with a dialog screen (`image_upload`, `report`, …)
        // opens the existing separate screen, routed, instead of a bespoke channel.
        if (isImageUpload(screen)) {
            openImageUpload(client, parent, target);
            return;
        }
        if (isReport(screen)) {
            openReport(client, parent, json);
            return;
        }
        if ("client".equals(screen)) {
            // Explicitly switching to the client-mod menu clears the inventory preference.
            MenuPreferences.setUseInventoryMenu(false);
        }
        if (freshMainOpen) {
            // Fresh open: resume the last screen of the session or land on the
            // configured main-menu tab (MenuPreferences.StartMode).
            client.gui.setScreen(MenuStartLocation.freshMainScreen());
            return;
        }
        Screen targetScreen = create(screen, target, parent);
        client.gui.setScreen(targetScreen);
    }

    private static boolean isVaultDestination(String screen) {
        return "vault".equals(screen) || "vault_select".equals(screen);
    }

    private static boolean isReport(String screen) {
        return switch (screen) {
            case "report", "report_dialog", "report-dialog" -> true;
            default -> false;
        };
    }

    /** Opens the separate report dialog, routed onto the current menu. */
    private static void openReport(Minecraft client, Screen parent, String json) {
        ReportDialogScreen reportScreen = ReportDialogScreen.parseOrNull(json);
        if (reportScreen == null) return;
        reportScreen.setParent(parent);
        client.gui.setScreen(reportScreen);
    }

    private static boolean isImageUpload(String screen) {
        return switch (screen) {
            case "image_upload", "image-upload", "upload", "image_upload_screen" -> true;
            default -> false;
        };
    }

    /** Opens the separate image-upload dialog, routed onto the current menu. */
    private static void openImageUpload(Minecraft client, Screen parent, String target) {
        ImageUploadScreen uploadScreen = new ImageUploadScreen();
        uploadScreen.setParent(parent);
        if (target != null && !target.isBlank()) uploadScreen.setInitialName(target);
        client.gui.setScreen(uploadScreen);
    }

    private static String stringOf(JsonObject doc, String key) {
        return doc.has(key) && doc.get(key).isJsonPrimitive() ? doc.get(key).getAsString() : "";
    }

    /**
     * Asks the server to open the inventory main menu. Returns false when the
     * request could not be sent, so the caller can fall back to the
     * client-mod menu.
     */
    private static boolean requestInventoryMenu(Minecraft client) {
        JsonObject action = new JsonObject();
        action.addProperty("menu", "main");
        action.addProperty("action", "inventory");
        if (!MenuCache.action(action)) return false;
        client.gui.setScreen(null);
        return true;
    }

    private static Screen create(String screen, String filter, Screen parent) {
        return switch (screen) {
            case "settings" -> new MenuSimpleScreen("settings", "", "Einstellungen", parent);
            case "toggles" -> new MenuSimpleScreen("toggles", "", "Trigger/Toggles", parent);
            case "vault" -> new MenuVaultScreen(parent, filter == null ? "" : filter);
            case "vault_select" -> new MenuVaultSelectScreen(parent);
            case "vault_list" -> new MenuVaultListScreen(parent);
            case "border" -> new MenuBorderScreen(parent);
            case "scoreboard" -> new MenuScoreboardScreen(parent);
            case "events" -> new MenuEventsScreen(parent);
            case "event_config" -> new MenuEventConfigScreen(parent);
            case "image" -> new MenuImageScreen(parent);
            case "leaderboard" -> new MenuLeaderboardScreen(parent);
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
            case "vault" -> new MenuVaultScreen(parent, filter == null ? "" : filter);
            case "vault_select" -> new MenuVaultSelectScreen(parent);
            case "vault_list" -> new MenuVaultListScreen(parent);
            case "border" -> new MenuBorderScreen(parent);
            case "scoreboard" -> new MenuScoreboardScreen(parent);
            case "events" -> new MenuEventsScreen(parent);
            case "event_config" -> new MenuEventConfigScreen(parent);
            case "image" -> new MenuImageScreen(parent);
            case "leaderboard" -> new MenuLeaderboardScreen(parent);
            case "editor" -> new MenuEditorScreen(filter == null || filter.isEmpty() ? "main" : filter, parent);
            case "main" -> new MenuTabbedMainScreen(parent);
            default -> new MenuSimpleScreen(screen, filter == null ? "" : filter, screen, parent);
        };
        client.gui.setScreen(target);
    }
}

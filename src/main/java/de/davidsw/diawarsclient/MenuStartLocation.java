package de.davidsw.diawarsclient;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Session-only "where did I leave off" memory for the client menu.
 *
 * <p>{@link #observe(Minecraft)} runs once per client tick (from
 * {@link MenuKeyBinding#tick}) and remembers the currently shown menu screen
 * instance — page, tab, scroll and parent chain included, exactly as left.
 * Dialogs never overwrite the remembered screen: closing the menu while a
 * dialog is open resumes the screen underneath it instead. The remembered
 * instance is reused as-is (the parent-chain reuse the menus already do for
 * back navigation), so re-showing resumes it verbatim.</p>
 *
 * <p>Nothing here is persisted: the memory lives in this static field only
 * and is dropped on disconnect, so a fresh game/server session starts from
 * the configured fixed tab (or Übersicht when resuming has nothing yet).</p>
 */
public final class MenuStartLocation {
    private static Screen lastScreen;

    private MenuStartLocation() {
    }

    /** Remembers the shown screen if it is a resumable menu screen (see class doc). */
    public static void observe(Minecraft client) {
        if (client == null) return;
        if (client.getConnection() == null) {
            // Between servers / back in the title screen: a new session starts empty.
            lastScreen = null;
            return;
        }
        Screen current = client.gui.screen();
        if (isResumable(current)) {
            lastScreen = current;
        }
    }

    /** The last resumable screen of this session, or {@code null} if there is none yet. */
    public static Screen resumeScreen() {
        return lastScreen;
    }

    /** Drops the remembered screen (disconnect); mainly for the entry points' logout handling. */
    public static void clear() {
        lastScreen = null;
    }

    /**
     * The screen a fresh menu open should show for the configured
     * {@link MenuPreferences.StartMode}: the remembered screen when resuming
     * (falling back to Übersicht before anything was visited), otherwise a new
     * main menu on the chosen tab.
     */
    public static Screen freshMainScreen() {
        if (MenuPreferences.startMode() == MenuPreferences.StartMode.RESUME && lastScreen != null) {
            // The border screen's particle/colour picker is a sub-dialog of
            // that screen; resume the settings view underneath it.
            if (lastScreen instanceof MenuBorderScreen border) {
                border.closePicker();
            }
            return lastScreen;
        }
        return new MenuTabbedMainScreen(null, MenuTabbedMainScreen.startTab());
    }

    /**
     * Whether this screen is part of the client menu (a menu screen or one of
     * the dialogs opened on top of it). A server {@code menu_open} arriving
     * while one of these is shown is in-menu navigation, not a fresh open, so
     * the start-mode preference must not jump in.
     */
    public static boolean isMenuScreen(Screen screen) {
        return screen instanceof MenuBaseScreen || isDialogScreen(screen);
    }

    private static boolean isResumable(Screen screen) {
        return screen instanceof MenuBaseScreen && !isDialogScreen(screen);
    }

    /**
     * Dialogs on top of the menu: confirmations, rename/invite forms and the
     * standalone (non-{@code MenuBaseScreen}) dialogs. They are never resumed
     * themselves — the screen underneath them is.
     */
    public static boolean isDialogScreen(Screen screen) {
        return screen instanceof MenuVaultConfirmScreen
                || screen instanceof MenuVaultRenameScreen
                || screen instanceof MenuVaultInviteScreen
                || screen instanceof SelfKillConfirmScreen
                || screen instanceof ReportDialogScreen
                || screen instanceof BugDialogScreen
                || screen instanceof TextInputScreen
                || screen instanceof WhitelistScreen
                || screen instanceof PlaytimeScreen
                || screen instanceof ImageUploadScreen
                || screen instanceof ImageCropScreen;
    }
}

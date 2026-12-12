package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.client.Minecraft;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client-side menu preferences, persisted as JSON in
 * {@code <gameDir>/config/diawars-client-menu.json}.
 *
 * <p>{@code useInventoryMenu}: open the server inventory menu instead of the
 * client-mod menu when opening the main menu.</p>
 *
 * <p>{@code startMode}: what a fresh menu open shows — the last screen of the
 * session ({@link StartMode#RESUME}, see {@link MenuStartLocation}) or one of
 * the four main-menu tabs. The preference itself persists; the resume
 * position does not (session only). Default: {@link StartMode#UEBERSICHT}.</p>
 */
public final class MenuPreferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_DIR = "config";
    private static final String FILE_NAME = "diawars-client-menu.json";

    /** What opening the menu fresh (key press, /menu, inventory "Client-Menü") shows. */
    public enum StartMode {
        RESUME("Zuletzt geöffnet", "Zuletzt geöffnete Seite (nur diese Sitzung)"),
        UEBERSICHT("Übersicht", "Startet immer auf der Übersicht (Standard)"),
        TRIGGER_TOGGLES("Trigger/Toggles", "Startet immer auf Trigger/Toggles"),
        EINSTELLUNGEN("Einstellungen", "Startet immer auf Einstellungen"),
        WEITERES("Weiteres", "Startet immer auf Weiteres");

        public final String label;
        /** One-line explanation shown under the start-mode choice. */
        public final String description;

        StartMode(String label, String description) {
            this.label = label;
            this.description = description;
        }

        static StartMode fromName(String name) {
            if (name != null) {
                for (StartMode mode : values()) {
                    if (mode.name().equals(name)) return mode;
                }
            }
            return UEBERSICHT;
        }
    }

    private static boolean loaded = false;
    private static boolean useInventoryMenu = false;
    private static StartMode startMode = StartMode.UEBERSICHT;

    private MenuPreferences() {
    }

    /** Whether the main menu should open the inventory menu instead of the client-mod menu. */
    public static boolean useInventoryMenu() {
        ensureLoaded();
        return useInventoryMenu;
    }

    public static void setUseInventoryMenu(boolean value) {
        ensureLoaded();
        useInventoryMenu = value;
        save();
    }

    /** What a fresh menu open shows; see {@link StartMode}. */
    public static StartMode startMode() {
        ensureLoaded();
        return startMode;
    }

    public static void setStartMode(StartMode value) {
        ensureLoaded();
        startMode = value == null ? StartMode.UEBERSICHT : value;
        save();
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path file = file();
            if (Files.isRegularFile(file)) {
                Data data = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
                if (data != null) {
                    useInventoryMenu = data.useInventoryMenu;
                    // Missing/unknown values (older config files) fall back to Übersicht.
                    startMode = StartMode.fromName(data.startMode);
                }
            }
        } catch (Exception ignored) {
            // corrupt or unreadable config: fall back to defaults
        }
    }

    private static void save() {
        try {
            Path file = file();
            Path parent = file.getParent();
            if (parent != null) Files.createDirectories(parent);
            Files.writeString(file, GSON.toJson(new Data(useInventoryMenu, startMode.name())), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // keep the in-memory value; never crash the menu
        }
    }

    private static Path file() {
        Minecraft minecraft = Minecraft.getInstance();
        File gameDir = minecraft != null ? minecraft.gameDirectory : new File(".");
        return new File(new File(gameDir, CONFIG_DIR), FILE_NAME).toPath();
    }

    /** JSON document on disk. */
    private static final class Data {
        boolean useInventoryMenu;
        String startMode;

        Data(boolean useInventoryMenu, String startMode) {
            this.useInventoryMenu = useInventoryMenu;
            this.startMode = startMode;
        }
    }
}

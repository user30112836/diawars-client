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
 * <p>{@code startMode}: what a fresh menu open shows — the last screen of the
 * session ({@link StartMode#RESUME}, see {@link MenuStartLocation}) or one of
 * the four main-menu tabs. The preference itself persists; the resume
 * position does not (session only). Default: {@link StartMode#UEBERSICHT}.</p>
 */
public final class MenuPreferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_DIR = "config";
    private static final String FILE_NAME = "diawars-client-menu.json";

    /** What opening the menu fresh (key press, /menu) shows. */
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
    private static StartMode startMode = StartMode.UEBERSICHT;

    private MenuPreferences() {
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
            Files.writeString(file, GSON.toJson(new Data(startMode.name())), StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // keep the in-memory value; never crash the menu
        }
    }

    private static Path file() {
        Minecraft minecraft = Minecraft.getInstance();
        File gameDir = minecraft != null ? minecraft.gameDirectory : new File(".");
        return new File(new File(gameDir, CONFIG_DIR), FILE_NAME).toPath();
    }

    /** JSON document on disk. Older files may still carry a removed
     *  {@code useInventoryMenu} key; Gson ignores unknown keys and the
     *  next save rewrites the file without it. */
    private static final class Data {
        String startMode;

        Data(String startMode) {
            this.startMode = startMode;
        }
    }
}

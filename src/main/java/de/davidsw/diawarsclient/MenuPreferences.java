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
 * <p>Currently only {@code useInventoryMenu}: open the server inventory menu
 * instead of the client-mod menu when opening the main menu.
 */
public final class MenuPreferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CONFIG_DIR = "config";
    private static final String FILE_NAME = "diawars-client-menu.json";

    private static boolean loaded = false;
    private static boolean useInventoryMenu = false;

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

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            Path file = file();
            if (Files.isRegularFile(file)) {
                Data data = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), Data.class);
                if (data != null) useInventoryMenu = data.useInventoryMenu;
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
            Files.writeString(file, GSON.toJson(new Data(useInventoryMenu)), StandardCharsets.UTF_8);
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

        Data(boolean useInventoryMenu) {
            this.useInventoryMenu = useInventoryMenu;
        }
    }
}

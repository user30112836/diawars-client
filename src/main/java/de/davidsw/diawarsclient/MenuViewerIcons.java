package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;

/** Static GUI icons for the image viewer's maximize/minimize button. */
public final class MenuViewerIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger("Diawars Viewer Icons");
    private static final Identifier MAXIMIZE =
            Identifier.fromNamespaceAndPath("diawars-client", "menu_image_maximize");
    private static final Identifier MINIMIZE =
            Identifier.fromNamespaceAndPath("diawars-client", "menu_image_minimize");
    private static boolean registered;

    private MenuViewerIcons() {
    }

    public static Identifier maximize() {
        ensure();
        return MAXIMIZE;
    }

    public static Identifier minimize() {
        ensure();
        return MINIMIZE;
    }

    private static void ensure() {
        if (registered) return;
        Minecraft client = Minecraft.getInstance();
        register(client, MAXIMIZE, "menu_image_maximize.png");
        register(client, MINIMIZE, "menu_image_minimize.png");
        registered = true;
    }

    private static void register(Minecraft client, Identifier id, String file) {
        String path = "/assets/diawars-client/textures/gui/" + file;
        try (InputStream in = MenuViewerIcons.class.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.warn("Missing Diawars viewer icon {}", path);
                return;
            }
            NativeImage image = NativeImage.read(in);
            DynamicTexture texture = new DynamicTexture(() -> "diawars viewer icon " + file, image);
            client.getTextureManager().register(id, texture);
        } catch (Exception e) {
            LOGGER.warn("Could not load Diawars viewer icon {}: {}", path, e.getMessage());
        }
    }

    /** Releases both textures (called on disconnect). */
    public static void clear() {
        Minecraft client = Minecraft.getInstance();
        try {
            client.getTextureManager().release(MAXIMIZE);
            client.getTextureManager().release(MINIMIZE);
        } catch (Exception ignored) {
        }
        registered = false;
    }
}

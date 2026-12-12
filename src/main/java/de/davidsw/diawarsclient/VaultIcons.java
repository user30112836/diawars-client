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
 * Vault menu icon buttons: list (Vault-Liste), pencil (name change) and exit
 * (release the claimed vault). The 32x32 textures are white icons on a
 * transparent background; {@link IconButton} draws them on the normal
 * Minecraft button sprite.
 */
public final class VaultIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger("Diawars Vault Icons");

    public static final Identifier LIST = id("vault_list");
    public static final Identifier EDIT = id("vault_edit");
    public static final Identifier EXIT = id("vault_exit");
    public static final Identifier ADD = id("vault_add");

    private static boolean registered;

    private VaultIcons() {
    }

    private static Identifier id(String file) {
        return Identifier.fromNamespaceAndPath(CloseButton.NAMESPACE, file);
    }

    /** Builds a normal (vanilla-sprite) square button with the icon on top; {@code label} shows as its tooltip. */
    public static IconButton create(int x, int y, Identifier icon, String label, Button.OnPress press) {
        ensureRegistered();
        return new IconButton(x, y, CloseButton.SIZE, Component.literal(label), press, icon);
    }

    public static void ensureRegistered() {
        if (registered) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null) return;
        register(client, LIST, "vault_list");
        register(client, EDIT, "vault_edit");
        register(client, EXIT, "vault_exit");
        register(client, ADD, "vault_add");
        registered = true;
    }

    private static void register(Minecraft client, Identifier id, String file) {
        String path = "/assets/" + CloseButton.NAMESPACE + "/textures/gui/" + file + ".png";
        try (InputStream in = VaultIcons.class.getResourceAsStream(path)) {
            if (in == null) {
                LOGGER.warn("Missing Diawars vault icon {}", path);
                return;
            }
            NativeImage image = NativeImage.read(in);
            client.getTextureManager().register(id, new DynamicTexture(() -> "diawars vault icon " + file, image));
        } catch (Exception e) {
            LOGGER.warn("Could not load Diawars vault icon {}: {}", path, e.getMessage());
        }
    }
}

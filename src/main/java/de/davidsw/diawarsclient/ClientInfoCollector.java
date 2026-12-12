package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModMetadata;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class ClientInfoCollector {
    private static final Gson GSON = new Gson();

    /**
     * "name" is the mod's own display name; the plugin uses it as the suggested whitelist label.
     * "visible" tells the plugin whether the mod appears as its own entry in the client's
     * mod list (Mod Menu), so the unauthorized-mod kick only names mods the player can find.
     */
    public record ModEntry(String id, String version, String name, boolean visible) {}

    public record ClientInfo(
            String minecraftVersion,
            String loaderType,
            String loaderVersion,
            boolean isLunarClient,
            List<ModEntry> mods,
            List<String> resourcePacks,
            boolean shaderModInstalled,
            boolean shadersEnabled,
            String activeShaderPack
    ) {}

    public static String collectAsJson() {
        List<ModEntry> mods = new ArrayList<>();
        String minecraftVersion = "unknown";
        String loaderVersion = "unknown";

        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            String id = mod.getMetadata().getId();
            String version = mod.getMetadata().getVersion().getFriendlyString();
            String name = mod.getMetadata().getName();

            if (id.equals("minecraft")) {
                minecraftVersion = version;
                continue;
            }
            if (id.equals("fabricloader")) {
                loaderVersion = version;
                continue;
            }
            if (id.startsWith("fabric-") || id.equals("fabric")) continue;

            mods.add(new ModEntry(id, version, name, isVisibleInModList(mod)));
        }

        ShaderInfoCollector.ShaderInfo shaderInfo = ShaderInfoCollector.collect();

        ClientInfo info = new ClientInfo(
                minecraftVersion,
                "fabric",
                loaderVersion,
                detectLunarClient(),
                mods,
                ResourcePackCollector.collectEnabledPacks(),
                shaderInfo.installed(),
                shaderInfo.enabled(),
                shaderInfo.activePackName()
        );

        return GSON.toJson(info);
    }

    /**
     * Whether Mod Menu shows this mod as its own (top-level) entry, mirroring
     * Mod Menu's FabricMod classification with its default settings: mods with
     * a Mod Menu parent (declared in the "modmenu" custom value, or nested
     * Loom-generated jars, which Mod Menu nests under their containing mod)
     * only appear as children of that parent, and library-badged mods are
     * hidden unless they offer a config screen. Those mods cannot be found
     * (and removed) as standalone entries, so the plugin must not name them
     * in the unauthorized-mod kick.
     */
    private static boolean isVisibleInModList(ModContainer mod) {
        ModMetadata metadata = mod.getMetadata();
        String id = metadata.getId();

        boolean hasParent = false;
        boolean libraryBadge = false;

        CustomValue modMenu = metadata.getCustomValue("modmenu");
        if (modMenu != null && modMenu.getType() == CustomValue.CvType.OBJECT) {
            CustomValue.CvObject obj = modMenu.getAsObject();

            CustomValue parent = obj.get("parent");
            if (parent != null) {
                if (parent.getType() == CustomValue.CvType.STRING) {
                    hasParent = !parent.getAsString().isEmpty() && !parent.getAsString().equals(id);
                } else if (parent.getType() == CustomValue.CvType.OBJECT) {
                    CustomValue parentId = parent.getAsObject().get("id");
                    if (parentId != null && parentId.getType() == CustomValue.CvType.STRING) {
                        hasParent = !parentId.getAsString().isEmpty() && !parentId.getAsString().equals(id);
                    }
                }
            }

            CustomValue badges = obj.get("badges");
            if (badges != null && badges.getType() == CustomValue.CvType.ARRAY) {
                CustomValue.CvArray array = badges.getAsArray();
                for (int i = 0; i < array.size(); i++) {
                    CustomValue badge = array.get(i);
                    if (badge.getType() == CustomValue.CvType.STRING && "library".equals(badge.getAsString())) {
                        libraryBadge = true;
                        break;
                    }
                }
            }
        }

        // Nested Loom-generated jars count as children of their containing mod
        // (and as libraries) in Mod Menu.
        boolean loomGenerated = false;
        CustomValue loom = metadata.getCustomValue("fabric-loom:generated");
        if (loom != null && loom.getType() == CustomValue.CvType.BOOLEAN) {
            loomGenerated = loom.getAsBoolean();
        }
        if (loomGenerated) {
            libraryBadge = true;
            if (!hasParent && mod.getContainingMod().isPresent()) {
                hasParent = true;
            }
        }
        if (id.equals("java")) {
            libraryBadge = true;
        }

        // Fabric API modules are library children of fabric-api/fabric.
        if (id.startsWith("fabric") && metadata.containsCustomValue("fabric-api:module-lifecycle")) {
            libraryBadge = true;
            hasParent = true;
        }

        // The remaining fabric* loader/library ids Mod Menu badges as library.
        if (id.startsWith("fabric")) {
            Collection<String> provides = metadata.getProvides();
            if (id.equals("fabricloader") || id.equals("fabric") || id.equals("fabric-api")
                    || id.equals("fabric-language-kotlin")
                    || provides.contains("fabricloader") || provides.contains("fabric")
                    || provides.contains("fabric-api")) {
                libraryBadge = true;
            }
        }

        if (hasParent) {
            return false;
        }
        if (libraryBadge) {
            // Mod Menu's default (WITH_CONFIG) still shows libraries that
            // offer a config screen.
            return hasModMenuConfigScreen(id);
        }
        return true;
    }

    // ModMenu.hasConfigScreen(String), resolved reflectively so this mod does
    // not depend on Mod Menu being installed. Resolved at most once.
    private static Method modMenuHasConfigScreenMethod;
    private static boolean modMenuHasConfigScreenResolved;

    private static boolean hasModMenuConfigScreen(String modId) {
        try {
            if (!modMenuHasConfigScreenResolved) {
                modMenuHasConfigScreenResolved = true;
                try {
                    modMenuHasConfigScreenMethod = Class.forName("com.terraformersmc.modmenu.ModMenu")
                            .getMethod("hasConfigScreen", String.class);
                } catch (Throwable ignored) {
                    modMenuHasConfigScreenMethod = null;
                }
            }
            Method method = modMenuHasConfigScreenMethod;
            return method != null && Boolean.TRUE.equals(method.invoke(null, modId));
        } catch (Throwable e) {
            return false;
        }
    }

    private static boolean detectLunarClient() {
        try {
            Class.forName("com.moonsworth.lunar.genesis.Genesis");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}

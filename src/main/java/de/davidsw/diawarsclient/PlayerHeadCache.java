package de.davidsw.diawarsclient;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Player face textures for the vault member list, the equivalent of
 * {@link MenuPreviewCache} for the gallery. The skin lookup starts downloading
 * on creation and the supplier keeps returning the default face until the real
 * skin is ready, so a row can always draw something.
 */
public final class PlayerHeadCache {
    /** Hard cap on cached skin lookups (LRU eviction by access order). */
    private static final int MAX_LOOKUPS = 512;
    private static final Map<String, Supplier<PlayerSkin>> LOOKUPS = new java.util.LinkedHashMap<>(64, 0.75f, true);

    /** Drops every cached lookup (called on disconnect). */
    public static void clear() {
        synchronized (LOOKUPS) {
            LOOKUPS.clear();
        }
    }

    private PlayerHeadCache() {
    }

    /** Returns the (cached) skin supplier for a member, starting the download if needed. */
    public static Supplier<PlayerSkin> lookup(String uuid, String name) {
        if (name == null || name.isEmpty()) return null;
        String id = uuid == null ? "" : uuid;
        String key = id + "\u0000" + name;
        synchronized (LOOKUPS) {
            Supplier<PlayerSkin> existing = LOOKUPS.get(key);
            if (existing != null) return existing;
            GameProfile profile = new GameProfile(parseId(id, name), name);
            Supplier<PlayerSkin> lookup = Minecraft.getInstance().getSkinManager().createLookup(profile, false);
            LOOKUPS.put(key, lookup);
            while (LOOKUPS.size() > MAX_LOOKUPS) {
                String eldest = LOOKUPS.keySet().iterator().next();
                LOOKUPS.remove(eldest);
            }
            return lookup;
        }
    }

    /** The skin texture to blit the 8x8 face from, or null while unavailable. */
    public static Identifier textureOf(Supplier<PlayerSkin> lookup) {
        if (lookup == null) return null;
        try {
            PlayerSkin skin = lookup.get();
            return skin == null || skin.body() == null ? null : skin.body().texturePath();
        } catch (Exception e) {
            return null;
        }
    }

    private static UUID parseId(String uuid, String name) {
        try {
            return uuid.isEmpty() ? UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)) : UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        }
    }
}

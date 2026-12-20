package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Thumbnails for the gallery image menu. The server only hands out its own
 * player's 128x128 map thumbnails, in chunks (a single base64 string would
 * overflow the 32767-char packet codec). Answers are decoded on the client
 * thread and cached as DynamicTextures for the life of the connection.
 */
public final class MenuPreviewCache {
    private static final Logger LOGGER = LoggerFactory.getLogger("Diawars Menu Previews");
    private static final Gson GSON = new Gson();

    public enum State { NONE, LOADING, READY, ERROR }

    private record Entry(State state, String hash, Identifier texture, DynamicTexture dynamic, long errorAt) {}
    private record Assembly(String hash, String[] parts, int received) {}

    /** Hard cap on live preview textures per connection (LRU eviction). */
    private static final int MAX_ENTRIES = 256;
    private static final Map<String, Entry> ENTRIES = new java.util.LinkedHashMap<>(64, 0.75f, true);
    private static final Map<String, Assembly> ASSEMBLIES = new HashMap<>();
    private static final Set<String> PENDING = new HashSet<>();
    private static int nextId = 0;

    public interface JsonSender {
        boolean send(String json);
    }

    private static volatile JsonSender sender;

    private MenuPreviewCache() {
    }

    public static void init(JsonSender jsonSender) {
        sender = jsonSender;
    }

    /** Asks for a thumbnail unless it is cached or already on the wire. */
    public static void request(Minecraft client, String file) {
        if (client == null || file == null || file.isEmpty() || sender == null) return;
        Entry entry;
        synchronized (ENTRIES) {
            entry = ENTRIES.get(file);
            if (entry != null && entry.state() == State.READY) return;
            if (entry != null && entry.state() == State.LOADING) return;
            if (entry != null && entry.state() == State.ERROR
                    && System.currentTimeMillis() - entry.errorAt() < 5000L) return;
            if (!PENDING.add(file)) return;
            ENTRIES.put(file, new Entry(State.LOADING, null, null, null, 0L));
        }
        JsonObject doc = new JsonObject();
        doc.addProperty("file", file);
        if (!sender.send(doc.toString())) {
            synchronized (ENTRIES) {
                PENDING.remove(file);
                ENTRIES.put(file, new Entry(State.ERROR, null, null, null, System.currentTimeMillis()));
            }
        }
    }

    /** Handles one chunk; always called on the client thread. */
    public static void handleData(Minecraft client, String json) {
        if (client == null) return;
        JsonObject doc;
        String file;
        try {
            doc = GSON.fromJson(json, JsonObject.class);
            if (doc == null || !doc.has("file") || !doc.get("file").isJsonPrimitive()) return;
            file = doc.get("file").getAsString();
        } catch (Exception e) {
            return;
        }
        if (doc.has("error") && doc.get("error").isJsonPrimitive()) {
            synchronized (ENTRIES) {
                PENDING.remove(file);
                ASSEMBLIES.remove(file);
                ENTRIES.put(file, new Entry(State.ERROR, null, null, null, System.currentTimeMillis()));
            }
            return;
        }
        String hash;
        int index;
        int total;
        String chunk;
        try {
            hash = doc.get("hash").getAsString();
            index = doc.get("index").getAsInt();
            total = doc.get("total").getAsInt();
            chunk = doc.get("chunk").getAsString();
        } catch (Exception e) {
            markError(file);
            return;
        }
        if (total < 1 || total > 8192 || index < 0 || index >= total) {
            markError(file);
            return;
        }
        String base64;
        synchronized (ENTRIES) {
            Assembly assembly = ASSEMBLIES.get(file);
            if (assembly == null || !hash.equalsIgnoreCase(assembly.hash())) {
                assembly = new Assembly(hash, new String[total], 0);
                ASSEMBLIES.put(file, assembly);
            }
            String[] parts = assembly.parts();
            if (parts.length != total) {
                assembly = new Assembly(hash, new String[total], 0);
                ASSEMBLIES.put(file, assembly);
                parts = assembly.parts();
            }
            if (parts[index] != null) return; // duplicate chunk
            parts[index] = chunk;
            int received = assembly.received() + 1;
            ASSEMBLIES.put(file, new Assembly(hash, parts, received));
            if (received < total) return;
            ASSEMBLIES.remove(file);
            PENDING.remove(file);
            StringBuilder joined = new StringBuilder();
            for (String part : parts) joined.append(part);
            base64 = joined.toString();
        }

        Entry old;
        synchronized (ENTRIES) {
            old = ENTRIES.get(file);
            if (old != null && old.state() == State.READY && hash.equalsIgnoreCase(old.hash())) return;
        }
        byte[] png;
        try {
            png = Base64.getDecoder().decode(base64);
        } catch (Exception e) {
            markError(file);
            return;
        }
        NativeImage image;
        try {
            image = NativeImage.read(new ByteArrayInputStream(png));
        } catch (Exception e) {
            LOGGER.warn("Could not decode menu preview for {}: {}", file, e.getMessage());
            markError(file);
            return;
        }
        if (image.getWidth() > 512 || image.getHeight() > 512) {
            image.close();
            markError(file);
            return;
        }
        int id;
        synchronized (ENTRIES) {
            id = ++nextId;
        }
        Identifier textureId = Identifier.fromNamespaceAndPath("diawars-client", "menu_preview/" + id);
        DynamicTexture texture = new DynamicTexture(() -> "diawars preview " + file, image);
        client.getTextureManager().register(textureId, texture);
        synchronized (ENTRIES) {
            if (old != null && old.dynamic() != null) {
                client.getTextureManager().release(old.texture());
                old.dynamic().close();
            }
            ENTRIES.put(file, new Entry(State.READY, hash, textureId, texture, 0L));
            // Evict least-recently-used READY entries past the cap so a long
            // gallery session cannot grow GPU memory without bound.
            while (ENTRIES.size() > MAX_ENTRIES) {
                String evictKey = null;
                for (java.util.Map.Entry<String, Entry> candidate : ENTRIES.entrySet()) {
                    if (candidate.getValue().state() == State.READY && !candidate.getKey().equals(file)) {
                        evictKey = candidate.getKey();
                        break;
                    }
                }
                if (evictKey == null) break;
                Entry evicted = ENTRIES.remove(evictKey);
                if (evicted != null && evicted.dynamic() != null) {
                    client.getTextureManager().release(evicted.texture());
                    evicted.dynamic().close();
                }
            }
        }
    }

    private static void markError(String file) {
        synchronized (ENTRIES) {
            PENDING.remove(file);
            ASSEMBLIES.remove(file);
            ENTRIES.put(file, new Entry(State.ERROR, null, null, null, System.currentTimeMillis()));
        }
    }

    public static State state(String file) {
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(file);
            return entry == null ? State.NONE : entry.state();
        }
    }

    public static Identifier textureOf(String file) {
        synchronized (ENTRIES) {
            Entry entry = ENTRIES.get(file);
            return entry != null && entry.state() == State.READY ? entry.texture() : null;
        }
    }

    /** Drops all textures and pending requests (called on disconnect). */
    public static void clear(Minecraft client) {
        synchronized (ENTRIES) {
            if (client != null) {
                for (Entry entry : ENTRIES.values()) {
                    if (entry.dynamic() != null) {
                        client.getTextureManager().release(entry.texture());
                        entry.dynamic().close();
                    }
                }
            }
            ENTRIES.clear();
            ASSEMBLIES.clear();
            PENDING.clear();
        }
    }
}

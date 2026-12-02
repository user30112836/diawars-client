package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;

import java.util.HashMap;
import java.util.Map;

/** Client-side cache of menu GUI section answers ({section, filter, data}). */
public final class MenuCache {
    private static final Map<String, JsonObject> LATEST = new HashMap<>();

    public interface JsonSender {
        boolean send(String json);
    }

    private static volatile JsonSender fetchSender;
    private static volatile JsonSender actionSender;
    private static volatile JsonSender pageSizeSender;

    private MenuCache() {
    }

    public static void init(JsonSender fetchSender, JsonSender actionSender, JsonSender pageSizeSender) {
        MenuCache.fetchSender = fetchSender;
        MenuCache.actionSender = actionSender;
        MenuCache.pageSizeSender = pageSizeSender;
    }

    public static boolean fetch(String section, String filter) {
        JsonSender sender = fetchSender;
        if (sender == null) return false;
        JsonObject doc = new JsonObject();
        doc.addProperty("section", section);
        doc.addProperty("filter", filter == null ? "" : filter);
        return sender.send(doc.toString());
    }

    public static boolean action(JsonObject doc) {
        JsonSender sender = actionSender;
        if (sender == null || doc == null) return false;
        return sender.send(doc.toString());
    }

    /** Tells the server how many gallery rows fit the current GUI. */
    public static boolean pageSize(int rows) {
        JsonSender sender = pageSizeSender;
        if (sender == null) return false;
        JsonObject doc = new JsonObject();
        doc.addProperty("rows", rows);
        return sender.send(doc.toString());
    }

    public static void put(String section, String filter, JsonObject data) {
        synchronized (LATEST) {
            LATEST.put(key(section, filter), data);
        }
    }

    public static JsonObject get(String section, String filter) {
        synchronized (LATEST) {
            return LATEST.get(key(section, filter));
        }
    }

    public static void clear() {
        synchronized (LATEST) {
            LATEST.clear();
        }
    }

    private static String key(String section, String filter) {
        return section + "|" + (filter == null ? "" : filter);
    }
}

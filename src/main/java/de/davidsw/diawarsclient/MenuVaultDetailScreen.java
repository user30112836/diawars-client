package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Details of a vault the player owns or was invited to (the "Anzeigen" view). */
public class MenuVaultDetailScreen extends MenuBaseScreen {
    private record Line(String text, int y, int color) {}

    private final String id;
    private JsonObject lastData;
    private int refetchIn = 40;
    private final List<Line> lines = new ArrayList<>();
    private int scrollOffset;
    private int maxScroll;

    public MenuVaultDetailScreen(Screen parent, String id) {
        super("Vault-Details", parent);
        this.id = id == null ? "" : id;
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        MenuCache.fetch("vault_detail", id);
        JsonObject data = MenuCache.get("vault_detail", id);
        lastData = data;
        render(data);
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch("vault_detail", id);
        }
        JsonObject data = MenuCache.get("vault_detail", id);
        if (data == null || (lastData != null && data.toString().equals(lastData.toString()))) return;
        lastData = data;
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        render(data);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int) (scrollY * 12)));
        if (next == scrollOffset) return true;
        scrollOffset = next;
        JsonObject data = MenuCache.get("vault_detail", id);
        if (data != null) {
            this.clearWidgets(); this.clearIcons();
            this.lines.clear();
            render(data);
        }
        return true;
    }

    private void render(JsonObject data) {
        if (data == null || (data.has("error") && data.get("error").isJsonPrimitive())) {
            addBackButton(this.height - 34);
            return;
        }
        int w = Math.min(340, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int y = 40 - scrollOffset;

        line("Das Vault " + str(data, "name", "?") + " ist bei " + str(data, "location", "?")
            + " mit " + num(data, "diamonds", 0) + " Dias", y, 0xFF55FFFF);
        y += 16;
        JsonArray members = data.has("members") && data.get("members").isJsonArray()
            ? data.getAsJsonArray("members") : new JsonArray();
        for (JsonElement el : members) {
            if (!el.isJsonObject()) continue;
            JsonObject member = el.getAsJsonObject();
            String suffix = bool(member, "owner", false) ? " (Besitzer)" : "";
            line("- " + str(member, "name", "?") + suffix, y, 0xFFFFFFFF);
            y += 14;
        }

        maxScroll = Math.max(0, (y + scrollOffset) - (this.height - 48));
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        this.addRenderableWidget(Button.builder(Component.literal("+ Weitere Infos"), p -> {
            JsonObject o = new JsonObject();
            o.addProperty("menu", "vault_detail");
            o.addProperty("action", "info");
            o.addProperty("id", id);
            MenuCache.action(o);
        }).bounds(x, this.height - 34, w, 20).build());
        addBackButton(this.height - 34);
    }

    private void line(String text, int y, int color) {
        lines.add(new Line(text, y, color));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        JsonObject data = MenuCache.get("vault_detail", id);
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)),
                this.width / 2, this.height / 2, 0xFFFF5555);
            return;
        }
        for (Line l : lines) {
            if (l.y() < 28 || l.y() > this.height - 44) continue;
            extractor.centeredText(this.font, Component.literal(cut(l.text(), this.width - margin * 2)),
                this.width / 2, l.y(), l.color());
        }
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static int num(JsonObject o, String key, int fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isNumber()
            ? o.get(key).getAsInt() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isBoolean()
            ? o.get(key).getAsBoolean() : fallback;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}

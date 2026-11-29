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

public class MenuVaultListScreen extends MenuBaseScreen {
    private int page = 0;
    private JsonObject lastData;
    private int refetchIn = 40;

    public MenuVaultListScreen(Screen parent) {
        super("Vault-Liste", parent);
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        MenuCache.fetch("vault_list", String.valueOf(page));
        render(MenuCache.get("vault_list", String.valueOf(page)));
    }

    @Override public void tick() { if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("vault_list", String.valueOf(page)); }
        JsonObject data = MenuCache.get("vault_list", String.valueOf(page));
        if (data != null && data != lastData) {
            lastData = data;
            this.clearWidgets(); this.clearIcons();
            render(data);
        }
    }

    private void render(JsonObject data) {
        if (data == null) { addBackButton(this.height - 34); return; }
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);
        JsonArray items = data.has("items") && data.get("items").isJsonArray() ? data.getAsJsonArray("items") : new JsonArray();

        int y = 34;
        int btnW = Math.min(300, this.width - margin * 2);
        int x = (this.width - btnW) / 2;
        List<JsonObject> list = new ArrayList<>();
        for (JsonElement el : items) if (el.isJsonObject()) list.add(el.getAsJsonObject());
        for (JsonObject it : list) {
            if (y > this.height - 80) break;
            String name = getStr(it, "name", "?");
            String team = getStr(it, "team", "");
            boolean claimed = it.has("claimed") && it.get("claimed").getAsBoolean();
            String owner = getStr(it, "owner", "");
            int diamonds = getInt(it, "diamonds", 0);
            String label = name + " (" + team + ") - " + (claimed ? "Beansprucht von " + owner : "Frei") + " - " + diamonds + " Diamanten";
            String id = getStr(it, "id", "");
            Button b = Button.builder(Component.literal(cut(label, btnW - 10)), press -> {
                JsonObject action = new JsonObject();
                action.addProperty("menu", "vault_list");
                action.addProperty("action", "click");
                action.addProperty("id", id);
                MenuCache.action(action);
            }).bounds(x, y, btnW, 20).build();
            addIconButton(b, "chest");
            y += 24;
        }

        int navY = this.height - 58;
        int navW = 90;
        int gap = 8;
        int totalW = navW * 2 + gap;
        int nx = (this.width - totalW) / 2;
        Button prev = Button.builder(Component.literal("◄ Zurück"), p -> changePage(-1)).bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal("Weiter ►"), p -> changePage(1)).bounds(nx + navW + gap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);

        addBackButton(this.height - 34);
    }

    private void changePage(int delta) {
        page = Math.max(0, page + delta);
        lastData = null;
        MenuCache.fetch("vault_list", String.valueOf(page));
        this.clearWidgets(); this.clearIcons();
        render(MenuCache.get("vault_list", String.valueOf(page)));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        JsonObject data = MenuCache.get("vault_list", String.valueOf(page));
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
        } else {
            int totalPages = getInt(data, "totalPages", 1);
            int total = getInt(data, "total", 0);
            extractor.centeredText(this.font, Component.literal("Seite " + (page + 1) + "/" + totalPages + " (" + total + " Vaults)"), this.width / 2, 22, 0xFFAAAAAA);
        }
    }

    private static String getStr(JsonObject o, String k, String d) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : d; }
    private static int getInt(JsonObject o, String k, int d) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsInt() : d; }
    private String cut(String s, int maxWidth) { if (this.font.width(s) <= maxWidth) return s; return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "..."; }
}

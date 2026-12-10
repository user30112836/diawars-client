package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/** Invite dialog: inviting happens only over the player list (per-row button). */
public class MenuVaultInviteScreen extends MenuBaseScreen {
    private static final int LIST_TOP = 42;

    private final List<String> suggestions;
    private final List<PlayerRows.Row> rows = new ArrayList<>();
    private int scrollOffset;
    private int maxScroll;

    public MenuVaultInviteScreen(Screen parent, List<String> suggestions) {
        super("Spieler einladen", parent);
        this.suggestions = suggestions;
    }

    @Override
    protected void init() {
        layout();
    }

    /** Rebuilds all widgets; also used after scrolling and on window resize. */
    private void layout() {
        this.clearWidgets(); this.clearIcons();
        this.rows.clear();

        int w = Math.min(340, this.width - margin * 2);
        int x = (this.width - w) / 2;
        int listBottom = this.height - 40;
        maxScroll = Math.max(0, suggestions.size() * PlayerRows.STRIDE - (listBottom - LIST_TOP));
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        int btnW = PlayerRows.buttonWidth(w);
        int buttonX = x + w - btnW - 4;
        int y = LIST_TOP - scrollOffset;
        for (String name : suggestions) {
            // Only rows fully inside the list area get a button; the rest come
            // into view when scrolling (so no invisible/overlapping buttons).
            if (name != null && y >= LIST_TOP && y + PlayerRows.HEIGHT <= listBottom) {
                String suggestion = name;
                this.addRenderableWidget(Button.builder(Component.literal("Einladen"),
                    p -> submit(suggestion)).bounds(buttonX, PlayerRows.buttonY(y), btnW, 20).build());
                rows.add(PlayerRows.create(suggestion, PlayerHeadCache.lookup(uuidOf(suggestion), suggestion),
                    x, y, w, buttonX));
            }
            y += PlayerRows.STRIDE;
        }

        addBackButton(this.height - 34);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int) (scrollY * 12)));
        if (next == scrollOffset) return true;
        scrollOffset = next;
        layout();
        return true;
    }

    /** Suggestions are online players, so their UUID comes from the tab list. */
    private String uuidOf(String name) {
        if (this.minecraft == null || this.minecraft.getConnection() == null) return "";
        PlayerInfo info = this.minecraft.getConnection().getPlayerInfo(name);
        return info == null ? "" : info.getProfile().id().toString();
    }

    private void submit(String name) {
        if (name == null || name.trim().isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("menu", "vault");
        o.addProperty("action", "click");
        o.addProperty("button", "invite");
        o.addProperty("name", name.trim());
        MenuCache.action(o);
        this.onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        int listBottom = this.height - 40;
        PlayerRows.drawBackgrounds(extractor, rows, LIST_TOP, listBottom);
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        PlayerRows.drawContents(extractor, this.font, rows, LIST_TOP, listBottom);
        extractor.centeredText(this.font, Component.literal("Wähle ein Teammitglied aus"),
            this.width / 2, 30, 0xFFAAAAAA);
        if (rows.isEmpty()) {
            extractor.centeredText(this.font, Component.literal("Keine verfügbaren Teammitglieder"),
                this.width / 2, LIST_TOP + 2, 0xFF888888);
        }
    }
}

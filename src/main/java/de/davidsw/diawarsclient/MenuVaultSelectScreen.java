package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Chooser shown before the vault menu whenever the player is invited
 * somewhere. Same interface/pagination as the gallery list: the client
 * reports its fit-rows via the page-size handshake, the server sends only
 * that page, a count header sits at the top and the small {@code < x/y >}
 * selector at the bottom center. Rows are owner head | name | open button.
 */
public class MenuVaultSelectScreen extends MenuBaseScreen {
    private static final String SECTION = "vault_select";
    // List geometry like MenuImageScreen: rows start below the header line
    // and may extend to 44px above the bottom edge (page selector at
    // height-28, the claim "+" button in the bottom-right corner).
    private static final int ROW_TOP = 44;
    private static final int ROW_BOTTOM_RESERVE = 44;

    private final List<PlayerRows.Row> rows = new ArrayList<>();
    private JsonObject lastData;
    private int refetchIn = 40;
    private int page = 0;

    public MenuVaultSelectScreen(Screen parent) {
        super("Vault auswählen", parent);
    }

    private int fitRows() {
        return Math.max(1, (this.height - ROW_TOP - ROW_BOTTOM_RESERVE
                + (PlayerRows.STRIDE - PlayerRows.HEIGHT)) / PlayerRows.STRIDE);
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        this.rows.clear();
        // Re-entering the screen: force a full re-render (see MenuImageScreen).
        this.lastData = null;
        MenuCache.pageSize(fitRows());
        MenuCache.fetch(SECTION, String.valueOf(page));
        layout(MenuCache.get(SECTION, String.valueOf(page)));
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch(SECTION, String.valueOf(page));
        }
        JsonObject data = MenuCache.get(SECTION, String.valueOf(page));
        if (data != null && (lastData == null || !data.equals(lastData))) {
            this.clearWidgets(); this.clearIcons();
            this.rows.clear();
            layout(data);
            lastData = data;
        }
    }

    private void changePage(int delta) {
        page = Math.max(0, page + delta);
        lastData = null;
        MenuCache.fetch(SECTION, String.valueOf(page));
        this.clearWidgets(); this.clearIcons();
        this.rows.clear();
        layout(MenuCache.get(SECTION, String.valueOf(page)));
    }

    /** Only entries the rows below can actually open. */
    private static List<JsonObject> validItems(JsonObject data) {
        List<JsonObject> result = new ArrayList<>();
        if (data == null) return result;
        for (JsonElement el : array(data, "items")) {
            if (!el.isJsonObject()) continue;
            JsonObject vault = el.getAsJsonObject();
            if (!str(vault, "id", "").isBlank()) result.add(vault);
        }
        return result;
    }

    private void layout(JsonObject data) {
        try {
            layoutBody(data);
        } finally {
            addBackButton(this.height - 34);
        }
    }

    private void layoutBody(JsonObject data) {
        if (data == null) return;
        if (data.has("error") && data.get("error").isJsonPrimitive()) return;
        page = getInt(data, "page", page);
        int totalPages = getInt(data, "totalPages", 1);

        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;

        // Bottom-right icon row (like the gallery upload corner): the vault
        // list lives here whenever this selector is shown; the claim "+" sits
        // to its right when claiming is possible.
        {
            int icon = CloseButton.SIZE;
            boolean canClaim = bool(data, "canClaim", false);
            int[] fit = UiFit.fit(new int[] { icon, icon }, 8, this.width - margin * 2, icon, 4);
            int gap = fit[2];
            int totalW = canClaim ? icon * 2 + gap : icon;
            int ix = this.width - margin - totalW;
            int iy = this.height - icon - margin;
            this.addRenderableWidget(VaultIcons.create(ix, iy, VaultIcons.LIST, "Vault-Liste",
                b -> {
                    JsonObject o = new JsonObject();
                    o.addProperty("menu", "vault");
                    o.addProperty("action", "click");
                    o.addProperty("button", "list");
                    MenuCache.action(o);
                }));
            if (canClaim) {
                // No nearby vault to claim (none near, already claimed or wrong
                // team): keep the "+" visible but disabled instead of offering a
                // claim that can only fail server-side.
                JsonObject nearby = data.has("nearby") && data.get("nearby").isJsonObject()
                    ? data.getAsJsonObject("nearby") : null;
                boolean nearbyAvailable = nearby != null && bool(nearby, "available", false);
                IconButton claimButton = VaultIcons.create(ix + icon + gap, iy,
                        VaultIcons.ADD, "Vault beanspruchen",
                        b -> {
                            JsonObject o = new JsonObject();
                            o.addProperty("menu", "vault");
                            o.addProperty("action", "click");
                            o.addProperty("button", "claim");
                            MenuCache.action(o);
                            openChild(new MenuVaultScreen(this, ""));
                        });
                claimButton.active = nearbyAvailable;
                if (!nearbyAvailable) {
                    claimButton.setTooltip(Tooltip.create(Component.literal("Kein verfügbares Vault in der Nähe")));
                }
                this.addRenderableWidget(claimButton);
            }
        }

        int btnW = PlayerRows.buttonWidth(w);
        int buttonX = x + w - btnW - 4;
        int y = ROW_TOP;
        for (JsonObject vault : validItems(data)) {
            String name = str(vault, "name", "?");
            String owner = str(vault, "owner", "?");
            boolean own = "owner".equals(str(vault, "role", ""));
            String label = own ? name : name + " (von " + owner + ")";
            String vaultId = str(vault, "id", "");
            this.addRenderableWidget(Button.builder(Component.literal("Öffnen"),
                p -> openChild(new MenuVaultScreen(this, vaultId)))
                .bounds(buttonX, PlayerRows.buttonY(y), btnW, 20).build());
            rows.add(PlayerRows.create(label,
                PlayerHeadCache.lookup(str(vault, "ownerUuid", ""), owner),
                x, y, w, buttonX));
            y += PlayerRows.STRIDE;
        }

        // Page selector like the gallery/vault list: small </> buttons with
        // the page number between them (drawn in extractRenderState).
        int navY = this.height - 28;
        int navW = 24; int navGap = 6; int labelW = 48;
        int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
        Button prev = Button.builder(Component.literal("<"), p -> changePage(-1))
                .bounds(nx, navY, navW, 20).build();
        prev.active = page > 0;
        Button next = Button.builder(Component.literal(">"), p -> changePage(1))
                .bounds(nx + navW + navGap + labelW + navGap, navY, navW, 20).build();
        next.active = page < totalPages - 1;
        this.addRenderableWidget(prev);
        this.addRenderableWidget(next);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        int listBottom = this.height - ROW_BOTTOM_RESERVE;
        PlayerRows.drawBackgrounds(extractor, rows, ROW_TOP, listBottom);
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        PlayerRows.drawContents(extractor, this.font, rows, ROW_TOP, listBottom);
        JsonObject data = MenuCache.get(SECTION, String.valueOf(page));
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            extractor.centeredText(this.font, Component.literal(cut(data.get("error").getAsString(), this.width - 40)),
                this.width / 2, this.height / 2, 0xFFFF5555);
            return;
        }
        extractor.centeredText(this.font, Component.literal(getInt(data, "total", 0) + " Vaults"),
            this.width / 2, 27, 0xFFAAAAAA);
        extractor.centeredText(this.font, Component.literal(
                (getInt(data, "page", page) + 1) + "/" + getInt(data, "totalPages", 1)),
            this.width / 2, this.height - 28 + 6, 0xFFAAAAAA);
        JsonObject nearby = data.has("nearby") && data.get("nearby").isJsonObject()
            ? data.getAsJsonObject("nearby") : null;
        if (bool(data, "canClaim", false) && nearby != null && bool(nearby, "available", false)) {
            extractor.centeredText(this.font, Component.literal(cut(
                    "Vault " + str(nearby, "name", "?") + " bei " + str(nearby, "location", "?") + " ist verfügbar",
                    this.width - 40)),
                this.width / 2, this.height - 40, 0xFF55FFFF);
        }
        if (getInt(data, "total", 0) == 0) {
            extractor.centeredText(this.font, Component.literal("Keine Vaults verfügbar"),
                this.width / 2, ROW_TOP + 8, 0xFF888888);
        }
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : fallback;
    }

    private static int getInt(JsonObject o, String k, int d) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber()
            ? o.get(k).getAsInt() : d;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("..."))) + "...";
    }
}

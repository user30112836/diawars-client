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

/**
 * Client-side vault management screen for one selected vault. The server
 * sends the state in the {@code vault} section, filtered by the vault id
 * picked in {@link MenuVaultSelectScreen} (empty = owned vault, or the only
 * invitation). Owners manage members; invited players see a read-only view.
 */
public class MenuVaultScreen extends MenuBaseScreen {
    private static final String SECTION = "vault";

    private record Line(String text, int y, int color) {}
    /** One labeled info row (label gray, value colored) on the Info tab. */
    private record InfoRow(String label, String value, int y, int color) {}

    private final String vaultId;
    private JsonObject lastData;
    private int refetchIn = 40;
    private final List<Line> lines = new ArrayList<>();
    private final List<InfoRow> infoRows = new ArrayList<>();
    private final List<PlayerRows.Row> rows = new ArrayList<>();
    private int scrollOffset;
    private int maxScroll;
    private int memberPage = 0;
    private int memberTotalPages = 1;
    /** False = "Vault" info tab, true = "Mitnutzer" player-list tab. */
    private boolean membersTab = false;

    /** How many member rows fit this GUI height (reported to the server, gallery-style). */
    private int fitMemberRows() {
        // Members start below the tab row (~74px); list geometry like the gallery.
        return Math.max(1, (this.height - 74 - 44
                + (PlayerRows.STRIDE - PlayerRows.HEIGHT)) / PlayerRows.STRIDE);
    }

    /** Section filter: {@code vaultId|page} (member paging is server-side). */
    private String fetchFilter() {
        return vaultId + "|" + memberPage;
    }

    public MenuVaultScreen(Screen parent) {
        this(parent, "");
    }

    public MenuVaultScreen(Screen parent, String vaultId) {
        super("Vault-Verwaltung", parent);
        this.vaultId = vaultId == null ? "" : vaultId;
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        this.infoRows.clear();
        this.rows.clear();
        MenuCache.pageSize(fitMemberRows());
        MenuCache.fetch(SECTION, fetchFilter());
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        lastData = data;
        if (data != null) {
            render(data);
        } else {
            addBackButton(this.height - 34);
        }
    }

    @Override
    public void tick() {
        if (--refetchIn <= 0) {
            refetchIn = 40;
            MenuCache.fetch(SECTION, fetchFilter());
        }
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        if (data == null || (lastData != null && data.equals(lastData))) return;
        lastData = data;
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        this.infoRows.clear();
        this.rows.clear();
        render(data);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll <= 0) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int) (scrollY * 12)));
        if (next == scrollOffset) return true;
        scrollOffset = next;
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        if (data != null) {
            this.clearWidgets(); this.clearIcons();
            this.lines.clear();
        this.infoRows.clear();
            this.rows.clear();
            render(data);
        }
        return true;
    }

    private void render(JsonObject data) {
        if (data.has("error") && data.get("error").isJsonPrimitive()) {
            line(data.get("error").getAsString(), this.height / 2, 0xFFFF5555);
            addBackButton(this.height - 34);
            return;
        }

        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;

        String selectedId = str(data, "vaultId", "");
        boolean hasSelected = !selectedId.isBlank();
        // When this screen was opened from the selector, the vault-list
        // button lives there instead of here.
        boolean fromSelector = parent instanceof MenuVaultSelectScreen;
        boolean canManage = bool(data, "canManage", true);
        int y = (hasSelected ? 74 : 36) - scrollOffset;

        if (hasSelected) {
            String owner = str(data, "owner", "");
            addTabRow();
            if (!membersTab) {
                // Structured info rows (label left, value right) instead of prose lines.
                infoRow("Name", str(data, "name", "?"), y, 0xFFFFFFFF);
                y += 16;
                infoRow("Rolle", canManage ? "Besitzer" : "Mitnutzer", y, 0xFFFFFFFF);
                y += 16;
                if (!owner.isBlank()) {
                    infoRow("Besitzer", owner, y, 0xFFFFFFFF);
                    y += 16;
                }
                infoRow("Position", str(data, "location", "?"), y, 0xFFFFFFFF);
                y += 16;
                String team = str(data, "team", "");
                if (!team.isBlank()) {
                    // Color by teamKey; fall back to the default display names
                    // so older servers (without teamKey) still color correctly.
                    String teamKey = str(data, "teamKey", "");
                    int teamColor = 0xFFFFFFFF;
                    if (teamKey.equals("TEAM_A") || team.equals("Team A")) teamColor = 0xFF55FF55;
                    else if (teamKey.equals("TEAM_B") || team.equals("Team B")) teamColor = 0xFF5555FF;
                    infoRow("Team", team, y, teamColor);
                    y += 16;
                }
                infoRow("Diamanten", String.valueOf(num(data, "diamonds", 0)), y, 0xFF55FFFF);
                y += 16;
                infoRow("Nutzer", num(data, "membersTotal", 0) + " gesamt", y, 0xFFFFFFFF);
                y += 16;
            }

            memberTotalPages = 1;
            if (membersTab) {
            JsonArray members = array(data, "members");
            if (members.isEmpty()) {
                line("Du hast keine Mitnutzer", y, 0xFFAAAAAA);
                y += 14;
            } else {
                // Server already sliced this page of members (gallery-style).
                memberTotalPages = Math.max(1, num(data, "membersTotalPages", 1));
                memberPage = num(data, "membersPage", memberPage);

                int btnW = PlayerRows.buttonWidth(w);
                int buttonX = x + w - btnW - 4;
                for (JsonElement el : members) {
                    if (!el.isJsonObject()) continue;
                    JsonObject member = el.getAsJsonObject();
                    String name = str(member, "name", "?");
                    if (canManage && !bool(member, "owner", false)) {
                        this.addRenderableWidget(Button.builder(Component.literal("Entfernen"), p -> {
                            JsonObject o = baseAction("ban");
                            o.addProperty("name", name);
                            openChild(new MenuVaultConfirmScreen(this, "Mitnutzer entfernen",
                                "Soll " + name + " aus deinem Vault entfernt werden?", "Entfernen", o));
                        }).bounds(buttonX, PlayerRows.buttonY(y), btnW, 20).build());
                    }
                    String label = bool(member, "owner", false) ? name + " (Besitzer)" : name;
                    rows.add(PlayerRows.create(label, PlayerHeadCache.lookup(str(member, "uuid", ""), name),
                        x, y, w, buttonX));
                    y += PlayerRows.STRIDE;
                }
                y -= PlayerRows.STRIDE - PlayerRows.HEIGHT;
            }

            // Page selector like the gallery/vault list: small </> buttons
            // with the page number between them (drawn in extractRenderState).
            if (memberTotalPages > 1) {
                int navY = this.height - 28;
                int navW = 24; int navGap = 6; int labelW = 48;
                int nx = (this.width - (navW * 2 + navGap * 2 + labelW)) / 2;
                Button prev = Button.builder(Component.literal("<"), p -> changeMemberPage(-1))
                    .bounds(nx, navY, navW, 20).build();
                prev.active = memberPage > 0;
                Button next = Button.builder(Component.literal(">"), p -> changeMemberPage(1))
                    .bounds(nx + navW + navGap + labelW + navGap, navY, navW, 20).build();
                next.active = memberPage < memberTotalPages - 1;
                this.addRenderableWidget(prev);
                this.addRenderableWidget(next);
            }
            }

            int icon = CloseButton.SIZE;
            if (canManage) {
                int iconCount = fromSelector ? 3 : 4;
                int[] widths = new int[iconCount];
                java.util.Arrays.fill(widths, icon);
                int[] icons = UiFit.fit(widths, 8, this.width - margin * 2, icon, 4);
                int iconGap = icons[icons.length - 1];
                int totalW = icon * iconCount + iconGap * (iconCount - 1);
                int ix = this.width - margin - totalW;
                int iy = this.height - icon - margin;
                int slot = 0;
                if (!fromSelector) {
                    this.addRenderableWidget(VaultIcons.create(ix, iy, VaultIcons.LIST, "Vault-Liste",
                        p -> MenuCache.action(baseAction("list"))));
                    slot++;
                }
                this.addRenderableWidget(VaultIcons.create(ix + slot * (icon + iconGap), iy, VaultIcons.EDIT, "Name ändern",
                    p -> openChild(new MenuVaultRenameScreen(this, str(data, "customName", str(data, "name", ""))))));
                slot++;
                this.addRenderableWidget(VaultIcons.create(ix + slot * (icon + iconGap), iy, VaultIcons.EXIT, "Vault verlassen",
                    p -> openChild(new MenuVaultConfirmScreen(this, "Vault freigeben",
                        "Bist du dir sicher, dass du dieses Vault verlassen möchtest?\nAndere können dieses Vault dann beanspruchen.",
                        "Sicher", baseAction("unclaim")))));
                slot++;
                this.addRenderableWidget(VaultIcons.create(ix + slot * (icon + iconGap), iy, VaultIcons.ADD, "Mitnutzer einladen",
                    p -> openChild(new MenuVaultInviteScreen(this, strings(array(data, "inviteSuggestions"))))));
            } else {
                int iconCount = fromSelector ? 1 : 2;
                int[] widths = new int[iconCount];
                java.util.Arrays.fill(widths, icon);
                int[] icons = UiFit.fit(widths, 8, this.width - margin * 2, icon, 4);
                int iconGap = icons[icons.length - 1];
                int totalW = icon * iconCount + iconGap * Math.max(0, iconCount - 1);
                int ix = this.width - margin - totalW;
                int iy = this.height - icon - margin;
                int slot = 0;
                if (!fromSelector) {
                    this.addRenderableWidget(VaultIcons.create(ix, iy, VaultIcons.LIST, "Vault-Liste",
                        p -> MenuCache.action(baseAction("list"))));
                    slot++;
                }
                String leaveId = selectedId;
                String leaveOwner = owner;
                this.addRenderableWidget(VaultIcons.create(ix + slot * (icon + iconGap), iy, VaultIcons.EXIT, "Vault verlassen",
                    p -> {
                        JsonObject o = baseAction("leave");
                        o.addProperty("id", leaveId);
                        openChild(new MenuVaultConfirmScreen(this, "Vault verlassen",
                            "Möchtest du das Vault von " + leaveOwner + " verlassen?\n"
                                + "Du kannst dann keine Diamantblöcke mehr darin platzieren.",
                            "Verlassen", o));
                    }));
            }
        } else if (!vaultId.isBlank()) {
            // The filtered vault is gone or no longer accessible (e.g. just left it).
            line("Kein Zugriff auf dieses Vault", y, 0xFFAAAAAA);
            y += 14;
            addButton(x, y, w, "Vault auswählen", () -> openChild(new MenuVaultSelectScreen(this)));
            y += 26;
        } else {
            JsonObject nearby = data.has("nearby") && data.get("nearby").isJsonObject()
                ? data.getAsJsonObject("nearby") : null;
            if (nearby != null && bool(nearby, "available", false)) {
                line("Vault " + str(nearby, "name", "?") + " bei " + str(nearby, "location", "?") + " ist verfügbar",
                    y, 0xFF55FFFF);
                y += 14;
                addButton(x, y, w, "Vault beanspruchen", () -> {
                    JsonObject o = baseAction("claim");
                    o.addProperty("id", str(nearby, "id", ""));
                    MenuCache.action(o);
                });
                y += 26;
            } else {
                line("Du hast kein Vault", y, 0xFFAAAAAA);
                y += 14;
                Button claim = addButton(x, y, w, "Vault beanspruchen", () -> MenuCache.action(baseAction("claim")));
                claim.active = bool(data, "canClaimHere", false);
                y += 26;
            }
            int icon = CloseButton.SIZE;
            if (!fromSelector) {
                this.addRenderableWidget(VaultIcons.create(this.width - margin - icon, this.height - icon - margin,
                    VaultIcons.LIST, "Vault-Liste", p -> MenuCache.action(baseAction("list"))));
            }
        }

        maxScroll = Math.max(0, (y + scrollOffset) - (this.height - 44));
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));
        addBackButton(this.height - 34);
    }

    /** Tab row like the tabbed main menu: active tab shown selected, not clickable. */
    private void addTabRow() {
        String[] labels = {"Info", "Nutzer"};
        int[] widths = {96, 96};

        int available = Math.max(1, this.width - margin * 2);
        int[] fit = UiFit.fit(widths, 8, available, 24, 2);

        int total = 0;
        for (int i = 0; i < widths.length; i++) total += fit[i];
        int gap = fit[fit.length - 1]; // UiFit returns widths.length + 1 entries
        total += gap * Math.max(0, widths.length - 1);

        int x = (this.width - total) / 2;
        int y = this.margin + 24;
        for (int i = 0; i < labels.length; i++) {
            boolean active = (i == 1) == membersTab;
            int tw = fit[i];
            boolean targetMembers = i == 1;
            Button tabButton = Button.builder(Component.literal(cut(labels[i], Math.max(0, tw - 8))),
                    press -> selectTab(targetMembers))
                .bounds(x, y, tw, 20)
                .build();
            tabButton.active = !active;
            this.addRenderableWidget(tabButton);
            x += tw + gap;
        }
    }

    private void selectTab(boolean members) {
        if (members == membersTab) return;
        membersTab = members;
        scrollOffset = 0;
        maxScroll = 0;
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        this.infoRows.clear();
        this.rows.clear();
        if (data != null) {
            render(data);
        } else {
            addBackButton(this.height - 34);
        }
    }

    private void changeMemberPage(int delta) {
        // Like the gallery: only clamp below; the server syncs the page back.
        memberPage = Math.max(0, memberPage + delta);
        scrollOffset = 0;
        lastData = null;
        MenuCache.fetch(SECTION, fetchFilter());
        this.clearWidgets(); this.clearIcons();
        this.lines.clear();
        this.infoRows.clear();
        this.rows.clear();
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        if (data != null) {
            render(data);
        } else {
            addBackButton(this.height - 34);
        }
    }

    private Button addButton(int x, int y, int w, String label, Runnable press) {
        Button b = Button.builder(Component.literal(cut(label, Math.max(10, w - 10))), p -> press.run())
            .bounds(x, y, w, 20).build();
        this.addRenderableWidget(b);
        return b;
    }

    private JsonObject baseAction(String button) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", SECTION);
        o.addProperty("action", "click");
        o.addProperty("button", button);
        return o;
    }

    private void line(String text, int y, int color) {
        lines.add(new Line(text, y, color));
    }

    private void infoRow(String label, String value, int y, int color) {
        infoRows.add(new InfoRow(label, value, y, color));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        JsonObject data = MenuCache.get(SECTION, fetchFilter());
        // With member paging, reserve the gallery-style bottom area (44px).
        boolean paged = membersTab && data != null && num(data, "membersTotalPages", 1) > 1;
        int maxY = paged ? this.height - 44 : this.height - 36;
        PlayerRows.drawBackgrounds(extractor, rows, 28, maxY);
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        PlayerRows.drawContents(extractor, this.font, rows, 28, maxY);
        if (data == null) {
            extractor.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA);
            return;
        }
        if (paged) {
            // Count header + page number between the selector buttons,
            // like the gallery/vault lists.
            extractor.centeredText(this.font, Component.literal(
                    num(data, "membersTotal", 0) + " Nutzer"),
                this.width / 2, 27, 0xFFAAAAAA);
            extractor.centeredText(this.font, Component.literal(
                    (num(data, "membersPage", memberPage) + 1) + "/" + num(data, "membersTotalPages", 1)),
                this.width / 2, this.height - 28 + 6, 0xFFAAAAAA);
        }
        // Info tab: labeled rows, label left (gray), value in a fixed column.
        int infoW = Math.min(360, this.width - margin * 2);
        int infoX = (this.width - infoW) / 2;
        for (InfoRow r : infoRows) {
            if (r.y() < 28 || r.y() > maxY) continue;
            extractor.text(this.font, Component.literal(r.label() + ":"),
                infoX + 8, r.y(), 0xFFAAAAAA);
            extractor.text(this.font, Component.literal(cut(r.value(), Math.max(20, infoW - 126))),
                infoX + 118, r.y(), r.color());
        }
        for (Line l : lines) {
            if (l.y() < 28 || l.y() > maxY) continue;
            extractor.centeredText(this.font, Component.literal(cut(l.text(), this.width - margin * 2)),
                this.width / 2, l.y(), l.color());
        }
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static List<String> strings(JsonArray array) {
        List<String> out = new ArrayList<>();
        for (JsonElement el : array) if (el.isJsonPrimitive()) out.add(el.getAsString());
        return out;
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

package de.davidsw.diawarsclient;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Server-requested mod whitelist dialog ("Erlaubte Mods"): shows every mod of
 * the server's allowed-mods section by display name in a centred column and
 * lets the player request a new mod — entering its display name is enough.
 * Submitted requests go to {@code diawars:whitelist_request} (see
 * {@link WhitelistRequestPayload}) and are answered in chat by the server.
 * Enter in the request field submits, Esc closes.
 *
 * <p>The dialog JSON ({@code {"mods": [...], "installed": [...],
 * "requestMax": 40}}) comes from the {@code diawars:whitelist_dialog}
 * payload. {@code installed} lists the display names of the allowed mods the
 * player already has loaded; those rows are drawn yellow with an
 * "installiert" label on the right.</p>
 *
 * <p>Filtering (all client-side, combined with AND): a search field matches
 * display names case-insensitively by substring, and a status row
 * (Alle / Installiert / Nicht installiert) narrows the list by install state.
 * The count line above the list shows how many of the server's mods are
 * currently shown; when a filter leaves no rows, an empty state offers to
 * reset both filters.</p>
 */
public class WhitelistScreen extends Screen {
    private static final Gson GSON = new Gson();
    private static final int LIST_ITEM_HEIGHT = 20;
    private static final int FIELD_HEIGHT = 20;
    /** Widest content column; like the other menu screens it shrinks with the GUI. */
    private static final int COLUMN_MAX_WIDTH = 340;
    private static final int SEARCH_Y = 26;
    private static final int FILTER_Y = 50;
    private static final int COUNT_Y = 74;
    private static final int LIST_TOP = 90;
    private static final int GRAY_COLOR = 0xFFAAAAAA;
    private static final int INSTALLED_COLOR = 0xFFFFFF55;

    /** Install-state filter; the segmented row below the search field. */
    private enum StatusFilter {
        ALL, INSTALLED, MISSING
    }

    /** Sends the request JSON on the whitelist_request channel; false = dropped. */
    public interface RequestSender {
        boolean send(String json);
    }

    private static volatile RequestSender requestSender;

    public static void initRequestSender(RequestSender sender) {
        requestSender = sender;
    }

    private final List<String> mods;
    /** Lowercased display names the player already has loaded (yellow rows). */
    private final Set<String> installed;
    private final int installedCount;
    private final int requestMax;

    private StatusFilter statusFilter = StatusFilter.ALL;
    private ModList modList;
    private StringWidget headerLabel;
    private EditBox searchBox;
    private EditBox requestBox;
    private Button clearSearchButton;
    private Button resetFilterButton;
    private final Button[] filterButtons = new Button[StatusFilter.values().length];
    private Button requestButton;
    private boolean initialFocusDone;
    /** Scroll amount to re-apply after a resize re-init (-1 = none). */
    private double pendingScrollRestore = -1;
    /** Rows of the last refreshList(); drives the empty state. */
    private int shownCount;
    private int columnX;
    private int columnWidth = COLUMN_MAX_WIDTH;
    private Screen parent;

    public void setParent(Screen parent) {
        this.parent = parent;
    }

    /**
     * Parses the {@code diawars:whitelist_dialog} JSON document and builds the
     * screen, or returns null when the payload is broken (then the dialog
     * simply does not open).
     */
    public static WhitelistScreen parseOrNull(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonObject doc = GSON.fromJson(json, JsonObject.class);
            if (doc == null) {
                return null;
            }
            List<String> mods = new ArrayList<>();
            JsonArray modsArray = doc.getAsJsonArray("mods");
            if (modsArray != null) {
                for (var element : modsArray) {
                    if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                        mods.add(element.getAsString());
                    }
                }
            }
            int requestMax = doc.has("requestMax") && doc.get("requestMax").getAsJsonPrimitive().isNumber()
                    ? doc.get("requestMax").getAsInt() : 40;
            Set<String> installed = new HashSet<>();
            JsonArray installedArray = doc.getAsJsonArray("installed");
            if (installedArray != null) {
                for (var element : installedArray) {
                    if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                        installed.add(element.getAsString().toLowerCase(Locale.ROOT));
                    }
                }
            }
            return new WhitelistScreen(mods, installed, requestMax);
        } catch (Exception e) {
            LogUtils.getLogger().warn("Failed to parse whitelist dialog.", e);
            return null;
        }
    }

    private WhitelistScreen(List<String> mods, Set<String> installed, int requestMax) {
        super(Component.literal("Erlaubte Mods"));
        this.mods = mods;
        this.installed = installed;
        this.requestMax = Math.max(1, requestMax);
        int count = 0;
        for (String mod : mods) {
            if (installed.contains(mod.toLowerCase(Locale.ROOT))) {
                count++;
            }
        }
        this.installedCount = count;
    }

    @Override
    protected void init() {
        // init() re-runs on window resize: keep the typed texts and the filter.
        String savedSearch = this.searchBox != null ? this.searchBox.getValue() : "";
        String savedRequest = this.requestBox != null ? this.requestBox.getValue() : "";
        if (this.modList != null) {
            this.pendingScrollRestore = this.modList.scrollAmountValue();
        }
        this.clearWidgets();

        this.columnWidth = Math.min(COLUMN_MAX_WIDTH, Math.max(40, this.width - 40));
        this.columnX = (this.width - this.columnWidth) / 2;
        int x = this.columnX;
        int w = this.columnWidth;

        // Search field with its clear button pinned to a fixed slot on the
        // right, so the field does not jump when the text appears/disappears.
        int clearW = 20;
        this.searchBox = new EditBox(this.font, x, SEARCH_Y, w - clearW - 4, FIELD_HEIGHT,
                Component.literal(""));
        this.searchBox.setHint(Component.literal("Mod suchen …"));
        this.searchBox.setValue(savedSearch);
        this.searchBox.setResponder(value -> {
            this.updateClearSearchButton();
            this.refreshList();
        });
        this.addRenderableWidget(this.searchBox);

        this.clearSearchButton = Button.builder(Component.literal("×"), button -> {
                    this.searchBox.setValue("");
                    this.refreshList();
                    this.setFocused(this.searchBox);
                })
                .bounds(x + w - clearW, SEARCH_Y, clearW, FIELD_HEIGHT)
                .build();
        this.clearSearchButton.setTooltip(Tooltip.create(Component.literal("Suche löschen")));
        this.addRenderableWidget(this.clearSearchButton);

        // Status filter row: Alle / Installiert / Nicht installiert.
        int[] fit = UiFit.fit(new int[]{104, 116, 136}, 4, w, 44, 2);
        int gap = Math.max(0, fit[fit.length - 1]);
        int filterX = x;
        for (StatusFilter filter : StatusFilter.values()) {
            int index = filter.ordinal();
            Button button = Button.builder(Component.literal(this.filterLabel(filter, fit[index])),
                            press -> {
                                this.statusFilter = filter;
                                this.refreshFilterButtons();
                                this.refreshList();
                            })
                    .bounds(filterX, FILTER_Y, fit[index], 20)
                    .build();
            button.setTooltip(Tooltip.create(Component.literal(filterTooltip(filter))));
            this.filterButtons[index] = button;
            this.addRenderableWidget(button);
            filterX += fit[index] + gap;
        }
        this.refreshFilterButtons();

        this.headerLabel = new StringWidget(x, COUNT_Y, w, 10,
                Component.literal(""), this.font);
        this.addRenderableWidget(this.headerLabel);

        int listBottom = this.height - 74;
        int listH = Math.max(10, listBottom - LIST_TOP);
        // Never overlap the request block at the bottom on short screens.
        int listBottomLimit = this.height - 62;
        if (listBottomLimit > LIST_TOP) {
            listH = Math.min(listH, Math.max(10, listBottomLimit - LIST_TOP - 4));
        }
        this.modList = new ModList(this.minecraft, this.width, listH, LIST_TOP, w);
        this.addRenderableWidget(this.modList);

        // Shown only when the filters leave no rows; see refreshList().
        int[] resetFit = UiFit.fit(new int[]{150}, 8, Math.max(40, w), 60, 4);
        this.resetFilterButton = Button.builder(Component.literal("Filter zurücksetzen"),
                        button -> this.resetFilters())
                .bounds((this.width - resetFit[0]) / 2, LIST_TOP + 22, resetFit[0], 20)
                .build();
        this.resetFilterButton.setTooltip(Tooltip.create(
                Component.literal("Suche und Status-Filter löschen")));
        this.addRenderableWidget(this.resetFilterButton);

        // Request block at the bottom: aqua header, field + send button on one row.
        int requestHeaderY = this.height - 62;
        int requestY = this.height - 46;
        this.addRenderableWidget(new StringWidget(x, requestHeaderY, w, 10,
                Component.literal("Neue Mod anfragen").withStyle(ChatFormatting.AQUA), this.font));

        int[] sendFit = UiFit.fit(new int[]{110}, 8, Math.max(60, w / 3), 60, 4);
        int sendW = sendFit[0];
        this.requestBox = new EditBox(this.font, x, requestY, Math.max(40, w - sendW - 4), FIELD_HEIGHT,
                Component.literal(""));
        this.requestBox.setMaxLength(this.requestMax);
        this.requestBox.setHint(Component.literal("Name der Mod"));
        this.requestBox.setValue(savedRequest);
        this.requestBox.setResponder(value -> this.updateRequestButton());
        this.addRenderableWidget(this.requestBox);

        this.requestButton = Button.builder(Component.literal("Anfrage senden"),
                        button -> this.onSubmit())
                .bounds(x + w - sendW, requestY, sendW, FIELD_HEIGHT)
                .build();
        this.addRenderableWidget(this.requestButton);

        // Back lives in the upper-left corner as an icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createBack(
                button -> MenuScreens.openClientMenu(this.minecraft, this.parent)));
        // Close lives in the upper-right corner as a close icon; see CloseButton.
        this.addRenderableWidget(CloseButton.createClose());

        this.updateClearSearchButton();
        this.refreshList();
        this.updateRequestButton();
        if (!this.initialFocusDone) {
            this.initialFocusDone = true;
            this.setInitialFocus(this.searchBox);
        }
    }

    /** Applies search text + status filter to the list and refreshes the count line. */
    private void refreshList() {
        if (this.modList == null) {
            return;
        }
        String query = this.searchQuery();
        List<ModList.Entry> entries = new ArrayList<>();
        for (String mod : this.mods) {
            boolean installed = this.installed.contains(mod.toLowerCase(Locale.ROOT));
            if (this.statusFilter == StatusFilter.INSTALLED && !installed) {
                continue;
            }
            if (this.statusFilter == StatusFilter.MISSING && installed) {
                continue;
            }
            if (!query.isEmpty() && !mod.toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            entries.add(new ModList.Entry(this.font, mod, installed));
        }
        double savedScroll = this.pendingScrollRestore;
        this.modList.replaceEntries(entries);
        this.shownCount = entries.size();
        if (savedScroll >= 0) {
            // Resize re-init: restore the scroll position the old list had.
            this.pendingScrollRestore = -1;
            this.modList.setScrollAmount(savedScroll);
        } else {
            // Filtering changes the row count: jump back to the top so the old
            // scroll offset cannot leave the shorter list looking empty.
            this.modList.setScrollAmount(0.0);
        }
        if (this.headerLabel != null) {
            this.headerLabel.setMessage(Component.literal(cut(this.countText(query), this.columnWidth)));
        }
        boolean filterActive = this.statusFilter != StatusFilter.ALL || !query.isEmpty();
        if (this.resetFilterButton != null) {
            this.resetFilterButton.visible = filterActive && this.shownCount == 0;
            this.resetFilterButton.active = this.resetFilterButton.visible;
        }
    }

    private String countText(String query) {
        if (this.mods.isEmpty()) {
            return "Keine Mods verfügbar";
        }
        if (this.statusFilter == StatusFilter.ALL && query.isEmpty()) {
            return this.mods.size() + " Mods" + (this.installedCount > 0
                    ? " · " + this.installedCount + " installiert" : "");
        }
        return this.shownCount + " von " + this.mods.size() + " Mods";
    }

    private String searchQuery() {
        return this.searchBox == null ? ""
                : this.searchBox.getValue().trim().toLowerCase(Locale.ROOT);
    }

    private void resetFilters() {
        this.statusFilter = StatusFilter.ALL;
        this.refreshFilterButtons();
        if (this.searchBox != null) {
            this.searchBox.setValue("");
        }
        this.refreshList();
        if (this.searchBox != null) {
            this.setFocused(this.searchBox);
        }
    }

    private void refreshFilterButtons() {
        for (StatusFilter filter : StatusFilter.values()) {
            Button button = this.filterButtons[filter.ordinal()];
            if (button != null) {
                button.setMessage(Component.literal(
                        this.filterLabel(filter, Math.max(10, button.getWidth()))));
                button.active = filter != this.statusFilter;
            }
        }
    }

    private String filterLabel(StatusFilter filter, int width) {
        String count = switch (filter) {
            case ALL -> String.valueOf(this.mods.size());
            case INSTALLED -> String.valueOf(this.installedCount);
            case MISSING -> String.valueOf(this.mods.size() - this.installedCount);
        };
        String label = (filter == this.statusFilter ? "• " : "") + filterName(filter) + " (" + count + ")";
        return cut(label, Math.max(0, width - 10));
    }

    private static String filterName(StatusFilter filter) {
        return switch (filter) {
            case ALL -> "Alle";
            case INSTALLED -> "Installiert";
            case MISSING -> "Nicht installiert";
        };
    }

    private static String filterTooltip(StatusFilter filter) {
        return switch (filter) {
            case ALL -> "Alle erlaubten Mods anzeigen";
            case INSTALLED -> "Nur Mods anzeigen, die du bereits installiert hast";
            case MISSING -> "Nur Mods anzeigen, die du noch nicht installiert hast";
        };
    }

    private void updateClearSearchButton() {
        if (this.clearSearchButton != null && this.searchBox != null) {
            this.clearSearchButton.active = !this.searchBox.getValue().isEmpty();
        }
    }

    private void updateRequestButton() {
        if (this.requestButton != null && this.requestBox != null) {
            this.requestButton.active = !this.requestBox.getValue().isBlank();
        }
    }

    @Override
    public void tick() {
        this.updateRequestButton();
    }

    private void onSubmit() {
        String name = this.requestBox.getValue().trim();
        if (name.isEmpty()) {
            return;
        }
        JsonObject doc = new JsonObject();
        doc.addProperty("name", name);
        try {
            if (this.requestSender != null) {
                this.requestSender.send(doc.toString());
            }
        } catch (Exception e) {
            LogUtils.getLogger().warn("Failed to send whitelist request.", e);
        }
        this.onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        // Enter submits the request — but only from the request field; in the
        // search field it must not send an (empty or half-typed) request.
        if ((event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
                && this.getFocused() == this.requestBox) {
            this.onSubmit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        if (this.parent != null && this.minecraft != null) {
            this.minecraft.gui.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        // NOTE: do NOT call extractBackground here, see ImageUploadScreen.
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
        if (this.shownCount == 0 && this.modList != null) {
            String empty = this.mods.isEmpty() ? "Keine Mods verfügbar." : "Keine Mods gefunden.";
            extractor.centeredText(this.font, Component.literal(cut(empty, this.columnWidth)),
                    this.width / 2, LIST_TOP + 8, GRAY_COLOR);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private String cut(String s, int maxWidth) {
        if (s == null) {
            return "";
        }
        if (maxWidth <= 0) {
            return "";
        }
        if (this.font.width(s) <= maxWidth) {
            return s;
        }
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }

    private static final class ModList extends ObjectSelectionList<ModList.Entry> {
        private final int rowWidth;

        ModList(Minecraft minecraft, int width, int height, int y, int rowWidth) {
            super(minecraft, width, height, y, LIST_ITEM_HEIGHT);
            this.rowWidth = rowWidth;
        }

        double scrollAmountValue() {
            return this.scrollAmount();
        }

        /** The list widget spans the screen; the rows use the centred column. */
        @Override
        public int getRowWidth() {
            return this.rowWidth;
        }

        static final class Entry extends ObjectSelectionList.Entry<ModList.Entry> {
            private final Font font;
            private final String modName;
            private final boolean installed;

            Entry(Font font, String modName, boolean installed) {
                this.font = font;
                this.modName = modName;
                this.installed = installed;
            }

            @Override
            public Component getNarration() {
                return Component.literal(this.modName);
            }

            @Override
            public void extractContent(GuiGraphicsExtractor extractor, int x, int y, boolean hovered, float partialTick) {
                // NOTE: use the entry's own content coords like vanilla does;
                // the x/y parameters are not the row position.
                String status = this.installed ? "installiert" : "";
                int statusW = this.installed ? this.font.width(status) : 0;
                int nameMax = this.getContentWidth() - 4 - (this.installed ? statusW + 8 : 0);
                int contentY = this.getContentY() + 6;
                extractor.text(this.font, Component.literal(cut(this.modName, Math.max(0, nameMax))),
                        this.getContentX() + 2, contentY,
                        this.installed ? INSTALLED_COLOR : 0xFFFFFFFF);
                if (this.installed) {
                    extractor.text(this.font, Component.literal(status),
                            this.getContentRight() - 2 - statusW, contentY, GRAY_COLOR);
                }
            }

            /** Cuts the mod name with "…" so it stays inside the list. */
            private String cut(String name, int maxWidth) {
                if (maxWidth <= 0) {
                    return "";
                }
                if (this.font.width(name) <= maxWidth) {
                    return name;
                }
                return this.font.plainSubstrByWidth(name, Math.max(0, maxWidth - this.font.width("…"))) + "…";
            }
        }
    }
}

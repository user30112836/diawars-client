package de.davidsw.diawarsclient;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.List;

/**
 * Player event screen: fixed action header (create/resume/submit/cancel/
 * leave/configure, each with an icon and an explanatory tooltip), then tabs
 * "Aktiv | Meine | Bevorstehend" with counts. Only the list below the header
 * scrolls. Clicking a row selects it and shows a detail block (creator,
 * timeframe, status) with the matching action button (Beitreten /
 * Weiterbauen) instead of only posting to chat.
 */
public class MenuEventsScreen extends MenuBaseScreen {
    private static final int TAB_ACTIVE = 0;
    private static final int TAB_MINE = 1;
    private static final int TAB_UPCOMING = 2;

    private record DetailLine(String text, int y, int color) {}

    private JsonObject lastData;
    private int refetchIn = 40;
    private int tab = TAB_ACTIVE;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private String selectedId = "";
    private String selectedKind = "";
    private final List<DetailLine> detailLines = new ArrayList<>();
    private int listTop = 138;
    private int listBottom = 0;

    public MenuEventsScreen(Screen parent) { super("Events", parent); }

    @Override protected void init() {
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        MenuCache.fetch("events", "");
        JsonObject d = MenuCache.get("events", "");
        lastData = d;
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    @Override public void tick() {
        if (--refetchIn <= 0) { refetchIn = 40; MenuCache.fetch("events", ""); }
        JsonObject d = MenuCache.get("events", "");
        if (d == null || (lastData != null && d.toString().equals(lastData.toString()))) return;
        lastData = d;
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        render(d);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int)(scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                JsonObject d = MenuCache.get("events", "");
                if (d != null) { this.clearWidgets(); this.clearIcons(); this.detailLines.clear(); render(d); }
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render(JsonObject d) {
        if (d == null) { addBackButton(this.height - 34); return; }
        int w = Math.min(360, this.width - margin * 2);
        int x = (this.width - w) / 2;

        String sessionMode = getStr(d, "sessionMode", "");
        boolean inBuild = "BUILD".equals(sessionMode);
        boolean inSession = !sessionMode.isEmpty();
        boolean cancelArmed = getBool(d, "cancelArmed", false);
        String sessionEventName = getStr(d, "sessionEventName", "");
        JsonArray building = arr(d, "building");
        JsonArray submitted = arr(d, "submitted");
        JsonArray active = arr(d, "active");
        JsonArray upcoming = arr(d, "upcoming");

        resolveSelection(d);

        // ---- Fixed action header (never scrolls away) ----
        int y = 36;
        String resumeTip;
        Runnable resumePress;
        if (inSession) {
            resumeTip = "Du bist bereits in einem Event";
            resumePress = () -> {};
        } else if (building.size() == 1) {
            JsonObject only = building.get(0).getAsJsonObject();
            resumeTip = "Baut an \u201e" + getStr(only, "name", "?") + "\u201c weiter";
            String onlyId = getStr(only, "id", "");
            resumePress = () -> sendAction("resume", onlyId);
        } else if (building.size() > 1) {
            resumeTip = "Du hast " + building.size() + " Events in Bearbeitung \u2013 w\u00e4hle unten eines aus";
            resumePress = () -> selectTab(TAB_MINE);
        } else {
            resumeTip = "Du hast kein Event in Bearbeitung";
            resumePress = () -> {};
        }
        boolean resumeEnabled = !inSession && building.size() > 0;

        addActionPair(x, y, w,
                new ActionSpec("Erstellen", "writable_book", !inSession,
                        inSession ? "Du bist bereits in einem Event" : "Erstellt ein neues Event (der Name wird abgefragt)",
                        () -> sendAction("create", null), false),
                new ActionSpec("Weiterbauen", "book", resumeEnabled, resumeTip, resumePress, false));
        y += 24;
        // Row 2: Einreichen | Abbrechen
        addActionPair(x, y, w,
                new ActionSpec("Einreichen", "paper", inBuild,
                        inBuild ? "Reicht dein aktuelles Event zur Pr\u00fcfung ein" : "Nur m\u00f6glich, w\u00e4hrend du an einem Event baust",
                        () -> sendAction("submit", null), false),
                new ActionSpec(cancelArmed ? "Wirklich abbrechen?" : "Abbrechen", "barrier", inBuild,
                        cancelArmed
                                ? "L\u00f6scht \u201e" + (sessionEventName.isEmpty() ? "dein Event" : sessionEventName)
                                  + "\u201c endg\u00fcltig! Erneut klicken zum Best\u00e4tigen (15 s)"
                                : "Bricht dein aktuelles Event ab und l\u00f6scht es endg\u00fcltig",
                        () -> sendAction("cancel", null), cancelArmed));
        y += 24;
        // Row 3: Verlassen | Konfigurieren
        addActionPair(x, y, w,
                new ActionSpec("Verlassen", "oak_door", inSession,
                        inSession ? "Verl\u00e4sst die aktuelle Event-Welt" : "Du befindest dich in keinem Event",
                        () -> sendAction("leave", null), false),
                new ActionSpec("Konfigurieren", "comparator", inBuild,
                        inBuild ? "Spielmodus, Tageszeit, Spielregeln, Effekte und Start-Inventar"
                                : "Nur w\u00e4hrend des Bauens verf\u00fcgbar",
                        () -> sendAction("config", null), false));
        y += 28;

        // ---- Tabs with counts ----
        JsonObject counts = d.has("counts") && d.get("counts").isJsonObject() ? d.getAsJsonObject("counts") : null;
        int mineCount = building.size() + submitted.size();
        String[] tabLabels = {
                "Aktiv (" + countOf(counts, "active", active.size()) + ")",
                "Meine (" + mineCount + ")",
                "Bevorstehend (" + countOf(counts, "upcoming", upcoming.size()) + ")",
        };
        int[] fit = UiFit.fit(new int[]{110, 110, 130}, 8, w, 60, 4);
        int gap = fit[fit.length - 1];
        int totalW = fit[0] + fit[1] + fit[2] + gap * 2;
        int tx = x + (w - totalW) / 2;
        for (int i = 0; i < tabLabels.length; i++) {
            final int target = i;
            Button tabButton = Button.builder(Component.literal(cut(tabLabels[i], fit[i] - 8)),
                    b -> selectTab(target)).bounds(tx, y, fit[i], 20).build();
            tabButton.active = tab != i;
            tabButton.setTooltip(Tooltip.create(Component.literal(switch (i) {
                case TAB_MINE -> "Deine Events in Bearbeitung und zur Pr\u00fcfung eingereicht";
                case TAB_UPCOMING -> "Angenommene Events, die noch starten";
                default -> "Gerade laufende Events \u2013 anklicken zum Beitreten";
            })));
            this.addRenderableWidget(tabButton);
            tx += fit[i] + gap;
        }
        y += 26;

        // ---- Scrollable list (only this area scrolls) ----
        this.listTop = y;
        int bottomLimit = this.height - 38;
        boolean hasSelection = findSelected(d) != null;
        int detailReserve = hasSelection ? 68 : 0;
        this.listBottom = bottomLimit - detailReserve;
        int viewportH = Math.max(20, this.listBottom - this.listTop);

        int cy = 0;
        if (tab == TAB_ACTIVE) {
            cy = addHeader(x, cy, w, "Aktive Events");
            if (active.isEmpty()) {
                cy = addEmptyText(x, cy, w, "Keine aktiven Events.");
            } else {
                for (JsonElement el : active) {
                    if (!el.isJsonObject()) continue;
                    JsonObject ev = el.getAsJsonObject();
                    cy = addEventRow(x, cy, w, ev, "active", "Aktiv \u00b7 von " + getStr(ev, "creator", "?"));
                }
            }
        } else if (tab == TAB_UPCOMING) {
            cy = addHeader(x, cy, w, "Bevorstehend");
            if (upcoming.isEmpty()) {
                cy = addEmptyText(x, cy, w, "Keine bevorstehenden Events.");
            } else {
                for (JsonElement el : upcoming) {
                    if (!el.isJsonObject()) continue;
                    JsonObject ev = el.getAsJsonObject();
                    String tip = "Start: " + getStr(ev, "start", "?") + "\nEnde: " + getStr(ev, "end", "?")
                            + "\nErsteller: " + getStr(ev, "creator", "?") + "\nNoch nicht beitretbar";
                    cy = addEventRow(x, cy, w, ev, "upcoming", tip);
                }
            }
        } else {
            cy = addHeader(x, cy, w, "In Bearbeitung");
            if (building.isEmpty()) {
                cy = addEmptyText(x, cy, w, "Keine Events in Bearbeitung.");
            } else {
                for (JsonElement el : building) {
                    if (!el.isJsonObject()) continue;
                    JsonObject ev = el.getAsJsonObject();
                    cy = addEventRow(x, cy, w, ev, "building", "In Bearbeitung \u2013 anklicken f\u00fcr Details");
                }
            }
            cy += 6;
            cy = addHeader(x, cy, w, "Zur Pr\u00fcfung eingereicht");
            if (submitted.isEmpty()) {
                cy = addEmptyText(x, cy, w, "Keine eingereichten Events.");
            } else {
                for (JsonElement el : submitted) {
                    if (!el.isJsonObject()) continue;
                    JsonObject ev = el.getAsJsonObject();
                    cy = addEventRow(x, cy, w, ev, "submitted", "Wird von einem Admin gepr\u00fcft");
                }
            }
        }

        maxScroll = Math.max(0, cy - viewportH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        if (hasSelection) renderDetail(x, w, bottomLimit, d);
        addBackButton(this.height - 34);
    }

    private record ActionSpec(String label, String icon, boolean enabled, String tooltip, Runnable press, boolean danger) {}

    private void addActionPair(int x, int y, int w, ActionSpec left, ActionSpec right) {
        int[] fit = UiFit.fit(new int[]{w / 2, w / 2}, 4, w, 60, 4);
        int gap = fit[fit.length - 1];
        addActionButton(x, y, fit[0], left);
        addActionButton(x + fit[0] + gap, y, fit[1], right);
    }

    private void addActionButton(int x, int y, int w, ActionSpec spec) {
        MutableComponent label = Component.literal(cut(spec.label(), Math.max(0, w - 26)));
        if (spec.danger()) label.withStyle(ChatFormatting.RED);
        Button b = Button.builder(label, p -> spec.press().run()).bounds(x, y, w, 20).build();
        b.active = spec.enabled();
        if (spec.tooltip() != null && !spec.tooltip().isBlank()) {
            b.setTooltip(Tooltip.create(Component.literal(spec.tooltip())));
        }
        if (spec.icon() != null && !spec.icon().isEmpty()) {
            this.addIconButton(b, spec.icon());
        } else {
            this.addRenderableWidget(b);
        }
    }

    private int addHeader(int x, int cy, int w, String text) {
        int drawY = this.listTop + cy - scrollOffset;
        if (drawY >= this.listTop && drawY + 12 <= this.listBottom) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.AQUA), this.font));
        }
        return cy + 16;
    }

    private int addEmptyText(int x, int cy, int w, String text) {
        int drawY = this.listTop + cy - scrollOffset;
        if (drawY >= this.listTop && drawY + 12 <= this.listBottom) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.GRAY), this.font));
        }
        return cy + 16;
    }

    private int addEventRow(int x, int cy, int w, JsonObject ev, String kind, String tooltip) {
        int drawY = this.listTop + cy - scrollOffset;
        String name = getStr(ev, "name", "?");
        String id = getStr(ev, "id", "");
        boolean selected = id.equals(this.selectedId) && kind.equals(this.selectedKind);
        if (drawY >= this.listTop && drawY + 20 <= this.listBottom) {
            String label = (selected ? "\u25b8 " : "") + name;
            Button b = Button.builder(Component.literal(cut(label, w - 12)), p -> {
                this.selectedId = id;
                this.selectedKind = kind;
                JsonObject data = MenuCache.get("events", "");
                if (data != null) {
                    this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
                    render(data);
                }
            }).bounds(x, drawY, w, 20).build();
            if (tooltip != null && !tooltip.isBlank()) {
                b.setTooltip(Tooltip.create(Component.literal(tooltip)));
            }
            this.addRenderableWidget(b);
        }
        return cy + 24;
    }

    private void renderDetail(int x, int w, int bottomLimit, JsonObject d) {
        JsonObject ev = findSelected(d);
        if (ev == null) return;
        int detailTop = bottomLimit - 64;
        String name = getStr(ev, "name", "?");
        String creator = getStr(ev, "creator", "");
        List<String> lines = new ArrayList<>();
        lines.add(name);
        switch (this.selectedKind) {
            case "active" -> lines.add("Aktiv" + (creator.isEmpty() ? "" : " \u00b7 von " + creator));
            case "building" -> lines.add("In Bearbeitung");
            case "submitted" -> lines.add("Zur Pr\u00fcfung eingereicht");
            case "upcoming" -> {
                lines.add("Bevorstehend" + (creator.isEmpty() ? "" : " \u00b7 von " + creator));
                lines.add(getStr(ev, "start", "?") + " \u2013 " + getStr(ev, "end", "?"));
            }
            default -> {}
        }
        int ly = detailTop;
        for (String line : lines) {
            this.detailLines.add(new DetailLine(cut(line, w), ly, 0xFFFFFFFF));
            ly += 12;
        }
        String id = getStr(ev, "id", "");
        String sessionMode = getStr(d, "sessionMode", "");
        boolean inSession = !sessionMode.isEmpty();
        if ("active".equals(this.selectedKind)) {
            Button join = Button.builder(Component.literal(cut("Beitreten: " + name, w - 12)),
                    p -> sendAction("join", id)).bounds(x, detailTop + 38, w, 20).build();
            join.active = !inSession;
            join.setTooltip(Tooltip.create(Component.literal(
                    inSession ? "Du bist bereits in einem Event" : "Tritt dem Event bei")));
            this.addRenderableWidget(join);
        } else if ("building".equals(this.selectedKind)) {
            Button resume = Button.builder(Component.literal(cut("Weiterbauen: " + name, w - 12)),
                    p -> sendAction("resume", id)).bounds(x, detailTop + 38, w, 20).build();
            resume.active = !inSession;
            resume.setTooltip(Tooltip.create(Component.literal(
                    inSession ? "Du bist bereits in einem Event" : "Baut an diesem Event weiter")));
            this.addRenderableWidget(resume);
        }
    }

    private JsonObject findSelected(JsonObject d) {
        JsonArray arr = switch (this.selectedKind) {
            case "building" -> arr(d, "building");
            case "submitted" -> arr(d, "submitted");
            case "upcoming" -> arr(d, "upcoming");
            case "active" -> arr(d, "active");
            default -> null;
        };
        if (arr == null) return null;
        for (JsonElement el : arr) {
            if (el.isJsonObject() && getStr(el.getAsJsonObject(), "id", "").equals(this.selectedId)) {
                return el.getAsJsonObject();
            }
        }
        return null;
    }

    private void resolveSelection(JsonObject d) {
        if (this.selectedId.isEmpty() || findSelected(d) == null) {
            this.selectedId = "";
            this.selectedKind = "";
        }
    }

    private void selectTab(int target) {
        if (tab == target) return;
        tab = target;
        scrollOffset = 0;
        maxScroll = 0;
        this.selectedId = "";
        this.selectedKind = "";
        JsonObject d = MenuCache.get("events", "");
        this.clearWidgets(); this.clearIcons(); this.detailLines.clear();
        if (d != null) render(d);
        else addBackButton(this.height - 34);
    }

    private void sendAction(String action, String id) {
        JsonObject o = new JsonObject();
        o.addProperty("menu", "events");
        o.addProperty("action", action);
        if (id != null) o.addProperty("id", id);
        MenuCache.action(o);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor e, int mx, int my, float pt) {
        super.extractRenderState(e, mx, my, pt);
        JsonObject d = MenuCache.get("events", "");
        if (d == null) { e.centeredText(this.font, Component.literal("Lade..."), this.width / 2, this.height / 2, 0xFFAAAAAA); return; }
        String label = getStr(d, "sessionLabel", "");
        String name = getStr(d, "sessionEventName", "");
        String mode = getStr(d, "sessionMode", "");
        String text = (!mode.isEmpty() && !name.isEmpty()) ? label + ": " + name : label;
        int color = switch (mode) {
            case "BUILD" -> 0xFFFFAA55;
            case "PLAY" -> 0xFF55FF55;
            case "REVIEW" -> 0xFFAAAAAA;
            default -> 0xFFAAAAAA;
        };
        e.centeredText(this.font, Component.literal(cut(text, this.width - 40)), this.width / 2, 26, color);
        for (DetailLine line : this.detailLines) {
            e.text(this.font, Component.literal(line.text()), (this.width - Math.min(360, this.width - margin * 2)) / 2, line.y(), line.color());
        }
        // Scrollbar for the list area.
        if (maxScroll > 0) {
            int viewportH = Math.max(20, this.listBottom - this.listTop);
            int trackX = (this.width - Math.min(360, this.width - margin * 2)) / 2 + Math.min(360, this.width - margin * 2) + 3;
            int thumbH = Math.max(12, viewportH * viewportH / Math.max(1, viewportH + maxScroll));
            int thumbY = this.listTop + (maxScroll == 0 ? 0 : scrollOffset * (viewportH - thumbH) / maxScroll);
            e.fill(trackX, this.listTop, trackX + 3, this.listBottom, 0x66000000);
            e.fill(trackX, thumbY, trackX + 3, Math.min(this.listBottom, thumbY + thumbH), 0xFFAAAAAA);
        }
    }

    private static JsonArray arr(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); }
    private static String getStr(JsonObject o, String k, String dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : dflt; }
    private static boolean getBool(JsonObject o, String k, boolean dflt) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsBoolean() : dflt; }
    private static int countOf(JsonObject counts, String k, int fallback) {
        return counts != null && counts.has(k) && counts.get(k).isJsonPrimitive() ? counts.get(k).getAsInt() : fallback;
    }
    private String cut(String s, int mw) { if (s == null) return ""; if (this.font.width(s) <= mw) return s; return this.font.plainSubstrByWidth(s, Math.max(0, mw - this.font.width("\u2026"))) + "\u2026"; }
}

package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;

/**
 * Client-side submenu for configuring the menu itself, in three groups:
 * "Beim Öffnen" (what a fresh menu open shows — all start modes visible
 * as a compact grid, the selected one disabled and described underneath;
 * {@link MenuPreferences}), "Menü-Taste" (the key that opens the
 * menu, {@link MenuKeyBinding} — the same binding as in the vanilla
 * control settings), and "Tasten für Trigger/Toggles" (optional,
 * unbound-by-default shortcuts for the main menu's Trigger/Toggles
 * options, {@link ToggleKeyBindings} — likewise the same bindings as in
 * the vanilla control settings). A guarded reset at the bottom restores
 * all of these to their defaults. Persisted via {@link MenuPreferences} /
 * vanilla {@code options.txt} respectively.
 *
 * <p>Layout like {@link MenuEventConfigScreen}/{@link MenuScoreboardScreen}:
 * aqua group headers, grey notes, tooltips, a content column derived
 * from {@code this.width}, rows clipped to the visible area and the
 * content scrolling when a short GUI cannot fit it all. Widgets are
 * rebuilt on init()/render(), labels clipped with plainSubstrByWidth.</p>
 */
public class MenuClientSettingsScreen extends MenuBaseScreen {
    private static final int ROW_HEIGHT = 20;
    private static final int ROW_STRIDE = 22;
    private static final int HEADER_STRIDE = 13;
    private static final int NOTE_STRIDE = 12;
    private static final int SECTION_GAP = 4;
    private static final int RESET_ARM_TICKS = 100;
    /** Ignore capture events right after arming (the arming click/release). */
    private static final long CAPTURE_GUARD_MILLIS = 250;
    /** Content height of the previous render; clamped against before layout. */
    private static final int INITIAL_CONTENT_HEIGHT = 180;

    private boolean listening;
    /** Toggle option id whose key is being captured, or null. */
    private String listeningToggleId;
    private long listeningSince;
    private boolean resetArmed;
    private int resetArmTicks;
    private int scrollOffset = 0;
    private int maxScroll = 0;
    private int contentHeight = INITIAL_CONTENT_HEIGHT;

    public MenuClientSettingsScreen(Screen parent) {
        super("Menü-Einstellungen", parent);
    }

    @Override
    protected void init() {
        render();
    }

    @Override
    public void tick() {
        if (resetArmed && --resetArmTicks <= 0) {
            resetArmed = false;
            render();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            int next = Math.max(0, Math.min(maxScroll, scrollOffset - (int) (scrollY * 12)));
            if (next != scrollOffset) {
                scrollOffset = next;
                render();
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void render() {
        this.clearWidgets();
        this.clearIcons();

        int availW = Math.max(1, this.width - margin * 2);
        int w = Math.min(340, availW);
        int x = (this.width - w) / 2;
        int top = 26;
        int bottom = Math.max(top + 20, this.height - 12);
        int viewH = Math.max(20, bottom - top);

        // Clamp against the previous render's height first, so a resize
        // to a taller GUI does not leave a stale scroll offset behind.
        maxScroll = Math.max(0, contentHeight - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        int cy = 0;

        // --- Beim Öffnen: every start mode visible in a compact grid ---
        cy = addHeader(x, cy, w, top, bottom, "Beim Öffnen");
        cy = addStartModeGrid(x, cy, w, top, bottom);
        cy = addNote(x, cy, w, top, bottom, MenuPreferences.startMode().description);

        // --- Menü-Taste: capture row + unbind / reset-to-default ---
        cy += SECTION_GAP;
        cy = addHeader(x, cy, w, top, bottom, "Menü-Taste");
        cy = addKeyButton(x, cy, w, top, bottom);
        cy = addKeyActionRow(x, cy, w, top, bottom);

        // --- Tasten für Trigger/Toggles: one capture row per option ---
        cy += SECTION_GAP;
        cy = addHeader(x, cy, w, top, bottom, "Tasten für Trigger/Toggles");
        cy = addToggleKeyRows(x, cy, w, top, bottom);
        cy = addNote(x, cy, w, top, bottom, "Alle optional – ohne Belegung lösen sie nichts aus.");

        // --- Reset all of the above (guarded two-click, like the
        //     Sidebar/Border resets; no header, those have none either) ---
        cy += 6;
        cy = addResetAllButton(x, cy, w, top, bottom);

        contentHeight = cy;
        maxScroll = Math.max(0, contentHeight - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        addBackButton(this.height - 34);
    }

    /** All start modes at once: two per row, the fifth spanning the full width. */
    private int addStartModeGrid(int x, int cy, int w, int top, int bottom) {
        int[] fit = UiFit.fit(new int[]{160, 160}, 4, w, 64, 2);
        int colW0 = fit[0];
        int colW1 = fit[1];
        int gap = Math.max(0, fit[fit.length - 1]);
        MenuPreferences.StartMode[] modes = MenuPreferences.StartMode.values();

        for (int row = 0; row < 2; row++) {
            int drawY = top + cy - scrollOffset;
            if (visible(drawY, ROW_HEIGHT, top, bottom)) {
                addStartModeButton(modes[row * 2], x, colW0, drawY);
                addStartModeButton(modes[row * 2 + 1], x + colW0 + gap, colW1, drawY);
            }
            cy += ROW_STRIDE;
        }
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, ROW_HEIGHT, top, bottom)) {
            addStartModeButton(modes[modes.length - 1], x, colW0 + gap + colW1, drawY);
        }
        return cy + ROW_STRIDE;
    }

    private void addStartModeButton(MenuPreferences.StartMode mode, int bx, int bw, int drawY) {
        boolean selected = mode == MenuPreferences.startMode();
        Button btn = Button.builder(
                        Component.literal(cut(mode.label, Math.max(0, bw - 10))),
                        press -> {
                            MenuPreferences.setStartMode(mode);
                            render();
                        })
                .bounds(bx, drawY, bw, ROW_HEIGHT)
                .build();
        btn.active = !selected;
        btn.setTooltip(Tooltip.create(Component.literal(
                mode.description + (selected ? " (aktuell)" : ""))));
        this.addRenderableWidget(btn);
    }

    private int addKeyButton(int x, int cy, int w, int top, int bottom) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, ROW_HEIGHT, top, bottom)) {
            MutableComponent label;
            String tooltip;
            if (listening) {
                label = Component.literal(cut("Bitte Taste drücken …", Math.max(0, w - 10)))
                        .withStyle(ChatFormatting.YELLOW);
                tooltip = "ESC = Abbrechen (die aktuelle Belegung bleibt)";
            } else if (MenuKeyBinding.isUnbound()) {
                label = Component.literal(cut("Nicht gebunden", Math.max(0, w - 10)))
                        .withStyle(ChatFormatting.RED);
                tooltip = keyCaptureTooltip();
            } else {
                label = Component.literal(cut(MenuKeyBinding.displayName(), Math.max(0, w - 10)));
                tooltip = keyCaptureTooltip();
            }
            Button btn = Button.builder(label, press -> {
                            if (!isListening()) {
                                listening = true;
                                listeningSince = System.currentTimeMillis();
                                resetArmed = false;
                                render();
                            }
                        })
                    .bounds(x, drawY, w, ROW_HEIGHT)
                    .build();
            btn.setTooltip(Tooltip.create(Component.literal(tooltip)));
            this.addRenderableWidget(btn);
        }
        return cy + ROW_STRIDE;
    }

    private static String keyCaptureTooltip() {
        return "Klicken, dann eine Taste oder Maustaste drücken.\n"
                + "Auch in den Minecraft-Steuerungseinstellungen änderbar.";
    }

    private int addKeyActionRow(int x, int cy, int w, int top, int bottom) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, ROW_HEIGHT, top, bottom)) {
            int gap = 4;
            int btnW = Math.max(20, (w - gap) / 2);

            Button unbind = Button.builder(
                            Component.literal(cut("Entbinden", Math.max(0, btnW - 10))),
                            press -> {
                                MenuKeyBinding.setKey(InputConstants.UNKNOWN);
                                render();
                            })
                    .bounds(x, drawY, btnW, ROW_HEIGHT)
                    .build();
            unbind.active = !isListening() && !MenuKeyBinding.isUnbound();
            unbind.setTooltip(Tooltip.create(Component.literal(
                    "Entfernt die Belegung (die Menü-Taste öffnet dann nichts mehr).\n"
                            + "Mit Standard jederzeit wiederherstellbar.")));
            this.addRenderableWidget(unbind);

            Button standard = Button.builder(
                            Component.literal(cut("Standard", Math.max(0, btnW - 10))),
                            press -> {
                                MenuKeyBinding.resetToDefault();
                                render();
                            })
                    .bounds(x + btnW + gap, drawY, btnW, ROW_HEIGHT)
                    .build();
            // Enabled whenever the binding is not already the default —
            // including when unbound, so it can be restored in one click.
            standard.active = !isListening() && !MenuKeyBinding.isDefault();
            standard.setTooltip(Tooltip.create(Component.literal(
                    "Stellt die Standardtaste wieder her (" + MenuKeyBinding.defaultDisplayName() + ")")));
            this.addRenderableWidget(standard);
        }
        return cy + ROW_STRIDE;
    }

    /** Whether any key capture (menu key or a toggle shortcut) is armed. */
    private boolean isListening() {
        return listening || listeningToggleId != null;
    }

    /**
     * One row per Trigger/Toggles option: label, key capture button and an
     * Entbinden button. The default is unbound, so there is no "Standard"
     * button here — Entbinden restores the default.
     */
    private int addToggleKeyRows(int x, int cy, int w, int top, int bottom) {
        int gap = 4;
        int unbindW = Math.min(64, Math.max(40, w / 5));
        int labelW = Math.min(96, Math.max(48, w / 3));
        int keyW = Math.max(40, w - labelW - unbindW - gap * 2);
        for (ToggleKeyBindings.Def def : ToggleKeyBindings.DEFS) {
            int drawY = top + cy - scrollOffset;
            if (visible(drawY, ROW_HEIGHT, top, bottom)) {
                this.addRenderableWidget(new StringWidget(x, drawY + 6, labelW, 10,
                        Component.literal(cut(def.label(), labelW)), this.font));

                boolean capturing = def.id().equals(listeningToggleId);
                MutableComponent keyLabel;
                String keyTooltip;
                if (capturing) {
                    keyLabel = Component.literal(cut("Bitte Taste drücken …", Math.max(0, keyW - 10)))
                            .withStyle(ChatFormatting.YELLOW);
                    keyTooltip = "ESC = Abbrechen (die aktuelle Belegung bleibt)";
                } else if (ToggleKeyBindings.isUnbound(def.id())) {
                    keyLabel = Component.literal(cut("Nicht gebunden", Math.max(0, keyW - 10)))
                            .withStyle(ChatFormatting.RED);
                    keyTooltip = toggleKeyTooltip();
                } else {
                    keyLabel = Component.literal(cut(ToggleKeyBindings.displayNameFor(def.id()), Math.max(0, keyW - 10)));
                    keyTooltip = toggleKeyTooltip();
                }
                Button keyButton = Button.builder(keyLabel, press -> {
                                if (!isListening()) {
                                    listeningToggleId = def.id();
                                    listeningSince = System.currentTimeMillis();
                                    resetArmed = false;
                                    render();
                                }
                            })
                        .bounds(x + labelW + gap, drawY, keyW, ROW_HEIGHT)
                        .build();
                keyButton.setTooltip(Tooltip.create(Component.literal(keyTooltip)));
                this.addRenderableWidget(keyButton);

                Button unbind = Button.builder(
                                Component.literal(cut("Entbinden", Math.max(0, unbindW - 10))),
                                press -> {
                                    ToggleKeyBindings.setKey(def.id(), InputConstants.UNKNOWN);
                                    render();
                                })
                        .bounds(x + labelW + gap + keyW + gap, drawY, unbindW, ROW_HEIGHT)
                        .build();
                unbind.active = !isListening() && !ToggleKeyBindings.isUnbound(def.id());
                unbind.setTooltip(Tooltip.create(Component.literal(
                        "Entfernt die Belegung (die Taste löst dann nichts mehr aus).")));
                this.addRenderableWidget(unbind);
            }
            cy += ROW_STRIDE;
        }
        return cy;
    }

    private static String toggleKeyTooltip() {
        return "Klicken, dann eine Taste oder Maustaste drücken.\n"
                + "Auch in den Minecraft-Steuerungseinstellungen änderbar.";
    }

    private int addResetAllButton(int x, int cy, int w, int top, int bottom) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, ROW_HEIGHT, top, bottom)) {
            String text = resetArmed ? "Wirklich zurücksetzen?" : "Alle Einstellungen auf Standard zurücksetzen";
            MutableComponent label = Component.literal(cut(text, Math.max(0, w - 10)));
            if (resetArmed) {
                label.withStyle(ChatFormatting.RED);
            }
            Button reset = Button.builder(label, press -> {
                            if (!resetArmed) {
                                resetArmed = true;
                                resetArmTicks = RESET_ARM_TICKS;
                                render();
                            } else {
                                resetArmed = false;
                                listening = false;
                                listeningToggleId = null;
                                MenuPreferences.setStartMode(MenuPreferences.StartMode.UEBERSICHT);
                                MenuKeyBinding.resetToDefault();
                                ToggleKeyBindings.unbindAll();
                                render();
                            }
                        })
                    .bounds(x, drawY, w, ROW_HEIGHT)
                    .build();
            reset.active = !isListening() && (resetArmed || !isAllDefault());
            reset.setTooltip(Tooltip.create(Component.literal(
                    "Beim Öffnen: Übersicht · Menü-Taste: Standard\n"
                            + "Trigger/Toggles-Tasten: keine Belegung\n"
                            + "Server-Einstellungen (Border, Sidebar, …) bleiben unberührt.")));
            this.addRenderableWidget(reset);
        }
        return cy + ROW_STRIDE;
    }

    /** Whether all settings are already at their defaults. */
    private boolean isAllDefault() {
        return MenuPreferences.startMode() == MenuPreferences.StartMode.UEBERSICHT
                && MenuKeyBinding.isDefault()
                && ToggleKeyBindings.allUnbound();
    }

    private int addHeader(int x, int cy, int w, int top, int bottom, String text) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, 10, top, bottom)) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.AQUA), this.font));
        }
        return cy + HEADER_STRIDE;
    }

    private int addNote(int x, int cy, int w, int top, int bottom, String text) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, 10, top, bottom)) {
            this.addRenderableWidget(new StringWidget(x, drawY, w, 10,
                    Component.literal(cut(text, w)).withStyle(ChatFormatting.GRAY), this.font));
        }
        return cy + NOTE_STRIDE;
    }

    /** Only fully-inside rows become widgets, so scrolled-out rows never peek out. */
    private static boolean visible(int y, int h, int top, int bottom) {
        return y >= top && y + h <= bottom;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (listeningToggleId != null) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            String id = listeningToggleId;
            listeningToggleId = null;
            // ESC cancels the capture and keeps the current binding.
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) {
                ToggleKeyBindings.setKey(id, InputConstants.getKey(event));
            }
            render();
            return true;
        }
        if (listening) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            listening = false;
            // ESC cancels the capture and keeps the current binding
            // (unbinding has its own explicit Entbinden button).
            if (event.key() != GLFW.GLFW_KEY_ESCAPE) {
                MenuKeyBinding.setKey(InputConstants.getKey(event));
            }
            render();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (listeningToggleId != null) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            String id = listeningToggleId;
            listeningToggleId = null;
            ToggleKeyBindings.setKey(id, InputConstants.Type.MOUSE.getOrCreate(event.button()));
            render();
            return true;
        }
        if (listening) {
            if (System.currentTimeMillis() - listeningSince < CAPTURE_GUARD_MILLIS) {
                return true;
            }
            listening = false;
            MenuKeyBinding.setKey(InputConstants.Type.MOUSE.getOrCreate(event.button()));
            render();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private String cut(String s, int maxWidth) {
        if (s == null) return "";
        if (maxWidth <= 0) return "";
        if (this.font.width(s) <= maxWidth) return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, maxWidth - this.font.width("…"))) + "…";
    }
}

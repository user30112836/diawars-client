package de.davidsw.diawarsclient;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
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
 * "Öffnen" (inventory menu instead of the client-mod menu,
 * {@link MenuPreferences}), "Beim Öffnen" (what a fresh menu open shows —
 * all start modes visible as a compact grid, the selected one disabled
 * and described underneath), and "Menü-Taste" (the key that opens the
 * menu, {@link MenuKeyBinding} — the same binding as in the vanilla
 * control settings). A guarded reset at the bottom restores all three
 * settings to their defaults. Persisted via {@link MenuPreferences} /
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
    private static final int INITIAL_CONTENT_HEIGHT = 221;

    private boolean listening;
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

        // --- Öffnen: inventory menu instead of the client-mod menu ---
        cy = addHeader(x, cy, w, top, bottom, "Öffnen");
        cy = addInventoryCheckbox(x, cy, w, top, bottom);

        // --- Beim Öffnen: every start mode visible in a compact grid ---
        cy += SECTION_GAP;
        cy = addHeader(x, cy, w, top, bottom, "Beim Öffnen");
        cy = addStartModeGrid(x, cy, w, top, bottom);
        cy = addNote(x, cy, w, top, bottom, MenuPreferences.startMode().description);

        // --- Menü-Taste: capture row + unbind / reset-to-default ---
        cy += SECTION_GAP;
        cy = addHeader(x, cy, w, top, bottom, "Menü-Taste");
        cy = addKeyButton(x, cy, w, top, bottom);
        cy = addKeyActionRow(x, cy, w, top, bottom);

        // --- Reset all of the above (guarded two-click, like the
        //     Sidebar/Border resets; no header, those have none either) ---
        cy += 6;
        cy = addResetAllButton(x, cy, w, top, bottom);

        contentHeight = cy;
        maxScroll = Math.max(0, contentHeight - viewH);
        scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset));

        addBackButton(this.height - 34);
    }

    private int addInventoryCheckbox(int x, int cy, int w, int top, int bottom) {
        int drawY = top + cy - scrollOffset;
        if (visible(drawY, ROW_HEIGHT, top, bottom)) {
            Checkbox box = Checkbox.builder(
                            Component.literal(cut("Inventar-Menü verwenden", Math.max(0, w - 26))), this.font)
                    .pos(x, drawY)
                    .selected(MenuPreferences.useInventoryMenu())
                    .maxWidth(Math.max(20, w))
                    .onValueChange((b, selected) -> MenuPreferences.setUseInventoryMenu(selected))
                    .build();
            box.setTooltip(Tooltip.create(Component.literal(
                    "Öffnet das Inventar-Menü statt das Client-Mod-Menü.\n"
                            + "Zurück zum Client-Menü mit /menu client.")));
            this.addRenderableWidget(box);
        }
        return cy + 24;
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
                            if (!listening) {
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
            unbind.active = !listening && !MenuKeyBinding.isUnbound();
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
            standard.active = !listening && !MenuKeyBinding.isDefault();
            standard.setTooltip(Tooltip.create(Component.literal(
                    "Stellt die Standardtaste wieder her (" + MenuKeyBinding.defaultDisplayName() + ")")));
            this.addRenderableWidget(standard);
        }
        return cy + ROW_STRIDE;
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
                                MenuPreferences.setUseInventoryMenu(false);
                                MenuPreferences.setStartMode(MenuPreferences.StartMode.UEBERSICHT);
                                MenuKeyBinding.resetToDefault();
                                render();
                            }
                        })
                    .bounds(x, drawY, w, ROW_HEIGHT)
                    .build();
            reset.active = !listening && (resetArmed || !isAllDefault());
            reset.setTooltip(Tooltip.create(Component.literal(
                    "Inventar-Menü aus · Beim Öffnen: Übersicht · Taste: Standard\n"
                            + "Server-Einstellungen (Border, Sidebar, …) bleiben unberührt.")));
            this.addRenderableWidget(reset);
        }
        return cy + ROW_STRIDE;
    }

    /** Whether all three settings are already at their defaults. */
    private boolean isAllDefault() {
        return !MenuPreferences.useInventoryMenu()
                && MenuPreferences.startMode() == MenuPreferences.StartMode.UEBERSICHT
                && MenuKeyBinding.isDefault();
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

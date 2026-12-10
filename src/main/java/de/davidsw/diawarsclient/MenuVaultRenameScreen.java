package de.davidsw.diawarsclient;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Separate dialog to rename the claimed vault (opened by the pen icon). */
public class MenuVaultRenameScreen extends MenuBaseScreen {
    private EditBox input;
    /** Current text; survives init() re-runs on window resize. */
    private String value;

    public MenuVaultRenameScreen(Screen parent, String currentName) {
        super("Name ändern", parent);
        this.value = currentName == null ? "" : currentName;
    }

    @Override
    protected void init() {
        this.clearWidgets(); this.clearIcons();

        int w = Math.min(340, this.width - margin * 2);
        int x = (this.width - w) / 2;
        this.input = new EditBox(this.font, x, 60, w, 20, Component.literal(""));
        this.input.setMaxLength(32);
        this.input.setHint(Component.literal("Name"));
        this.input.setResponder(v -> this.value = v);
        this.input.setValue(this.value);
        this.addRenderableWidget(this.input);
        this.setInitialFocus(this.input);

        int[] fit = UiFit.fit(new int[] { w / 2 }, 8, w, 60, 4);
        int by = this.height - 30;
        this.addRenderableWidget(Button.builder(Component.literal("Ändern"), p -> this.submit())
            .bounds(x + (w - fit[0]) / 2, by, fit[0], 20).build());
        addBackButton(by);
    }

    private void submit() {
        String name = this.input == null ? "" : this.input.getValue().trim();
        if (name.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("menu", "vault");
        o.addProperty("action", "click");
        o.addProperty("button", "rename");
        o.addProperty("name", name);
        MenuCache.action(o);
        this.onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
            this.submit();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor extractor, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick);
        extractor.centeredText(this.font, Component.literal("Neuer Name für dein Vault (1–32 Zeichen)"),
            this.width / 2, 44, 0xFFAAAAAA);
    }
}

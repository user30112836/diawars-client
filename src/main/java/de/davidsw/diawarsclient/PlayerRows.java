package de.davidsw.diawarsclient;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.List;
import java.util.function.Supplier;

/**
 * Shared player-list rows for the vault screens: head | name | action button,
 * styled like the gallery's image list, just a bit shorter (32px preview in
 * a 40px row on a 44px stride). The screens own the buttons/scrolling/paging;
 * this class only owns the layout constants and the head/name rendering.
 */
public final class PlayerRows {
    public static final int HEAD = 32;
    public static final int HEIGHT = 40;
    public static final int STRIDE = 44;

    public record Row(String name, Supplier<PlayerSkin> skin, int x, int y, int width, int nameX, int nameW) {}

    private PlayerRows() {
    }

    public static int buttonWidth(int tableW) {
        return Math.min(62, Math.max(44, tableW / 6));
    }

    public static int buttonY(int y) {
        return y + (HEIGHT - 20) / 2;
    }

    public static Row create(String name, Supplier<PlayerSkin> skin, int x, int y, int width, int buttonX) {
        int nameX = x + HEAD + 8;
        return new Row(name, skin, x, y, width, nameX, Math.max(20, buttonX - nameX - 8));
    }

    /** Row backgrounds go behind the buttons and heads, as in the gallery list. */
    public static void drawBackgrounds(GuiGraphicsExtractor e, List<Row> rows, int minY, int maxY) {
        for (Row row : rows) {
            if (row.y() + HEIGHT < minY || row.y() > maxY) continue;
            e.fill(row.x(), row.y(), row.x() + row.width(), row.y() + HEIGHT, 0x55FFFFFF);
        }
    }

    /** Heads and names go on top of the widgets, like the gallery previews. */
    public static void drawContents(GuiGraphicsExtractor e, Font font, List<Row> rows, int minY, int maxY) {
        for (Row row : rows) {
            if (row.y() + HEIGHT < minY || row.y() > maxY) continue;
            int px = row.x() + 3;
            int py = row.y() + (HEIGHT - HEAD) / 2;
            Identifier texture = PlayerHeadCache.textureOf(row.skin());
            if (texture == null) {
                e.fill(px, py, px + HEAD, py + HEAD, 0xFF333333);
                e.centeredText(font, Component.literal("?"), px + HEAD / 2,
                    py + (HEAD - font.lineHeight) / 2, 0xFFAAAAAA);
            } else {
                // Front face of a 64x64 skin: 8x8 at (8,8).
                e.blit(RenderPipelines.GUI_TEXTURED, texture, px, py,
                    8.0F, 8.0F, HEAD, HEAD, 8, 8, 64, 64);
            }
            e.text(font, Component.literal(cut(font, row.name(), row.nameW())),
                row.nameX(), row.y() + (HEIGHT - font.lineHeight) / 2, 0xFFFFFFFF);
        }
    }

    private static String cut(Font font, String s, int maxWidth) {
        if (s == null) return "";
        if (font.width(s) <= maxWidth) return s;
        return font.plainSubstrByWidth(s, Math.max(0, maxWidth - font.width("..."))) + "...";
    }
}

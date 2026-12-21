package com.cobbleverse.challenges.client;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

final class QuestScreenTextures {
    static final int ICON_SIZE = 16;

    private static final int ATLAS_SIZE = 64;
    private static final Identifier ATLAS = Identifier.of("cobbleverse_challenges", "textures/gui/quest_icons.png");
    private static final Identifier FRAME = Identifier.of("cobblemon", "textures/gui/pokedex/pokedex_base_red.png");
    private static final int FRAME_WIDTH = 345;
    private static final int FRAME_HEIGHT = 207;
    private static final int FRAME_EDGE = 20;

    private static final Identifier BOOK = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/main.png");
    private final ResourceManager resources;
    private final Map<String, Identifier> chapterIcons = new HashMap<>();
    private final boolean frameAvailable;
    private final EnumSet<Icon> cobblemonIcons = EnumSet.noneOf(Icon.class);

    QuestScreenTextures(ResourceManager resources) {
        this.resources = resources;
        frameAvailable = resources.getResource(FRAME).isPresent();
        for (Icon icon : Icon.values()) {
            if (icon.texture != null && resources.getResource(icon.texture).isPresent()) {
                cobblemonIcons.add(icon);
            }
        }
    }

    boolean drawFrame(DrawContext context, int left, int top, int right, int bottom) {
        int insideWidth = right - left - 2 * FRAME_EDGE;
        int insideHeight = bottom - top - 2 * FRAME_EDGE;
        if (!frameAvailable || insideWidth <= 0 || insideHeight <= 0) return false;

        // Draw the eight edges of the device so its corners keep their pixel proportions.
        int centerX = left + FRAME_EDGE;
        int centerY = top + FRAME_EDGE;
        int rightEdge = right - FRAME_EDGE;
        int bottomEdge = bottom - FRAME_EDGE;
        int sourceRight = FRAME_WIDTH - FRAME_EDGE;
        int sourceBottom = FRAME_HEIGHT - FRAME_EDGE;
        int sourceWidth = FRAME_WIDTH - 2 * FRAME_EDGE;
        int sourceHeight = FRAME_HEIGHT - 2 * FRAME_EDGE;
        framePiece(context, left, top, FRAME_EDGE, FRAME_EDGE, 0, 0, FRAME_EDGE, FRAME_EDGE);
        framePiece(context, centerX, top, insideWidth, FRAME_EDGE, FRAME_EDGE, 0, sourceWidth, FRAME_EDGE);
        framePiece(context, rightEdge, top, FRAME_EDGE, FRAME_EDGE, sourceRight, 0, FRAME_EDGE, FRAME_EDGE);
        framePiece(context, left, centerY, FRAME_EDGE, insideHeight, 0, FRAME_EDGE, FRAME_EDGE, sourceHeight);
        framePiece(context, rightEdge, centerY, FRAME_EDGE, insideHeight, sourceRight, FRAME_EDGE, FRAME_EDGE, sourceHeight);
        framePiece(context, left, bottomEdge, FRAME_EDGE, FRAME_EDGE, 0, sourceBottom, FRAME_EDGE, FRAME_EDGE);
        framePiece(context, centerX, bottomEdge, insideWidth, FRAME_EDGE, FRAME_EDGE, sourceBottom, sourceWidth, FRAME_EDGE);
        framePiece(context, rightEdge, bottomEdge, FRAME_EDGE, FRAME_EDGE, sourceRight, sourceBottom, FRAME_EDGE, FRAME_EDGE);
        return true;
    }

    private static void framePiece(DrawContext context, int x, int y, int width, int height,
                                   int u, int v, int sourceWidth, int sourceHeight) {
        context.drawTexture(FRAME, x, y, width, height, (float) u, (float) v,
            sourceWidth, sourceHeight, FRAME_WIDTH, FRAME_HEIGHT);
    }

    void drawBadge(DrawContext context, String name, int x, int y) {
        Identifier icon = chapterIcons.computeIfAbsent(name, key -> {
            if (!key.matches("[a-z0-9_-]+")) return BOOK;
            Identifier texture = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/" + key + ".png");
            return resources.getResource(texture).isPresent() ? texture : BOOK;
        });
        context.drawTexture(icon, x, y, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
    }

    void drawIcon(DrawContext context, Icon icon, int x, int y, boolean highlighted) {
        if (cobblemonIcons.contains(icon)) {
            int size = Math.min(ICON_SIZE, icon.sourceSize);
            int inset = (ICON_SIZE - size) / 2;
            int frame = icon.twoStates && !highlighted ? icon.sourceSize : 0;
            context.drawTexture(icon.texture, x + inset, y + inset, size, size, 0.0F, (float) frame,
                icon.sourceSize, icon.sourceSize, icon.sourceSize, icon.sourceSize * (icon.twoStates ? 2 : 1));
            return;
        }
        context.drawTexture(ATLAS, x, y, icon.atlasSlot % 4 * ICON_SIZE, icon.atlasSlot / 4 * ICON_SIZE,
            ICON_SIZE, ICON_SIZE, ATLAS_SIZE, ATLAS_SIZE);
    }

    enum Icon {
        CAPTURE(0, "gui/pokedex/caught_icon.png", 14, false),
        DEFEAT(1, "gui/interact/interact_wheel_icon_battle.png", 32, false),
        EVOLVE(2, "gui/summary/icon_shiny.png", 16, false),
        BREED(3),
        TRADE(4, "gui/interact/interact_wheel_icon_trade.png", 32, false),
        FISH(5, "item/fishing/poke_rod.png", 16, false),
        MINE(6),
        CRAFT(7),
        EXPLORE(8, "gui/pokedex/tab_locations.png", 16, true),
        HEAL(9, "item/medicine/potion.png", 16, false),
        BATTLE(10, "gui/interact/interact_wheel_icon_battle.png", 32, false),
        DAILY(11, "gui/pokedex/tab_info.png", 16, true),
        WEEKLY(12, "gui/pokedex/tab_stats.png", 16, true),
        HISTORY(13, "gui/pokedex/tab_drops.png", 16, true),
        JOURNAL(14, "gui/pokedex/caught_icon.png", 14, false);

        private final int atlasSlot;
        private final Identifier texture;
        private final int sourceSize;
        private final boolean twoStates;

        Icon(int atlasSlot) {
            this(atlasSlot, null, 0, false);
        }

        Icon(int atlasSlot, String path, int sourceSize, boolean twoStates) {
            this.atlasSlot = atlasSlot;
            this.texture = path == null ? null : Identifier.of("cobblemon", "textures/" + path);
            this.sourceSize = sourceSize;
            this.twoStates = twoStates;
        }
    }
}

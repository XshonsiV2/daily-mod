package com.cobbleverse.challenges.client;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

final class QuestScreenTextures {
    static final int ICON_SIZE = 16;

    private static final int ATLAS_SIZE = 64;
    private static final Identifier ATLAS = Identifier.of("cobbleverse_challenges", "textures/gui/quest_icons.png");
    private static final Identifier FRAME = Identifier.of("cobbleverse_challenges", "textures/gui/atlas_frame.png");
    private static final int FRAME_WIDTH = 345;
    private static final int FRAME_HEIGHT = 207;
    private static final int FRAME_EDGE = 20;

    private static final Identifier BOOK = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/main.png");
    private final ResourceManager resources;
    private final Map<String, Identifier> chapterIcons = new HashMap<>();
    private final boolean frameAvailable;

    QuestScreenTextures(ResourceManager resources) {
        this.resources = resources;
        frameAvailable = resources.getResource(FRAME).isPresent();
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
        if (highlighted && (icon == Icon.EXPLORE || icon == Icon.DAILY || icon == Icon.WEEKLY || icon == Icon.HISTORY)) {
            context.fill(x + 3, y + 15, x + 13, y + 16, QuestTheme.AQUA);
        }
        context.drawTexture(ATLAS, x, y, icon.atlasSlot % 4 * ICON_SIZE, icon.atlasSlot / 4 * ICON_SIZE,
            ICON_SIZE, ICON_SIZE, ATLAS_SIZE, ATLAS_SIZE);
    }

    enum Icon {
        CAPTURE(0), DEFEAT(1), EVOLVE(2), BREED(3), TRADE(4), FISH(5), MINE(6), CRAFT(7),
        EXPLORE(8), HEAL(9), BATTLE(10), DAILY(11), WEEKLY(12), HISTORY(13), JOURNAL(14);

        private final int atlasSlot;

        Icon(int atlasSlot) {
            this.atlasSlot = atlasSlot;
        }
    }
}

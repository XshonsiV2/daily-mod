package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.UI;
import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.MasterCircuit;
import com.cobbleverse.challenges.MasterCircuit.FinaleView;
import com.cobbleverse.challenges.MasterCircuit.Postcard;
import com.cobbleverse.challenges.MasterCircuit.TileView;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * Renders Daily Quest 1.3.0 · Circuito Maestro inside Weekly -> Circuito.
 * Uses classic Daily Quest palette + bundled 16x16 pixel-art tile/ribbon icons,
 * supports scales 2/3/4 in es_es and en_us, P to pin a line to QuestHud,
 * tile preview on click, live minimum opponent level, and 2-click confirmation on finale switch.
 */
final class MasterCircuitView {
    static final Identifier TEX_TILE_OPEN = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/circuit/tile_open.png");
    static final Identifier TEX_TILE_DONE = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/circuit/tile_done.png");
    static final Identifier TEX_TILE_PINNED = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/circuit/tile_pinned.png");
    static final Identifier TEX_TILE_GOLD = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/circuit/tile_gold.png");

    private static final int GRID_GAP = 3;
    private static final int TILE_H = 34;
    private static final int LINE_BAR_H = 20;
    private static final int FINALE_GAP = 4;

    private int selectedTile = 0;
    private int browsedLine = 6; // Default to main diagonal (Mixed)
    private String pendingSwitchFinale = "";

    void reset() {
        selectedTile = 0;
        browsedLine = 6;
        pendingSwitchFinale = "";
    }

    static Identifier ribbonTexture(String finaleId) {
        String safe = MasterCircuit.isValidFinale(finaleId) ? finaleId : MasterCircuit.FINALE_MIXED;
        return Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/circuit/ribbon_" + safe + ".png");
    }

    static boolean hasTexture(Identifier id) {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null && mc.getResourceManager() != null && mc.getResourceManager().getResource(id).isPresent();
    }

    static void drawCircuitIcon(DrawContext ctx, QuestScreenTextures textures, Identifier tex, Icon fallback, int x, int y, boolean active) {
        if (hasTexture(tex)) {
            ctx.drawTexture(tex, x, y, 16, 16, 0f, 0f, 16, 16, 16, 16);
        } else if (textures != null) {
            textures.drawIcon(ctx, fallback, x, y, active);
        }
    }

    void togglePinCurrentLine(MasterCircuit.View view) {
        if (view == null || !view.enabled()) return;
        int line = currentLine(view);
        if (view.pinnedLine() == line) {
            ClientChallengeState.requestCircuitPin(-1);
        } else {
            ClientChallengeState.requestCircuitPin(line);
        }
    }

    private int currentLine(MasterCircuit.View view) {
        if (browsedLine >= 0 && browsedLine < MasterCircuit.LINES.length) return browsedLine;
        return view != null && view.pinnedLine() >= 0 ? view.pinnedLine() : 6;
    }

    private static boolean tileInLine(int tileIdx, int lineIdx) {
        if (lineIdx < 0 || lineIdx >= MasterCircuit.LINES.length) return false;
        for (int cell : MasterCircuit.LINES[lineIdx]) {
            if (cell == tileIdx) return true;
        }
        return false;
    }

    int contentHeight(TextRenderer font, int width, MasterCircuit.View view) {
        if (view == null || !view.enabled() || view.tiles() == null || view.tiles().size() < 9) {
            return 28;
        }
        int safeW = Math.max(140, width);
        int h = bannerHeight(font, safeW, view) + 4;
        h += 3 * TILE_H + 2 * GRID_GAP + 4; // 3x3 grid
        h += LINE_BAR_H + 4;                // line & pin bar
        h += previewHeight(font, safeW, view) + 4;
        if (view.lastFeedbackKey() != null && !view.lastFeedbackKey().isEmpty()) {
            String fb = localizeFeedback(view.lastFeedbackKey(), view.lastFeedbackArg());
            int fbLines = Math.max(1, font.wrapLines(Text.literal(fb), Math.max(80, safeW - 14)).size());
            h += 10 + fbLines * 10 + 4;
        }
        if (view.weekWon()) {
            h += 48 + 4; // won week postcard banner
        }
        h += 14; // Finales heading
        for (FinaleView f : view.finales()) {
            h += finaleCardHeight(font, safeW, view, f) + FINALE_GAP;
        }
        return h + 4;
    }

    private int bannerHeight(TextRenderer font, int width, MasterCircuit.View view) {
        String topLeft = bannerTitle(view);
        String topRight = bannerMeta(view);
        boolean wrapTop = font.getWidth(topLeft) + font.getWidth(topRight) + 20 > width;
        return wrapTop ? 40 : 30;
    }

    private int previewHeight(TextRenderer font, int width, MasterCircuit.View view) {
        TileView tile = view.tiles().get(Math.clamp(selectedTile, 0, 8));
        int textW = Math.max(80, width - 38);
        int descLines = Math.min(3, Math.max(1, font.wrapLines(Text.literal(tileDescription(tile)), textW).size()));
        return 22 + descLines * 10 + 12;
    }

    private int finaleCardHeight(TextRenderer font, int width, MasterCircuit.View view, FinaleView f) {
        int textW = Math.max(80, width - 44);
        String desc = finaleDescription(f.id(), view.singleBiomeMode());
        int descLines = Math.min(3, Math.max(1, font.wrapLines(Text.literal(desc), textW).size()));
        String statusLine = finaleStatusDetail(view, f);
        int statusLines = statusLine.isEmpty() ? 0 : Math.min(2, font.wrapLines(Text.literal(statusLine), textW).size());
        return 20 + descLines * 10 + statusLines * 10 + 20;
    }

    void render(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                MasterCircuit.View view, Rect viewport, int scroll, int mouseX, int mouseY, float delta) {
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        if (view == null || !view.enabled() || view.tiles() == null || view.tiles().size() < 9) {
            plate(ctx, viewport.left(), viewport.top(), viewport.right(), Math.min(viewport.bottom(), viewport.top() + 24), OUTLINE, HEADER);
            String msg = translate(view == null ? "circuit_loading" : "circuit_disabled");
            ctx.drawText(font, trim(font, msg, viewport.width() - 14), viewport.left() + 7, viewport.top() + 8, DISPLAY_MUTED, false);
            return;
        }

        int left = viewport.left();
        int right = viewport.right();
        int width = viewport.width();
        int y = viewport.top() - scroll;
        boolean pointerInView = viewport.contains(mouseX, mouseY);
        int shownLine = currentLine(view);
        int pinnedLine = view.pinnedLine();

        ctx.enableScissor(viewport.left(), viewport.top(), viewport.right(), viewport.bottom());

        // 1. Header Banner (Template + Progress + Ribbons + Min Opponent Level)
        int bh = bannerHeight(font, width, view);
        plate(ctx, left, y, right, y + bh, view.allNineComplete() ? MILESTONE_GOLD : OUTLINE, HEADER);
        ctx.fill(left + 2, y + bh - 2, right - 2, y + bh - 1, HEADER_LINE);
        String topLeft = bannerTitle(view);
        String topRight = bannerMeta(view);
        String subLine = Text.translatable(UI + "circuit_min_rival_banner", view.minOpponentLevel(),
            view.ribbons() == null ? 0 : view.ribbons().size()).getString();
        if (view.circuitMasterTitle()) {
            subLine = subLine + " · ★ " + translate("circuit_master_title");
        }
        if (bh >= 40) {
            ctx.drawText(font, trim(font, topLeft, width - 14), left + 7, y + 5, AQUA, false);
            ctx.drawText(font, trim(font, topRight, width - 14), left + 7, y + 16, view.allNineComplete() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);
            ctx.drawText(font, trim(font, subLine, width - 14), left + 7, y + 27, DISPLAY_MUTED, false);
        } else {
            int rw = font.getWidth(topRight);
            ctx.drawText(font, trim(font, topLeft, Math.max(30, width - rw - 18)), left + 7, y + 5, AQUA, false);
            ctx.drawText(font, topRight, right - 7 - rw, y + 5, view.allNineComplete() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);
            ctx.drawText(font, trim(font, subLine, width - 14), left + 7, y + 17, DISPLAY_MUTED, false);
        }
        y += bh + 4;

        // 2. 3x3 Grid
        int cellW = (width - 2 * GRID_GAP) / 3;
        for (int row = 0; row < 3; row++) {
            int ry = y + row * (TILE_H + GRID_GAP);
            for (int col = 0; col < 3; col++) {
                int idx = row * 3 + col;
                int cx = left + col * (cellW + GRID_GAP);
                int cx2 = col == 2 ? right : cx + cellW;
                Rect cell = new Rect(cx, ry, cx2, ry + TILE_H);
                if (cell.bottom() > viewport.top() && cell.top() < viewport.bottom()) {
                    TileView tile = view.tiles().get(idx);
                    boolean isSel = idx == selectedTile;
                    boolean inPinned = pinnedLine >= 0 && tileInLine(idx, pinnedLine);
                    boolean inBrowsed = tileInLine(idx, shownLine);
                    boolean hov = pointerInView && cell.contains(mouseX, mouseY);
                    drawTile(ctx, font, textures, cell, tile, view.allNineComplete(), isSel, inPinned, inBrowsed, hov);
                }
            }
        }
        y += 3 * TILE_H + 2 * GRID_GAP + 4;

        // 3. Line selector & [P] Pin bar
        Rect lineBar = new Rect(left, y, right, y + LINE_BAR_H);
        if (lineBar.bottom() > viewport.top() && lineBar.top() < viewport.bottom()) {
            drawLineBar(ctx, font, lineBar, view, shownLine, pointerInView, mouseX, mouseY);
        }
        y += LINE_BAR_H + 4;

        // 4. Selected Tile Preview Panel
        int ph = previewHeight(font, width, view);
        Rect preview = new Rect(left, y, right, y + ph);
        if (preview.bottom() > viewport.top() && preview.top() < viewport.bottom()) {
            drawTilePreview(ctx, font, textures, preview, view, view.tiles().get(Math.clamp(selectedTile, 0, 8)));
        }
        y += ph + 4;

        // 5. Feedback Banner (clear explanation for why an attempt did not count)
        if (view.lastFeedbackKey() != null && !view.lastFeedbackKey().isEmpty()) {
            String fb = localizeFeedback(view.lastFeedbackKey(), view.lastFeedbackArg());
            List<OrderedText> fbLines = font.wrapLines(Text.literal("⚠ " + fb), Math.max(80, width - 14));
            int fbh = 10 + Math.max(1, fbLines.size()) * 10;
            if (y + fbh > viewport.top() && y < viewport.bottom()) {
                plate(ctx, left, y, right, y + fbh, MILESTONE_GOLD, MILESTONE_GOLD_BACKGROUND);
                int fy = y + 5;
                for (OrderedText line : fbLines) {
                    ctx.drawText(font, line, left + 7, fy, GOLD_INK, false);
                    fy += 10;
                }
            }
            y += fbh + 4;
        }

        // 6. Won week postcard summary
        if (view.weekWon()) {
            Rect wonRect = new Rect(left, y, right, y + 48);
            if (wonRect.bottom() > viewport.top() && wonRect.top() < viewport.bottom()) {
                drawWonBanner(ctx, font, textures, atlasIcons, wonRect, view, delta);
            }
            y += 52;
        }

        // 7. Four Finales section
        String finHeading = translate("circuit_finales_heading");
        if (y + 14 > viewport.top() && y < viewport.bottom()) {
            ctx.drawText(font, finHeading, left + 2, y + 2, WHITE, false);
            int ruleLeft = left + 2 + font.getWidth(finHeading) + 6;
            if (ruleLeft < right - 4) ctx.fill(ruleLeft, y + 6, right - 2, y + 7, HEADER_LINE);
        }
        y += 14;

        for (FinaleView f : view.finales()) {
            int fh = finaleCardHeight(font, width, view, f);
            Rect card = new Rect(left, y, right, y + fh);
            if (card.bottom() > viewport.top() && card.top() < viewport.bottom()) {
                drawFinaleCard(ctx, font, textures, atlasIcons, card, view, f, pointerInView, mouseX, mouseY, delta);
            }
            y += fh + FINALE_GAP;
        }

        ctx.disableScissor();
    }

    boolean mouseClicked(double mouseX, double mouseY, TextRenderer font, MasterCircuit.View view,
                         Rect viewport, int scroll) {
        if (view == null || !view.enabled() || view.tiles() == null || view.tiles().size() < 9
            || !viewport.contains(mouseX, mouseY)) {
            return false;
        }
        int left = viewport.left();
        int right = viewport.right();
        int width = viewport.width();
        int y = viewport.top() - scroll;

        y += bannerHeight(font, width, view) + 4;

        // 1. Click on 3x3 grid tile -> select preview
        int cellW = (width - 2 * GRID_GAP) / 3;
        for (int row = 0; row < 3; row++) {
            int ry = y + row * (TILE_H + GRID_GAP);
            for (int col = 0; col < 3; col++) {
                int idx = row * 3 + col;
                int cx = left + col * (cellW + GRID_GAP);
                int cx2 = col == 2 ? right : cx + cellW;
                Rect cell = new Rect(cx, ry, cx2, ry + TILE_H);
                if (cell.contains(mouseX, mouseY)) {
                    selectedTile = idx;
                    pendingSwitchFinale = "";
                    return true;
                }
            }
        }
        y += 3 * TILE_H + 2 * GRID_GAP + 4;

        // 2. Click on Line Bar (<, >, Pin)
        Rect lineBar = new Rect(left, y, right, y + LINE_BAR_H);
        if (lineBar.contains(mouseX, mouseY)) {
            Rect prev = new Rect(lineBar.left() + 3, lineBar.top() + 3, lineBar.left() + 19, lineBar.bottom() - 3);
            Rect next = new Rect(lineBar.left() + 21, lineBar.top() + 3, lineBar.left() + 37, lineBar.bottom() - 3);
            int pinW = Math.min(88, Math.max(62, lineBar.width() / 4));
            Rect pinBtn = new Rect(lineBar.right() - 3 - pinW, lineBar.top() + 3, lineBar.right() - 3, lineBar.bottom() - 3);
            if (prev.contains(mouseX, mouseY)) {
                browsedLine = Math.floorMod(currentLine(view) - 1, MasterCircuit.LINES.length);
                return true;
            }
            if (next.contains(mouseX, mouseY)) {
                browsedLine = Math.floorMod(currentLine(view) + 1, MasterCircuit.LINES.length);
                return true;
            }
            if (pinBtn.contains(mouseX, mouseY)) {
                togglePinCurrentLine(view);
                return true;
            }
            return false;
        }
        y += LINE_BAR_H + 4;

        // Skip preview, feedback, won banner, heading
        y += previewHeight(font, width, view) + 4;
        if (view.lastFeedbackKey() != null && !view.lastFeedbackKey().isEmpty()) {
            String fb = localizeFeedback(view.lastFeedbackKey(), view.lastFeedbackArg());
            int fbLines = Math.max(1, font.wrapLines(Text.literal("⚠ " + fb), Math.max(80, width - 14)).size());
            y += 10 + fbLines * 10 + 4;
        }
        if (view.weekWon()) y += 52;
        y += 14;

        // 3. Click on Finale action buttons
        boolean anyActive = view.activeFinale() != null && !view.activeFinale().isEmpty();
        for (FinaleView f : view.finales()) {
            int fh = finaleCardHeight(font, width, view, f);
            Rect card = new Rect(left, y, right, y + fh);
            Rect btn = finaleActionButton(card);
            if (btn.contains(mouseX, mouseY)) {
                if (view.weekWon()) return false;
                if (f.active()) {
                    pendingSwitchFinale = "";
                    ClientChallengeState.requestCircuitFinaleRestart();
                    return true;
                }
                if (f.unlocked()) {
                    if (anyActive && !f.id().equals(pendingSwitchFinale)) {
                        // First click asks for confirmation before switching finale.
                        pendingSwitchFinale = f.id();
                        return true;
                    }
                    pendingSwitchFinale = "";
                    ClientChallengeState.requestCircuitFinaleStart(f.id());
                    return true;
                }
            }
            y += fh + FINALE_GAP;
        }
        pendingSwitchFinale = "";
        return false;
    }

    private void drawTile(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, Rect r, TileView tile,
                          boolean allNine, boolean selected, boolean inPinned, boolean inBrowsed, boolean hovered) {
        int border = selected ? WHITE : allNine ? MILESTONE_GOLD : tile.completed() ? COMPLETE
            : inPinned ? AQUA : inBrowsed ? TAB_SELECTED : OUTLINE;
        int bg = allNine ? MILESTONE_GOLD_BACKGROUND : tile.completed() ? COMPLETE_BACKGROUND
            : hovered ? CARD_HOVER : CARD;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), border, bg);
        if (inPinned && !tile.completed()) {
            ctx.fill(r.left() + 1, r.top() + 3, r.left() + 3, r.bottom() - 3, AQUA);
        } else if (tile.completed()) {
            ctx.fill(r.left() + 1, r.top() + 3, r.left() + 3, r.bottom() - 3, allNine ? MILESTONE_GOLD : COMPLETE);
        }

        Identifier tileTex = allNine ? TEX_TILE_GOLD : tile.completed() ? TEX_TILE_DONE : inPinned ? TEX_TILE_PINNED : TEX_TILE_OPEN;
        Icon fallback = switch (tile.category()) {
            case "capture" -> Icon.CAPTURE;
            case "explore" -> Icon.EXPLORE;
            default -> Icon.BATTLE;
        };
        drawCircuitIcon(ctx, textures, tileTex, fallback, r.left() + 4, r.top() + 9, tile.completed() || inPinned);

        String sym = allNine ? "★" : tile.completed() ? "✓" : inPinned ? "▸" : "○";
        String count = tile.progress() + "/" + tile.target();
        String head = sym + " " + count;
        int tx = r.left() + 22;
        int avail = Math.max(16, r.right() - 4 - tx);
        int headColor = allNine ? GOLD_INK : tile.completed() ? COMPLETE : inPinned ? TAB_SELECTED : CARD_MUTED;
        ctx.drawText(font, trim(font, head, avail), tx, r.top() + 4, headColor, false);

        String label = tileShortLabel(tile);
        List<OrderedText> lines = font.wrapLines(Text.literal(label), avail);
        int ly = r.top() + 14;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            ctx.drawText(font, lines.get(i), tx, ly, CARD_TEXT, false);
            ly += 9;
        }
    }

    private void drawLineBar(DrawContext ctx, TextRenderer font, Rect r, MasterCircuit.View view,
                             int shownLine, boolean pointerInView, int mouseX, int mouseY) {
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), OUTLINE, HEADER);
        Rect prev = new Rect(r.left() + 3, r.top() + 3, r.left() + 19, r.bottom() - 3);
        Rect next = new Rect(r.left() + 21, r.top() + 3, r.left() + 37, r.bottom() - 3);
        int pinW = Math.min(88, Math.max(62, r.width() / 4));
        Rect pinBtn = new Rect(r.right() - 3 - pinW, r.top() + 3, r.right() - 3, r.bottom() - 3);

        boolean pHov = pointerInView && prev.contains(mouseX, mouseY);
        boolean nHov = pointerInView && next.contains(mouseX, mouseY);
        plate(ctx, prev.left(), prev.top(), prev.right(), prev.bottom(), OUTLINE, pHov ? CLAIM_HOVER : TAB_IDLE);
        ctx.drawText(font, "‹", prev.left() + 6, prev.top() + 3, WHITE, false);
        plate(ctx, next.left(), next.top(), next.right(), next.bottom(), OUTLINE, nHov ? CLAIM_HOVER : TAB_IDLE);
        ctx.drawText(font, "›", next.left() + 6, next.top() + 3, WHITE, false);

        boolean isPinned = view.pinnedLine() == shownLine;
        boolean lineDone = view.completedLines() != null && view.completedLines().contains(shownLine);
        String lineTitle = lineName(shownLine) + (lineDone ? " ✓" : "");
        int midLeft = next.right() + 6;
        int midMax = Math.max(20, pinBtn.left() - 6 - midLeft);
        ctx.drawText(font, trim(font, lineTitle, midMax), midLeft, r.top() + 6, isPinned ? AQUA : WHITE, false);

        boolean pinHov = pointerInView && pinBtn.contains(mouseX, mouseY);
        int pinFill = isPinned ? (pinHov ? CLAIM_HOVER : TAB_SELECTED) : (pinHov ? CLAIM_HOVER : CLAIM_BUTTON);
        plate(ctx, pinBtn.left(), pinBtn.top(), pinBtn.right(), pinBtn.bottom(), isPinned ? AQUA : OUTLINE, pinFill);
        String pinLabel = translate(isPinned ? "circuit_unpin_hud" : "circuit_pin_hud");
        String cap = trim(font, pinLabel, pinBtn.width() - 6);
        ctx.drawText(font, cap, pinBtn.left() + (pinBtn.width() - font.getWidth(cap)) / 2, pinBtn.top() + 3,
            isPinned ? AQUA : WHITE, false);
    }

    private void drawTilePreview(DrawContext ctx, TextRenderer font, QuestScreenTextures textures,
                                 Rect r, MasterCircuit.View view, TileView tile) {
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), tile.completed() ? COMPLETE : OUTLINE, CARD);
        ctx.fill(r.left() + 4, r.top() + 1, r.right() - 3, r.top() + 2, HIGHLIGHT);
        plate(ctx, r.left() + 6, r.top() + 6, r.left() + 28, r.top() + 28, CARD_EDGE, HEADER);
        Identifier tex = view.allNineComplete() ? TEX_TILE_GOLD : tile.completed() ? TEX_TILE_DONE : TEX_TILE_OPEN;
        Icon fallback = "capture".equals(tile.category()) ? Icon.CAPTURE : "explore".equals(tile.category()) ? Icon.EXPLORE : Icon.BATTLE;
        drawCircuitIcon(ctx, textures, tex, fallback, r.left() + 9, r.top() + 9, true);

        int tx = r.left() + 33;
        int avail = Math.max(40, r.right() - 7 - tx);
        String cat = translate("circuit_cat_" + tile.category());
        String header = Text.translatable(UI + "circuit_tile_preview_head", tile.index() + 1, cat, tile.progress(), tile.target()).getString();
        ctx.drawText(font, trim(font, header, avail), tx, r.top() + 5, tile.completed() ? COMPLETE : CARD_TEXT, false);

        List<OrderedText> lines = font.wrapLines(Text.literal(tileDescription(tile)), avail);
        int ly = r.top() + 17;
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            ctx.drawText(font, lines.get(i), tx, ly, CARD_MUTED, false);
            ly += 10;
        }
        String hint = translate("circuit_overlap_tip");
        ctx.drawText(font, trim(font, hint, avail), tx, r.bottom() - 12, TAB_SELECTED, false);
    }

    private void drawWonBanner(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                               Rect r, MasterCircuit.View view, float delta) {
        boolean gold = view.allNineComplete();
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), gold ? MILESTONE_GOLD : COMPLETE,
            gold ? MILESTONE_GOLD_BACKGROUND : COMPLETE_BACKGROUND);
        Postcard latest = null;
        if (view.postcards() != null) {
            for (Postcard p : view.postcards()) {
                if (view.weeklyCycle().equals(p.weeklyCycle())) {
                    latest = p;
                    break;
                }
            }
        }
        int boxX = r.left() + 6;
        int boxY = r.top() + 6;
        plate(ctx, boxX, boxY, boxX + 36, boxY + 36, gold ? MILESTONE_GOLD : OUTLINE, HEADER);
        boolean drew = latest != null && !latest.primarySpecies().isEmpty() && atlasIcons != null
            && atlasIcons.drawSpeciesPortrait(ctx, latest.primarySpecies(), latest.primaryForm(), latest.primaryShiny(),
                boxX + 2, boxY + 2, 32, delta);
        if (!drew) {
            drawCircuitIcon(ctx, textures, ribbonTexture(view.wonFinale()), Icon.WEEKLY, boxX + 10, boxY + 10, true);
        }
        int tx = boxX + 42;
        int avail = Math.max(40, r.right() - 7 - tx);
        String title = Text.translatable(UI + "circuit_week_won_title",
            translate("circuit_finale_" + view.wonFinale() + "_title")).getString();
        ctx.drawText(font, trim(font, "★ " + title, avail), tx, r.top() + 7, gold ? GOLD_INK : COMPLETE, false);
        String line2 = gold ? translate("circuit_gold_unlocked_note")
            : Text.translatable(UI + "circuit_gold_remaining_note", view.completedTiles()).getString();
        ctx.drawText(font, trim(font, line2, avail), tx, r.top() + 19, CARD_TEXT, false);
        ctx.drawText(font, trim(font, translate("circuit_album_hint"), avail), tx, r.top() + 31, CARD_MUTED, false);
    }

    private void drawFinaleCard(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                                Rect r, MasterCircuit.View view, FinaleView f, boolean pointerInView,
                                int mouseX, int mouseY, float delta) {
        boolean active = f.active();
        boolean won = f.wonThisWeek();
        boolean unlocked = f.unlocked();
        boolean confirming = f.id().equals(pendingSwitchFinale);

        int border = won ? MILESTONE_GOLD : active ? AQUA : confirming ? MILESTONE_GOLD : unlocked ? TAB_SELECTED : OUTLINE;
        int bg = won ? MILESTONE_GOLD_BACKGROUND : !unlocked ? NEUTRAL : CARD;
        int accent = won ? MILESTONE_GOLD : active ? AQUA : unlocked ? COMPLETE : CARD_EDGE;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), border, bg);
        ctx.fill(r.left() + 4, r.top() + 1, r.right() - 3, r.top() + 2, HIGHLIGHT);
        ctx.fill(r.left() + 1, r.top() + 4, r.left() + 3, r.bottom() - 4, accent);

        // Left icon (companion portrait when active with species, else specialty ribbon)
        int boxX = r.left() + 6;
        int boxY = r.top() + 6;
        plate(ctx, boxX, boxY, boxX + 24, boxY + 24, f.ribbonEarned() ? MILESTONE_GOLD : CARD_EDGE, HEADER);
        boolean drewCompanion = active && !f.companionSpecies().isEmpty() && atlasIcons != null
            && atlasIcons.drawSpeciesPortrait(ctx, f.companionSpecies(), f.companionForm(), f.companionShiny(),
                boxX + 2, boxY + 2, 20, delta);
        if (!drewCompanion) {
            drawCircuitIcon(ctx, textures, ribbonTexture(f.id()), Icon.WEEKLY, boxX + 4, boxY + 4, unlocked || f.ribbonEarned());
        }

        int tx = r.left() + 34;
        int tr = r.right() - 7;
        String badge = won ? translate("circuit_state_won")
            : active ? translate("circuit_state_active")
            : unlocked ? translate("circuit_state_unlocked")
            : translate("circuit_state_locked");
        if (f.ribbonEarned()) badge = "★ " + badge;
        int badgeW = font.getWidth(badge);
        stepFill(ctx, tr - badgeW - 8, r.top() + 5, tr, r.top() + 16, active ? TAB_SELECTED : HEADER);
        ctx.drawText(font, badge, tr - badgeW - 4, r.top() + 7, won ? MILESTONE_GOLD_BACKGROUND : active ? AQUA : DISPLAY_MUTED, false);

        String title = translate("circuit_finale_" + f.id() + "_title");
        if (f.personalBestFails() >= 0) {
            title = title + " · " + Text.translatable(UI + "circuit_best_fails", f.personalBestFails()).getString();
        }
        ctx.drawText(font, trim(font, title, Math.max(20, tr - badgeW - 14 - tx)), tx, r.top() + 7,
            won ? GOLD_INK : CARD_TEXT, false);

        int descW = Math.max(60, tr - tx);
        int dy = r.top() + 19;
        for (OrderedText line : font.wrapLines(Text.literal(finaleDescription(f.id(), view.singleBiomeMode())), descW).stream().limit(3).toList()) {
            ctx.drawText(font, line, tx, dy, CARD_MUTED, false);
            dy += 10;
        }
        String statusLine = finaleStatusDetail(view, f);
        if (!statusLine.isEmpty()) {
            for (OrderedText line : font.wrapLines(Text.literal(statusLine), descW).stream().limit(2).toList()) {
                ctx.drawText(font, line, tx, dy, confirming ? GOLD_INK : TAB_SELECTED, false);
                dy += 10;
            }
        }

        // Bottom stage bar + action button
        Rect btn = finaleActionButton(r);
        int barLeft = r.left() + 8;
        String prog = f.stage() + "/" + f.maxStages();
        int progW = font.getWidth(prog);
        int progLeft = btn.left() - progW - 6;
        int barRight = progLeft - 5;
        int barY = btn.top() + 4;
        if (barRight > barLeft) {
            ctx.fill(barLeft, barY, barRight, barY + 6, TRACK);
            int fill = (int) ((long) (barRight - barLeft) * f.stage() / Math.max(1, f.maxStages()));
            if (fill > 0) ctx.fill(barLeft, barY, barLeft + fill, barY + 6, won ? MILESTONE_GOLD : active ? AQUA : COMPLETE);
        }
        ctx.drawText(font, prog, progLeft, btn.top() + 3, CARD_TEXT, false);

        boolean hov = pointerInView && btn.contains(mouseX, mouseY);
        String btnTxt;
        int btnFill;
        int btnInk;
        boolean plated = false;
        if (won) {
            btnTxt = translate("circuit_btn_won");
            btnFill = COMPLETE_BACKGROUND;
            btnInk = COMPLETE;
        } else if (view.weekWon()) {
            btnTxt = translate("circuit_btn_closed");
            btnFill = INACTIVE;
            btnInk = CARD_MUTED;
        } else if (active) {
            btnTxt = translate("circuit_btn_restart");
            btnFill = hov ? TAB_HOVER : HEADER;
            btnInk = WHITE;
            plated = true;
        } else if (confirming) {
            btnTxt = translate("circuit_btn_confirm_switch");
            btnFill = hov ? CLAIM_HOVER : MILESTONE_GOLD_BACKGROUND;
            btnInk = hov ? WHITE : GOLD_INK;
            plated = true;
        } else if (unlocked) {
            boolean anyActive = view.activeFinale() != null && !view.activeFinale().isEmpty();
            btnTxt = translate(anyActive ? "circuit_btn_switch" : "circuit_btn_choose");
            btnFill = hov ? CLAIM_HOVER : CLAIM_BUTTON;
            btnInk = WHITE;
            plated = true;
        } else {
            btnTxt = translate("locked");
            btnFill = INACTIVE;
            btnInk = CARD_MUTED;
        }
        if (plated) {
            plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), confirming ? MILESTONE_GOLD : OUTLINE, btnFill);
        } else {
            stepFill(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), btnFill);
        }
        String cap = trim(font, btnTxt, btn.width() - 6);
        ctx.drawText(font, cap, btn.left() + (btn.width() - font.getWidth(cap)) / 2, btn.top() + 3, btnInk, false);
    }

    private Rect finaleActionButton(Rect card) {
        int btnW = Math.min(92, Math.max(66, card.width() / 4));
        return new Rect(card.right() - 7 - btnW, card.bottom() - 18, card.right() - 7, card.bottom() - 4);
    }

    private String finaleStatusDetail(MasterCircuit.View view, FinaleView f) {
        if (f.id().equals(pendingSwitchFinale)) {
            return translate("circuit_switch_confirm_note");
        }
        if (!f.active()) return "";
        return switch (f.id()) {
            case MasterCircuit.FINALE_CAPTURE -> f.detailA().isEmpty()
                ? translate("circuit_capture_step0")
                : Text.translatable(UI + "circuit_capture_step1", localizeBiome(f.detailA()),
                    TrainerJournalView.localizeSpecies(f.detailB())).getString();
            case MasterCircuit.FINALE_EXPLORE -> f.detailA().isEmpty()
                ? translate(view.singleBiomeMode() ? "circuit_explore_single_step0" : "circuit_explore_step0")
                : Text.translatable(UI + (view.singleBiomeMode() ? "circuit_explore_single_step1" : "circuit_explore_step1"),
                    TrainerJournalView.localizeSpecies(f.detailA()), f.stage(), f.maxStages(),
                    localizeBiome(f.detailB())).getString();
            case MasterCircuit.FINALE_BATTLE -> f.stage() == 0
                ? Text.translatable(UI + "circuit_battle_step0", view.minOpponentLevel()).getString()
                : Text.translatable(UI + "circuit_battle_step1",
                    TrainerJournalView.localizeSpecies(f.detailA()), view.minOpponentLevel()).getString();
            case MasterCircuit.FINALE_MIXED -> switch (f.stage()) {
                case 0 -> translate("circuit_mixed_step0");
                case 1 -> Text.translatable(UI + "circuit_mixed_step1",
                    TrainerJournalView.localizeSpecies(f.detailA())).getString();
                default -> Text.translatable(UI + "circuit_mixed_step2",
                    TrainerJournalView.localizeSpecies(f.detailA()), view.minOpponentLevel()).getString();
            };
            default -> "";
        };
    }

    private static String bannerTitle(MasterCircuit.View view) {
        String tpl = translate("circuit_template_" + view.templateId());
        String base = Text.translatable(UI + "circuit_banner_title", tpl).getString();
        if (view.singleBiomeMode()) base = base + " · " + translate("circuit_single_biome_tag");
        return base;
    }

    private static String bannerMeta(MasterCircuit.View view) {
        String tiles = view.completedTiles() + "/9";
        return view.allNineComplete() ? "★ " + tiles : tiles;
    }

    static String tileShortLabel(TileView tile) {
        return Text.translatable(UI + "circuit_tile_short_" + tile.kind(), tile.target()).getString();
    }

    static String tileDescription(TileView tile) {
        return Text.translatable(UI + "circuit_tile_desc_" + tile.kind(), tile.target()).getString();
    }

    static String lineName(int lineIndex) {
        int safe = Math.clamp(lineIndex, 0, MasterCircuit.LINES.length - 1);
        return translate("circuit_line_" + safe);
    }

    static String finaleDescription(String finaleId, boolean singleBiome) {
        if (MasterCircuit.FINALE_EXPLORE.equals(finaleId) && singleBiome) {
            return translate("circuit_finale_explore_single_desc");
        }
        return translate("circuit_finale_" + finaleId + "_desc");
    }

    static String localizeFeedback(String key, String arg) {
        if (key == null || key.isBlank()) return "";
        String shownArg = arg == null ? "" : arg;
        if ("circuit_fb_capture_wrong_biome".equals(key)) {
            shownArg = localizeBiome(shownArg);
        }
        return shownArg.isEmpty()
            ? Text.translatable("message.cobbleverse_challenges." + key).getString()
            : Text.translatable("message.cobbleverse_challenges." + key, shownArg).getString();
    }

    static String localizeBiome(String biomeId) {
        if (biomeId == null || biomeId.isBlank()) return "";
        if (biomeId.contains(" -> ")) {
            String[] parts = biomeId.split(" -> ", 2);
            return localizeBiome(parts[0]) + " → " + localizeBiome(parts[1]);
        }
        String clean = biomeId.trim();
        int colon = clean.indexOf(':');
        String ns = colon > 0 ? clean.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? clean.substring(colon + 1) : clean;
        String fallback = TrainerJournalView.prettySpeciesName(path);
        return Text.translatableWithFallback("biome." + ns + "." + path, fallback).getString();
    }

    private static String trim(TextRenderer font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.getWidth(text) <= maxWidth) return text;
        String ellipsis = "…";
        int rem = maxWidth - font.getWidth(ellipsis);
        return rem > 0 ? font.trimToWidth(text, rem) + ellipsis : "";
    }

    private static void plate(DrawContext ctx, int left, int top, int right, int bottom, int edge, int fill) {
        stepFill(ctx, left, top, right, bottom, edge);
        stepFill(ctx, left + 1, top + 1, right - 1, bottom - 1, fill);
    }

    private static void stepFill(DrawContext ctx, int left, int top, int right, int bottom, int color) {
        ctx.fill(left + 1, top, right - 1, bottom, color);
        ctx.fill(left, top + 1, left + 1, bottom - 1, color);
        ctx.fill(right - 1, top + 1, right, bottom - 1, color);
    }
}

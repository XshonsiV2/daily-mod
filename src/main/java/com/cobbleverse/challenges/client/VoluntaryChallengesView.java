package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.UI;
import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.VoluntaryChallenges;
import com.cobbleverse.challenges.VoluntaryChallenges.EntryView;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.text.NumberFormat;
import java.util.List;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Renders the Voluntary Challenges ("Retos Voluntarios") sub-tab inside the Weekly section.
 * Uses Daily Quest's classic palette, supports GUI scales 2/3/4, and delegates all validation to the server.
 */
final class VoluntaryChallengesView {
    private static final int BANNER_SINGLE_H = 22;
    private static final int BANNER_DOUBLE_H = 32;
    private static final int CARD_GAP = 4;
    private static final int FOOTER_GAP = 4;
    private static final int TYPE_ROW_H = 16;

    private int selectedTypeIndex = 1; // Default to "fire" for quick visual clarity.

    String selectedMonotype() {
        return VoluntaryChallenges.ELEMENTAL_TYPES.get(
            Math.floorMod(selectedTypeIndex, VoluntaryChallenges.ELEMENTAL_TYPES.size()));
    }

    void cycleType(int delta) {
        int size = VoluntaryChallenges.ELEMENTAL_TYPES.size();
        selectedTypeIndex = Math.floorMod(selectedTypeIndex + delta, size);
    }

    record CardBounds(Rect card, Rect actionBtn, Rect typePrevBtn, Rect typeNextBtn) {}

    private int bannerHeight(TextRenderer font, int width, String leftText, String rightText) {
        return font.getWidth(leftText) + font.getWidth(rightText) + 24 > Math.max(120, width)
            ? BANNER_DOUBLE_H : BANNER_SINGLE_H;
    }

    private int cardHeight(TextRenderer font, int width, EntryView entry) {
        int textW = Math.max(80, width - 44);
        String desc = ruleText(entry);
        int descLines = Math.min(2, Math.max(1, font.wrapLines(Text.literal(desc), textW).size()));
        boolean isMono = VoluntaryChallenges.MONOTYPE.equals(entry.id());
        return 19 + descLines * 10 + (isMono ? TYPE_ROW_H + 3 : 0) + 20;
    }

    int contentHeight(TextRenderer font, int width, VoluntaryChallenges.View view) {
        if (view == null || !view.enabled() || view.entries() == null || view.entries().isEmpty()) {
            return 28;
        }
        int safeW = Math.max(120, width);
        String left = bannerLeft(view);
        String right = translate("voluntary_weekly_note");
        int h = bannerHeight(font, safeW, left, right) + 4;
        for (EntryView e : view.entries()) {
            h += cardHeight(font, safeW, e) + CARD_GAP;
        }
        int footerLines = font.wrapLines(Text.literal(translate("voluntary_rules_footer")), Math.max(80, safeW - 14)).size();
        h += FOOTER_GAP + 10 + Math.max(1, footerLines) * 10;
        return h;
    }

    void render(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, NumberFormat moneyFormat,
                VoluntaryChallenges.View view, Rect viewport, int scroll, int mouseX, int mouseY) {
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        if (view == null || !view.enabled() || view.entries() == null || view.entries().isEmpty()) {
            plate(ctx, viewport.left(), viewport.top(), viewport.right(), Math.min(viewport.bottom(), viewport.top() + 24), OUTLINE, HEADER);
            String msg = translate(view == null ? "voluntary_loading" : "voluntary_disabled");
            ctx.drawText(font, trim(font, msg, viewport.width() - 14), viewport.left() + 7, viewport.top() + 8, DISPLAY_MUTED, false);
            return;
        }

        int left = viewport.left();
        int right = viewport.right();
        int width = viewport.width();
        int y = viewport.top() - scroll;
        boolean pointerInView = viewport.contains(mouseX, mouseY);

        ctx.enableScissor(viewport.left(), viewport.top(), viewport.right(), viewport.bottom());

        // 1. Status banner
        String leftLabel = bannerLeft(view);
        String rightLabel = translate("voluntary_weekly_note");
        int bh = bannerHeight(font, width, leftLabel, rightLabel);
        plate(ctx, left, y, right, y + bh, OUTLINE, HEADER);
        ctx.fill(left + 2, y + bh - 2, right - 2, y + bh - 1, HEADER_LINE);
        if (bh == BANNER_DOUBLE_H) {
            ctx.drawText(font, trim(font, leftLabel, width - 16), left + 8, y + 6, AQUA, false);
            ctx.drawText(font, trim(font, rightLabel, width - 16), left + 8, y + 18, DISPLAY_MUTED, false);
        } else {
            ctx.drawText(font, leftLabel, left + 8, y + 7, AQUA, false);
            int rw = font.getWidth(rightLabel);
            ctx.drawText(font, rightLabel, right - 8 - rw, y + 7, DISPLAY_MUTED, false);
        }
        y += bh + 4;

        // 2. Voluntary challenge cards
        boolean anyActive = view.activeId() != null && !view.activeId().isEmpty();
        for (EntryView entry : view.entries()) {
            int ch = cardHeight(font, width, entry);
            CardBounds b = cardBounds(left, y, right, ch, entry);
            if (b.card().bottom() > viewport.top() && b.card().top() < viewport.bottom()) {
                drawCard(ctx, font, textures, moneyFormat, entry, b, anyActive, pointerInView, mouseX, mouseY);
            }
            y += ch + CARD_GAP;
        }

        // 3. Global anti-cheat rules footer
        y += FOOTER_GAP;
        List<OrderedText> footerLines = font.wrapLines(Text.literal(translate("voluntary_rules_footer")), Math.max(80, width - 14));
        int footerH = 10 + Math.max(1, footerLines.size()) * 10;
        if (y + footerH > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + footerH, OUTLINE, HEADER);
            int fy = y + 6;
            for (OrderedText line : footerLines) {
                ctx.drawText(font, line, left + 7, fy, DISPLAY_MUTED, false);
                fy += 10;
            }
        }

        ctx.disableScissor();
    }

    boolean mouseClicked(double mouseX, double mouseY, TextRenderer font, VoluntaryChallenges.View view,
                         Rect viewport, int scroll) {
        if (view == null || !view.enabled() || view.entries() == null || !viewport.contains(mouseX, mouseY)) {
            return false;
        }
        int left = viewport.left();
        int right = viewport.right();
        int width = viewport.width();
        String leftLabel = bannerLeft(view);
        String rightLabel = translate("voluntary_weekly_note");
        int y = viewport.top() - scroll + bannerHeight(font, width, leftLabel, rightLabel) + 4;
        boolean anyActive = view.activeId() != null && !view.activeId().isEmpty();

        for (EntryView entry : view.entries()) {
            int ch = cardHeight(font, width, entry);
            CardBounds b = cardBounds(left, y, right, ch, entry);
            if (b.typePrevBtn() != null && !entry.active() && !entry.claimedThisWeek()
                && b.typePrevBtn().contains(mouseX, mouseY)) {
                cycleType(-1);
                return true;
            }
            if (b.typeNextBtn() != null && !entry.active() && !entry.claimedThisWeek()
                && b.typeNextBtn().contains(mouseX, mouseY)) {
                cycleType(1);
                return true;
            }
            if (b.actionBtn().contains(mouseX, mouseY)) {
                if (entry.pendingPayout() || (entry.active() && entry.completed() && !entry.claimedThisWeek())) {
                    ClientChallengeState.requestVoluntaryClaim(entry.id());
                    return true;
                }
                if (entry.active() && !entry.completed()) {
                    ClientChallengeState.requestVoluntaryAbandon();
                    return true;
                }
                if (!entry.active() && !anyActive && !entry.claimedThisWeek()) {
                    String type = VoluntaryChallenges.MONOTYPE.equals(entry.id()) ? selectedMonotype() : "";
                    ClientChallengeState.requestVoluntaryStart(entry.id(), type);
                    return true;
                }
                return false;
            }
            y += ch + CARD_GAP;
        }
        return false;
    }

    private CardBounds cardBounds(int left, int top, int right, int height, EntryView entry) {
        Rect card = new Rect(left, top, right, top + height);
        int btnW = Math.min(86, Math.max(66, (right - left) / 4));
        Rect action = new Rect(right - 7 - btnW, top + height - 18, right - 7, top + height - 4);
        Rect prev = null;
        Rect next = null;
        if (VoluntaryChallenges.MONOTYPE.equals(entry.id())) {
            int rowY = top + height - 18 - TYPE_ROW_H - 3;
            int pickerLeft = left + 34;
            int pickerRight = Math.min(right - 7, pickerLeft + 150);
            prev = new Rect(pickerLeft, rowY, pickerLeft + 16, rowY + 14);
            next = new Rect(pickerRight - 16, rowY, pickerRight, rowY + 14);
        }
        return new CardBounds(card, action, prev, next);
    }

    private void drawCard(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, NumberFormat moneyFormat,
                          EntryView entry, CardBounds b, boolean anyActive, boolean pointerInView, int mouseX, int mouseY) {
        Rect r = b.card();
        boolean ready = entry.active() && entry.completed() && !entry.claimedThisWeek();
        boolean claimed = entry.claimedThisWeek();
        boolean pending = entry.pendingPayout();
        boolean active = entry.active();

        int border = ready || pending ? MILESTONE_GOLD : active ? AQUA : OUTLINE;
        int bg = ready || pending ? MILESTONE_GOLD_BACKGROUND : claimed ? COMPLETE_BACKGROUND : CARD;
        int accent = ready || pending ? MILESTONE_GOLD : claimed ? COMPLETE : active ? AQUA : CARD_EDGE;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), border, bg);
        ctx.fill(r.left() + 4, r.top() + 1, r.right() - 3, r.top() + 2, HIGHLIGHT);
        ctx.fill(r.left() + 1, r.top() + 4, r.left() + 3, r.bottom() - 4, accent);

        // Left icon box
        plate(ctx, r.left() + 7, r.top() + 7, r.left() + 29, r.top() + 29, active ? AQUA : CARD_EDGE, HEADER);
        Icon icon = switch (entry.id()) {
            case VoluntaryChallenges.CLASSIC_HUNTER -> Icon.CAPTURE;
            case VoluntaryChallenges.CLEAN_VICTORY -> Icon.BATTLE;
            default -> Icon.DEFEAT;
        };
        textures.drawIcon(ctx, icon, r.left() + 10, r.top() + 10, !claimed);

        int textLeft = r.left() + 34;
        int textRight = r.right() - 7;
        String rewardText = Text.translatable(UI + "reward_currency", moneyFormat.format(entry.rewardDollars())).getString();
        int rewardW = font.getWidth(rewardText);
        int badgeLeft = textRight - rewardW - 8;
        stepFill(ctx, badgeLeft, r.top() + 5, textRight, r.top() + 16, active ? TAB_SELECTED : HEADER);
        ctx.drawText(font, rewardText, badgeLeft + 4, r.top() + 7, ready || pending ? MILESTONE_GOLD_BACKGROUND : AQUA, false);

        String title = translate("voluntary_" + entry.id() + "_title");
        if (active && !claimed) title = "▸ " + title;
        int maxTitleW = Math.max(24, badgeLeft - 6 - textLeft);
        ctx.drawText(font, trim(font, title, maxTitleW), textLeft, r.top() + 7, ready ? GOLD_INK : CARD_TEXT, false);

        // Rule description (up to 2 lines)
        int descW = Math.max(80, textRight - textLeft);
        List<OrderedText> lines = font.wrapLines(Text.literal(ruleText(entry)), descW);
        int dy = r.top() + 19;
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            ctx.drawText(font, lines.get(i), textLeft, dy, CARD_MUTED, false);
            dy += 10;
        }

        // Monotipo type picker / chosen type indicator
        if (VoluntaryChallenges.MONOTYPE.equals(entry.id()) && b.typePrevBtn() != null && b.typeNextBtn() != null) {
            Rect prev = b.typePrevBtn();
            Rect next = b.typeNextBtn();
            String shownType = entry.active() && !entry.selectedType().isEmpty()
                ? entry.selectedType() : selectedMonotype();
            String typeName = localizeType(shownType);
            if (!entry.active() && !claimed) {
                boolean pHov = pointerInView && prev.contains(mouseX, mouseY);
                boolean nHov = pointerInView && next.contains(mouseX, mouseY);
                plate(ctx, prev.left(), prev.top(), prev.right(), prev.bottom(), OUTLINE, pHov ? CLAIM_HOVER : HEADER);
                ctx.drawText(font, "‹", prev.left() + 6, prev.top() + 3, WHITE, false);
                plate(ctx, next.left(), next.top(), next.right(), next.bottom(), OUTLINE, nHov ? CLAIM_HOVER : HEADER);
                ctx.drawText(font, "›", next.left() + 6, next.top() + 3, WHITE, false);
                Rect mid = new Rect(prev.right() + 2, prev.top(), next.left() - 2, prev.bottom());
                stepFill(ctx, mid.left(), mid.top(), mid.right(), mid.bottom(), HEADER);
                String lbl = Text.translatable(UI + "voluntary_type_label", typeName).getString();
                String trimmed = trim(font, lbl, mid.width() - 6);
                ctx.drawText(font, trimmed, mid.left() + (mid.width() - font.getWidth(trimmed)) / 2, mid.top() + 3, AQUA, false);
            } else if (!entry.selectedType().isEmpty()) {
                String lbl = Text.translatable(UI + "voluntary_type_locked", typeName).getString();
                ctx.drawText(font, trim(font, lbl, descW), textLeft, prev.top() + 3, GOLD_INK, false);
            }
        }

        // Bottom progress bar + action button
        Rect btn = b.actionBtn();
        int barLeft = r.left() + 8;
        int shownProgress = claimed ? entry.target() : entry.progress();
        String progText = shownProgress + "/" + entry.target();
        int progW = font.getWidth(progText);
        int progLeft = btn.left() - progW - 6;
        int barRight = progLeft - 5;
        int barY = btn.top() + 4;
        if (barRight > barLeft) {
            int fill = (int) ((long) (barRight - barLeft) * shownProgress / Math.max(1, entry.target()));
            ctx.fill(barLeft, barY, barRight, barY + 6, TRACK);
            if (fill > 0) {
                ctx.fill(barLeft, barY, barLeft + fill, barY + 6, claimed ? COMPLETE : ready ? MILESTONE_GOLD : AQUA);
            }
        }
        ctx.drawText(font, progText, progLeft, btn.top() + 3, CARD_TEXT, false);

        boolean btnHover = pointerInView && btn.contains(mouseX, mouseY);
        String btnLabel;
        int btnFill;
        int btnInk;
        boolean plated = false;
        if (pending) {
            btnLabel = translate("payout_pending");
            btnFill = btnHover ? CLAIM_HOVER : MILESTONE_GOLD_BACKGROUND;
            btnInk = btnHover ? WHITE : GOLD_INK;
            plated = true;
        } else if (claimed) {
            btnLabel = translate("claimed");
            btnFill = COMPLETE_BACKGROUND;
            btnInk = COMPLETE;
        } else if (ready) {
            btnLabel = translate("claim");
            btnFill = btnHover ? CLAIM_HOVER : CLAIM_BUTTON;
            btnInk = WHITE;
            plated = true;
        } else if (active) {
            btnLabel = translate("voluntary_abandon");
            btnFill = btnHover ? TAB_HOVER : HEADER;
            btnInk = WHITE;
            plated = true;
        } else if (anyActive) {
            btnLabel = translate("voluntary_other_active");
            btnFill = INACTIVE;
            btnInk = CARD_MUTED;
        } else {
            btnLabel = translate("voluntary_activate");
            btnFill = btnHover ? CLAIM_HOVER : CLAIM_BUTTON;
            btnInk = WHITE;
            plated = true;
        }
        if (plated) {
            plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), ready || pending ? MILESTONE_GOLD : OUTLINE, btnFill);
        } else {
            stepFill(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), btnFill);
        }
        String cap = trim(font, btnLabel, btn.width() - 6);
        ctx.drawText(font, cap, btn.left() + (btn.width() - font.getWidth(cap)) / 2, btn.top() + 3, btnInk, false);
    }

    private static String bannerLeft(VoluntaryChallenges.View view) {
        if (view.activeId() == null || view.activeId().isEmpty()) {
            return translate("voluntary_none_active");
        }
        String title = translate("voluntary_" + view.activeId() + "_title");
        if (VoluntaryChallenges.MONOTYPE.equals(view.activeId()) && view.activeType() != null && !view.activeType().isEmpty()) {
            title = title + " (" + localizeType(view.activeType()) + ")";
        }
        return Text.translatable(UI + "voluntary_active_banner", title).getString();
    }

    private static String ruleText(EntryView e) {
        return switch (e.id()) {
            case VoluntaryChallenges.CLASSIC_HUNTER ->
                Text.translatable(UI + "voluntary_classic_hunter_rule", e.target(), e.minLevel()).getString();
            case VoluntaryChallenges.CLEAN_VICTORY ->
                Text.translatable(UI + "voluntary_clean_victory_rule", e.target()).getString();
            case VoluntaryChallenges.MONOTYPE ->
                Text.translatable(UI + "voluntary_monotype_rule", e.target(), e.minPartySize()).getString();
            default -> "";
        };
    }

    static String localizeType(String type) {
        if (type == null || type.isBlank()) return "";
        String fallback = Character.toUpperCase(type.charAt(0)) + type.substring(1);
        return Text.translatableWithFallback(UI + "type." + type, fallback).getString();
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

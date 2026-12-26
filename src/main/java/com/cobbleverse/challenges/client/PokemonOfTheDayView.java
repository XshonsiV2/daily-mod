package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.UI;
import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.PokemonOfTheDay;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Renders the "Pokémon of the Day" (Pokémon del Día) sub-tab inside the Daily section.
 * Displays today's naturally spawning species, real biome & time hints, IV medal tiers
 * (base / Silver 110+ / Gold 135+ with difference-only upgrades), and daily streak bonus.
 */
final class PokemonOfTheDayView {
    private static final int HERO_H = 60;
    private static final int HINT_H = 38;
    private static final int REWARD_H = 58;
    private static final int STREAK_H = 36;
    private static final int GAP = 4;

    private PokemonOfTheDayView() {}

    static int contentHeight(TextRenderer font, int width, PokemonOfTheDay.View potd) {
        if (potd == null || !potd.enabled() || potd.species() == null || potd.species().isBlank()) {
            return 28;
        }
        int safeW = Math.max(120, width);
        int noteLines = Math.max(1, font.wrapLines(Text.literal(translate("potd_rules_note")), Math.max(80, safeW - 14)).size());
        return HERO_H + GAP + HINT_H + GAP + REWARD_H + GAP + STREAK_H + GAP + 10 + noteLines * 10;
    }

    static void render(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                       NumberFormat moneyFormat, PokemonOfTheDay.View potd, Rect viewport, int scroll, float delta) {
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        if (potd == null || !potd.enabled() || potd.species() == null || potd.species().isBlank()) {
            plate(ctx, viewport.left(), viewport.top(), viewport.right(), Math.min(viewport.bottom(), viewport.top() + 24), OUTLINE, HEADER);
            String msg = translate(potd == null ? "potd_loading"
                : !potd.enabled() ? "potd_disabled" : "potd_unavailable");
            ctx.drawText(font, trim(font, msg, viewport.width() - 14), viewport.left() + 7, viewport.top() + 8, DISPLAY_MUTED, false);
            return;
        }

        int left = viewport.left();
        int right = viewport.right();
        int width = viewport.width();
        int y = viewport.top() - scroll;

        ctx.enableScissor(viewport.left(), viewport.top(), viewport.right(), viewport.bottom());

        // 1. Hero species card
        boolean caught = potd.caughtToday();
        boolean gold = PokemonOfTheDay.MEDAL_GOLD.equals(potd.bestMedal());
        boolean silver = PokemonOfTheDay.MEDAL_SILVER.equals(potd.bestMedal());
        int heroBorder = gold ? MILESTONE_GOLD : caught ? COMPLETE : AQUA;
        int heroBg = gold ? MILESTONE_GOLD_BACKGROUND : caught ? COMPLETE_BACKGROUND : CARD;
        if (y + HERO_H > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + HERO_H, heroBorder, heroBg);
            ctx.fill(left + 4, y + 1, right - 3, y + 2, HIGHLIGHT);
            ctx.fill(left + 1, y + 4, left + 3, y + HERO_H - 4, heroBorder);

            int box = 48;
            int bx = left + 7;
            int by = y + 6;
            plate(ctx, bx, by, bx + box, by + box, gold ? MILESTONE_GOLD : CARD_EDGE, HEADER);
            boolean drew = atlasIcons != null && atlasIcons.drawSpeciesPortrait(ctx, potd.species(), false, bx + 2, by + 2, box - 4, delta);
            if (!drew) {
                textures.drawIcon(ctx, Icon.CAPTURE, bx + (box - 16) / 2, by + (box - 16) / 2, true);
            }

            int tx = bx + box + 8;
            int tr = right - 8;
            String statusBadge = potd.pendingPayout() ? translate("payout_pending")
                : caught ? translate("potd_caught_badge") : translate("potd_uncaught_badge");
            int badgeW = font.getWidth(statusBadge) + 8;
            int badgeFill = potd.pendingPayout() ? MILESTONE_GOLD_BACKGROUND : caught ? COMPLETE : HEADER;
            int badgeInk = potd.pendingPayout() ? GOLD_INK : caught ? WHITE : AQUA;
            stepFill(ctx, tr - badgeW, y + 6, tr, y + 17, badgeFill);
            ctx.drawText(font, statusBadge, tr - badgeW + 4, y + 8, badgeInk, false);

            String speciesName = TrainerJournalView.localizeSpecies(potd.species());
            ctx.drawText(font, trim(font, translate("potd_heading"), Math.max(24, tr - badgeW - 6 - tx)),
                tx, y + 7, CARD_MUTED, false);
            Text boldName = Text.literal(speciesName).formatted(Formatting.BOLD);
            ctx.drawText(font, trim(font, boldName.getString(), Math.max(24, tr - tx)),
                tx, y + 19, gold ? GOLD_INK : CARD_TEXT, false);

            if (caught) {
                String medalLabel = localizeMedal(potd.bestMedal());
                String bestLine = Text.translatable(UI + "potd_best_today", potd.bestIvSum(), medalLabel).getString();
                ctx.drawText(font, trim(font, bestLine, Math.max(24, tr - tx)), tx, y + 33,
                    gold ? GOLD_INK : silver ? AQUA : COMPLETE, false);
                String nextHint = gold ? translate("potd_max_medal_reached")
                    : Text.translatable(UI + "potd_upgrade_hint",
                        silver ? potd.goldThreshold() : potd.silverThreshold(),
                        moneyFormat.format(silver ? (potd.goldBonus() - potd.silverBonus()) : potd.silverBonus())).getString();
                ctx.drawText(font, trim(font, nextHint, Math.max(24, tr - tx)), tx, y + 45, CARD_MUTED, false);
            } else {
                String baseLine = Text.translatable(UI + "potd_base_cta", moneyFormat.format(potd.baseReward())).getString();
                ctx.drawText(font, trim(font, baseLine, Math.max(24, tr - tx)), tx, y + 34, CARD_TEXT, false);
                String cycleLine = Text.translatable(UI + "potd_cycle_label", potd.cycle()).getString();
                ctx.drawText(font, trim(font, cycleLine, Math.max(24, tr - tx)), tx, y + 46, CARD_MUTED, false);
            }
        }
        y += HERO_H + GAP;

        // 2. Real spawn hint card (Biome + Time of day)
        if (y + HINT_H > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + HINT_H, OUTLINE, HEADER);
            ctx.fill(left + 1, y + 4, left + 3, y + HINT_H - 4, AQUA);
            String biomesStr = formatBiomes(potd.biomeHints());
            String timeStr = localizeTimeHint(potd.timeHint());
            String biomeLine = Text.translatable(UI + "potd_hint_biome", biomesStr).getString();
            String timeLine = Text.translatable(UI + "potd_hint_time", timeStr).getString();
            ctx.drawText(font, translate("potd_hints_title"), left + 8, y + 5, AQUA, false);
            ctx.drawText(font, trim(font, biomeLine, width - 16), left + 8, y + 16, WHITE, false);
            ctx.drawText(font, trim(font, timeLine, width - 16), left + 8, y + 26, DISPLAY_MUTED, false);
        }
        y += HINT_H + GAP;

        // 3. IV Medals & Reward breakdown card
        if (y + REWARD_H > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + REWARD_H, OUTLINE, CARD);
            ctx.fill(left + 4, y + 1, right - 3, y + 2, HIGHLIGHT);
            ctx.fill(left + 1, y + 4, left + 3, y + REWARD_H - 4, MILESTONE_GOLD);
            ctx.drawText(font, trim(font, translate("potd_medals_title"), width - 16), left + 8, y + 6, CARD_TEXT, false);

            int colW = (width - 22) / 3;
            int my = y + 18;
            drawTierBox(ctx, font, left + 7, my, left + 7 + colW, my + 24,
                translate("potd_tier_base"),
                "+" + moneyFormat.format(potd.baseReward()) + " CD",
                caught, false);
            drawTierBox(ctx, font, left + 10 + colW, my, left + 10 + colW * 2, my + 24,
                Text.translatable(UI + "potd_tier_silver", potd.silverThreshold()).getString(),
                "+" + moneyFormat.format(potd.silverBonus()) + " CD",
                silver || gold, false);
            drawTierBox(ctx, font, left + 13 + colW * 2, my, right - 7, my + 24,
                Text.translatable(UI + "potd_tier_gold", potd.goldThreshold()).getString(),
                "+" + moneyFormat.format(potd.goldBonus()) + " CD",
                gold, true);

            ctx.drawText(font, trim(font, translate("potd_diff_note"), width - 16), left + 8, y + 46, CARD_MUTED, false);
        }
        y += REWARD_H + GAP;

        // 4. Daily streak card
        if (y + STREAK_H > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + STREAK_H, OUTLINE, HEADER);
            ctx.fill(left + 1, y + 4, left + 3, y + STREAK_H - 4, COMPLETE);
            String streakTitle = Text.translatable(UI + "potd_streak_line", potd.streak(), potd.bestStreak()).getString();
            int effectiveStreak = potd.caughtToday() ? potd.streak() : potd.streak() + 1;
            int nextBonus = (int) Math.min(potd.maxStreakBonus(), (long) Math.max(0, effectiveStreak - 1) * potd.streakBonusPerDay());
            String bonusLine = Text.translatable(UI + "potd_streak_bonus_line",
                moneyFormat.format(potd.streakBonusPerDay()),
                moneyFormat.format(potd.maxStreakBonus()),
                moneyFormat.format(nextBonus)).getString();
            ctx.drawText(font, trim(font, streakTitle, width - 16), left + 8, y + 7, AQUA, false);
            ctx.drawText(font, trim(font, bonusLine, width - 16), left + 8, y + 20, WHITE, false);
        }
        y += STREAK_H + GAP;

        // 5. Captures-only & Journal footer note
        List<OrderedText> noteLines = font.wrapLines(Text.literal(translate("potd_rules_note")), Math.max(80, width - 14));
        int noteH = 10 + Math.max(1, noteLines.size()) * 10;
        if (y + noteH > viewport.top() && y < viewport.bottom()) {
            plate(ctx, left, y, right, y + noteH, OUTLINE, HEADER);
            int fy = y + 6;
            for (OrderedText line : noteLines) {
                ctx.drawText(font, line, left + 7, fy, DISPLAY_MUTED, false);
                fy += 10;
            }
        }

        ctx.disableScissor();
    }

    private static void drawTierBox(DrawContext ctx, TextRenderer font, int left, int top, int right, int bottom,
                                    String label, String amount, boolean earned, boolean goldStyle) {
        int border = earned ? (goldStyle ? MILESTONE_GOLD : COMPLETE) : CARD_EDGE;
        int fill = earned ? (goldStyle ? MILESTONE_GOLD_BACKGROUND : COMPLETE_BACKGROUND) : HEADER;
        int ink = earned ? (goldStyle ? GOLD_INK : COMPLETE) : WHITE;
        int amtInk = earned ? (goldStyle ? GOLD_INK : COMPLETE) : AQUA;
        plate(ctx, left, top, right, bottom, border, fill);
        int w = Math.max(10, right - left - 6);
        String t1 = trim(font, label, w);
        String t2 = trim(font, amount, w);
        ctx.drawText(font, t1, left + (right - left - font.getWidth(t1)) / 2, top + 3, ink, false);
        ctx.drawText(font, t2, left + (right - left - font.getWidth(t2)) / 2, top + 13, amtInk, false);
    }

    static String localizeMedal(String medal) {
        if (PokemonOfTheDay.MEDAL_GOLD.equals(medal)) return translate("potd_medal_gold");
        if (PokemonOfTheDay.MEDAL_SILVER.equals(medal)) return translate("potd_medal_silver");
        return translate("potd_medal_none");
    }

    static String localizeTimeHint(String timeKey) {
        String key = (timeKey == null || timeKey.isBlank()) ? "any" : timeKey.toLowerCase(Locale.ROOT);
        return Text.translatableWithFallback(UI + "potd_time." + key, prettySlug(key)).getString();
    }

    static String formatBiomes(List<String> rawHints) {
        if (rawHints == null || rawHints.isEmpty()) return translate("potd_biome.is_overworld");
        List<String> names = new ArrayList<>();
        for (String raw : rawHints) {
            if (raw == null || raw.isBlank()) continue;
            names.add(localizeBiome(raw));
        }
        return names.isEmpty() ? translate("potd_biome.is_overworld") : String.join(", ", names);
    }

    static String localizeBiome(String raw) {
        String cleaned = raw.startsWith("#") ? raw.substring(1) : raw;
        int colon = cleaned.indexOf(':');
        String ns = colon > 0 ? cleaned.substring(0, colon) : "minecraft";
        String path = colon >= 0 ? cleaned.substring(colon + 1) : cleaned;
        String fallback = prettySlug(path.startsWith("is_") ? path.substring(3) : path);
        // Check our curated biome translations first, then vanilla biome lang key, then human-readable slug.
        String customKey = UI + "potd_biome." + path;
        String custom = Text.translatableWithFallback(customKey, "").getString();
        if (!custom.isEmpty()) return custom;
        if (!raw.startsWith("#")) {
            return Text.translatableWithFallback("biome." + ns + "." + path, fallback).getString();
        }
        return fallback;
    }

    private static String prettySlug(String slug) {
        if (slug == null || slug.isBlank()) return "";
        String[] parts = slug.replace('-', '_').split("_+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) sb.append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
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

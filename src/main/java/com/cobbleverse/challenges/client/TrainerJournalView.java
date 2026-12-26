package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.UI;
import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.MasterCircuit;
import com.cobbleverse.challenges.MasterCircuit.Postcard;
import com.cobbleverse.challenges.TrainerJournal;
import com.cobbleverse.challenges.TrainerJournal.CaptureRecord;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * Renders the Trainer Journal sub-tab inside the Trainer section using Daily Quest's classic palette.
 * Never fabricates past dates: missing records display a localized "No record" label and the banner
 * clearly shows when tracking started.
 */
final class TrainerJournalView {
    private static final int BANNER_SINGLE_HEIGHT = 22;
    private static final int BANNER_DOUBLE_HEIGHT = 32;
    private static final int STAT_HEIGHT = 24;
    private static final int STAT_GAP = 3;
    private static final int SECTION_GAP = 5;
    private static final int HEADING_HEIGHT = 11;
    private static final int MILESTONE_HEIGHT = 32;
    private static final int MILESTONE_GAP = 3;
    private static final List<String> ALBUM_FILTERS = List.of(
        "all", MasterCircuit.FINALE_CAPTURE, MasterCircuit.FINALE_EXPLORE,
        MasterCircuit.FINALE_BATTLE, MasterCircuit.FINALE_MIXED
    );

    private static String albumFilter = "all";

    static void resetAlbumFilter() {
        albumFilter = "all";
    }

    private TrainerJournalView() {}

    record LayoutMetrics(
        int bannerHeight,
        boolean bannerTwoLines,
        int statColumns,
        int statCardWidth,
        int statGridHeight,
        int headingY,
        int milestonesStartY,
        int totalHeight
    ) {}

    static LayoutMetrics measure(int width, int titleWidth, int trackingWidth) {
        int safeWidth = Math.max(120, width);
        boolean twoLines = titleWidth + trackingWidth + 24 > safeWidth;
        int bannerH = twoLines ? BANNER_DOUBLE_HEIGHT : BANNER_SINGLE_HEIGHT;
        int statCols = safeWidth >= 240 ? 2 : 1;
        int statRows = statCols == 2 ? 2 : 4;
        int statCardW = statCols == 2 ? (safeWidth - STAT_GAP) / 2 : safeWidth;
        int statGridH = statRows * STAT_HEIGHT + (statRows - 1) * STAT_GAP;
        int headingY = bannerH + 4 + statGridH + SECTION_GAP;
        int milestonesY = headingY + HEADING_HEIGHT + 3;
        int totalH = milestonesY + 3 * MILESTONE_HEIGHT + 2 * MILESTONE_GAP;
        return new LayoutMetrics(bannerH, twoLines, statCols, statCardW, statGridH, headingY, milestonesY, totalH);
    }

    static int contentHeight(TextRenderer font, int width, TrainerJournal.View journal) {
        return contentHeight(font, width, journal, null);
    }

    static int contentHeight(TextRenderer font, int width, TrainerJournal.View journal, MasterCircuit.View circuit) {
        if (journal == null) return 24;
        String heading = translate("trainer_journal_tab");
        String since = trackingLabel(journal.trackingSince());
        int base = measure(width, font.getWidth(heading), font.getWidth(since)).totalHeight();
        int potdCount = journal.recentDailyPokemon() == null ? 0 : Math.min(5, journal.recentDailyPokemon().size());
        int potdRows = Math.max(1, potdCount);
        int potdEnd = base + SECTION_GAP + HEADING_HEIGHT + 3 + 22 + 3 + potdRows * 22 + (potdRows - 1) * 2;
        if (circuit == null) return potdEnd;
        int albumH = SECTION_GAP + HEADING_HEIGHT + 3; // Album heading
        albumH += 26 + 4; // Ribbons & Circuit Master title bar
        albumH += 18 + 4; // Filter pills row
        List<Postcard> filtered = filterPostcards(circuit.postcards());
        if (filtered.isEmpty()) {
            albumH += 24;
        } else {
            albumH += 62 + 4; // Featured postcard showcase
            int listRows = Math.min(8, filtered.size());
            albumH += listRows * 24;
        }
        return potdEnd + albumH + 4;
    }

    static void render(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                       NumberFormat numberFormat, TrainerJournal.View journal, Rect view, int scroll) {
        render(ctx, font, textures, atlasIcons, numberFormat, journal, null, view, scroll, 0, 0, 0f);
    }

    static void render(DrawContext ctx, TextRenderer font, QuestScreenTextures textures, AtlasIcons atlasIcons,
                       NumberFormat numberFormat, TrainerJournal.View journal, MasterCircuit.View circuit,
                       Rect view, int scroll, int mouseX, int mouseY, float delta) {
        if (view.width() <= 0 || view.height() <= 0) return;
        if (journal == null) {
            plate(ctx, view.left(), view.top(), view.right(), Math.min(view.bottom(), view.top() + 24), OUTLINE, HEADER);
            String msg = trim(font, translate("journal_loading"), view.width() - 14);
            ctx.drawText(font, msg, view.left() + 7, view.top() + 8, DISPLAY_MUTED, false);
            return;
        }

        String title = translate("trainer_journal_tab");
        String since = trackingLabel(journal.trackingSince());
        LayoutMetrics m = measure(view.width(), font.getWidth(title), font.getWidth(since));
        int left = view.left();
        int right = view.right();
        int baseY = view.top() - scroll;

        ctx.enableScissor(view.left(), view.top(), view.right(), view.bottom());

        // 1. Header banner with tracking-since date
        plate(ctx, left, baseY, right, baseY + m.bannerHeight(), OUTLINE, HEADER);
        ctx.fill(left + 2, baseY + m.bannerHeight() - 2, right - 2, baseY + m.bannerHeight() - 1, HEADER_LINE);
        if (m.bannerTwoLines()) {
            ctx.drawText(font, trim(font, title, view.width() - 16), left + 8, baseY + 6, AQUA, false);
            ctx.drawText(font, trim(font, since, view.width() - 16), left + 8, baseY + 18, DISPLAY_MUTED, false);
        } else {
            ctx.drawText(font, title, left + 8, baseY + 7, AQUA, false);
            int sinceW = font.getWidth(since);
            ctx.drawText(font, since, right - 8 - sinceW, baseY + 7, DISPLAY_MUTED, false);
        }

        // 2. Totals grid (captures, shinies, completed missions, best streak)
        int gridTop = baseY + m.bannerHeight() + 4;
        String streakVal = journal.bestStreak() == 1
            ? Text.translatable(UI + "journal_streak_one_day", numberFormat.format(journal.bestStreak())).getString()
            : Text.translatable(UI + "journal_streak_days", numberFormat.format(journal.bestStreak())).getString();
        String[] labels = {
            translate("journal_total_captures"),
            translate("journal_total_shinies"),
            translate("journal_completed_missions"),
            translate("journal_best_streak")
        };
        String[] values = {
            numberFormat.format(journal.totalCaptures()),
            numberFormat.format(journal.totalShinies()),
            numberFormat.format(journal.completedMissions()),
            streakVal
        };
        int[] accents = { AQUA, MILESTONE_GOLD, COMPLETE, AQUA };
        int[] valueInks = { CARD_TEXT, GOLD_INK, COMPLETE, CARD_TEXT };

        for (int i = 0; i < 4; i++) {
            int col = i % m.statColumns();
            int row = i / m.statColumns();
            int cx = left + col * (m.statCardWidth() + STAT_GAP);
            int cx2 = (m.statColumns() == 2 && col == 1) ? right : cx + m.statCardWidth();
            int cy = gridTop + row * (STAT_HEIGHT + STAT_GAP);
            drawStatCard(ctx, font, cx, cy, cx2, cy + STAT_HEIGHT, labels[i], values[i], accents[i], valueInks[i]);
        }

        // 3. Milestones section heading + divider
        int headY = baseY + m.headingY();
        String sectionHeading = translate("journal_milestones_heading");
        ctx.drawText(font, sectionHeading, left + 2, headY + 1, WHITE, false);
        int ruleLeft = left + 2 + font.getWidth(sectionHeading) + 6;
        if (ruleLeft < right - 4) {
            ctx.fill(ruleLeft, headY + 5, right - 2, headY + 6, HEADER_LINE);
        }

        // 4. Three capture milestone cards
        int my = baseY + m.milestonesStartY();
        drawMilestoneCard(ctx, font, textures, atlasIcons, left, my, right, my + MILESTONE_HEIGHT,
            translate("journal_first_capture"), journal.firstCapture(), false, false);
        my += MILESTONE_HEIGHT + MILESTONE_GAP;
        drawMilestoneCard(ctx, font, textures, atlasIcons, left, my, right, my + MILESTONE_HEIGHT,
            translate("journal_first_shiny"), journal.firstShiny(), true, false);
        my += MILESTONE_HEIGHT + MILESTONE_GAP;
        drawMilestoneCard(ctx, font, textures, atlasIcons, left, my, right, my + MILESTONE_HEIGHT,
            translate("journal_first_legendary"), journal.firstLegendary(), false, true);

        // 5. Pokémon of the Day section
        int py = my + MILESTONE_HEIGHT + SECTION_GAP;
        String potdHeading = translate("journal_potd_heading");
        ctx.drawText(font, potdHeading, left + 2, py + 1, WHITE, false);
        int potdRuleLeft = left + 2 + font.getWidth(potdHeading) + 6;
        if (potdRuleLeft < right - 4) {
            ctx.fill(potdRuleLeft, py + 5, right - 2, py + 6, HEADER_LINE);
        }
        py += HEADING_HEIGHT + 3;
        plate(ctx, left, py, right, py + 22, OUTLINE, HEADER);
        String potdSummary = Text.translatable(UI + "journal_potd_summary",
            numberFormat.format(journal.dailyPokemonCaptures()),
            numberFormat.format(journal.bestDailyPokemonStreak())).getString();
        ctx.drawText(font, trim(font, potdSummary, right - left - 16), left + 8, py + 7, AQUA, false);
        py += 25;

        var records = journal.recentDailyPokemon();
        if (records == null || records.isEmpty()) {
            plate(ctx, left, py, right, py + 22, OUTLINE, NEUTRAL);
            ctx.drawText(font, trim(font, translate("journal_no_record"), right - left - 16), left + 8, py + 7, CARD_MUTED, false);
        } else {
            int limit = Math.min(5, records.size());
            for (int i = 0; i < limit; i++) {
                var rec = records.get(i);
                boolean gold = com.cobbleverse.challenges.PokemonOfTheDay.MEDAL_GOLD.equals(rec.medal());
                boolean silver = com.cobbleverse.challenges.PokemonOfTheDay.MEDAL_SILVER.equals(rec.medal());
                int border = gold ? MILESTONE_GOLD : OUTLINE;
                int bg = gold ? MILESTONE_GOLD_BACKGROUND : CARD;
                plate(ctx, left, py, right, py + 22, border, bg);
                String sp = localizeSpecies(rec.species());
                String medalTxt = PokemonOfTheDayView.localizeMedal(rec.medal());
                String leftTxt = sp + " · IV " + rec.ivSum() + " (" + medalTxt + ")";
                String dateTxt = rec.cycle();
                int dateW = font.getWidth(dateTxt);
                ctx.drawText(font, trim(font, leftTxt, Math.max(24, right - left - dateW - 22)),
                    left + 8, py + 7, gold ? GOLD_INK : silver ? AQUA : CARD_TEXT, false);
                ctx.drawText(font, dateTxt, right - 8 - dateW, py + 7, CARD_MUTED, false);
                py += 24;
            }
        }

        // 6. Master Circuit Album (Ribbons, Title, Filters, Featured Postcard & History)
        if (circuit != null) {
            int ay = (records == null || records.isEmpty()) ? py + 22 + SECTION_GAP : py + SECTION_GAP;
            renderCircuitAlbum(ctx, font, textures, atlasIcons, circuit, left, right, ay, view, mouseX, mouseY, delta);
        }

        ctx.disableScissor();
    }

    static boolean mouseClicked(double mouseX, double mouseY, TextRenderer font, TrainerJournal.View journal,
                                MasterCircuit.View circuit, Rect view, int scroll) {
        if (journal == null || circuit == null || !view.contains(mouseX, mouseY)) return false;
        int left = view.left();
        int right = view.right();
        String title = translate("trainer_journal_tab");
        String since = trackingLabel(journal.trackingSince());
        LayoutMetrics m = measure(view.width(), font.getWidth(title), font.getWidth(since));
        int potdCount = journal.recentDailyPokemon() == null ? 0 : Math.min(5, journal.recentDailyPokemon().size());
        int potdRows = Math.max(1, potdCount);
        int ay = view.top() - scroll + m.totalHeight() + SECTION_GAP + HEADING_HEIGHT + 3 + 25 + potdRows * 24 + SECTION_GAP;
        ay += HEADING_HEIGHT + 3 + 30; // heading + ribbons bar

        // Filter pills row
        int pillGap = 2;
        int pillW = (right - left - (ALBUM_FILTERS.size() - 1) * pillGap) / ALBUM_FILTERS.size();
        for (int i = 0; i < ALBUM_FILTERS.size(); i++) {
            int px = left + i * (pillW + pillGap);
            int px2 = (i == ALBUM_FILTERS.size() - 1) ? right : px + pillW;
            Rect pill = new Rect(px, ay, px2, ay + 16);
            if (pill.contains(mouseX, mouseY)) {
                albumFilter = ALBUM_FILTERS.get(i);
                return true;
            }
        }
        ay += 22;

        List<Postcard> filtered = filterPostcards(circuit.postcards());
        if (filtered.isEmpty()) return false;
        ay += 66; // skip featured postcard showcase

        int limit = Math.min(8, filtered.size());
        for (int i = 0; i < limit; i++) {
            Rect row = new Rect(left, ay + i * 24, right, ay + i * 24 + 22);
            if (row.contains(mouseX, mouseY)) {
                ClientChallengeState.requestCircuitFeaturePostcard(filtered.get(i).id());
                return true;
            }
        }
        return false;
    }

    private static List<Postcard> filterPostcards(List<Postcard> all) {
        if (all == null || all.isEmpty()) return List.of();
        if ("all".equals(albumFilter)) return all;
        return all.stream().filter(p -> p != null && albumFilter.equals(p.finaleId())).toList();
    }

    private static void renderCircuitAlbum(DrawContext ctx, TextRenderer font, QuestScreenTextures textures,
                                           AtlasIcons atlasIcons, MasterCircuit.View circuit,
                                           int left, int right, int startY, Rect view, int mouseX, int mouseY, float delta) {
        int y = startY;
        boolean pointerInView = view.contains(mouseX, mouseY);
        String heading = translate("journal_circuit_album_heading");
        ctx.drawText(font, heading, left + 2, y + 1, WHITE, false);
        int ruleLeft = left + 2 + font.getWidth(heading) + 6;
        if (ruleLeft < right - 4) ctx.fill(ruleLeft, y + 5, right - 2, y + 6, HEADER_LINE);
        y += HEADING_HEIGHT + 3;

        // 1. Specialty Ribbons + Circuit Master Title bar
        boolean master = circuit.circuitMasterTitle();
        plate(ctx, left, y, right, y + 26, master ? MILESTONE_GOLD : OUTLINE, HEADER);
        int rx = left + 6;
        for (String fid : MasterCircuit.ALL_FINALES) {
            boolean earned = circuit.ribbons() != null && circuit.ribbons().contains(fid);
            plate(ctx, rx, y + 4, rx + 18, y + 22, earned ? MILESTONE_GOLD : OUTLINE, earned ? TAB_SELECTED : DISPLAY);
            MasterCircuitView.drawCircuitIcon(ctx, textures, MasterCircuitView.ribbonTexture(fid), Icon.WEEKLY,
                rx + 1, y + 5, earned);
            if (!earned) {
                ctx.fill(rx + 1, y + 5, rx + 17, y + 21, 0x9910252C);
            }
            rx += 21;
        }
        String titleTxt = master
            ? "★ " + translate("circuit_master_title")
            : Text.translatable(UI + "journal_circuit_ribbons_count",
                circuit.ribbons() == null ? 0 : circuit.ribbons().size()).getString();
        int tx = rx + 4;
        ctx.drawText(font, trim(font, titleTxt, Math.max(20, right - 7 - tx)), tx, y + 9,
            master ? MILESTONE_GOLD_BACKGROUND : AQUA, false);
        y += 30;

        // 2. Finale filter pills
        int pillGap = 2;
        int pillW = (right - left - (ALBUM_FILTERS.size() - 1) * pillGap) / ALBUM_FILTERS.size();
        for (int i = 0; i < ALBUM_FILTERS.size(); i++) {
            String key = ALBUM_FILTERS.get(i);
            int px = left + i * (pillW + pillGap);
            int px2 = (i == ALBUM_FILTERS.size() - 1) ? right : px + pillW;
            boolean sel = key.equals(albumFilter);
            boolean hov = pointerInView && mouseX >= px && mouseX < px2 && mouseY >= y && mouseY < y + 16;
            plate(ctx, px, y, px2, y + 16, sel ? AQUA : OUTLINE, sel ? TAB_SELECTED : hov ? TAB_HOVER : HEADER);
            String lbl = translate("journal_circuit_filter_" + key);
            String cap = trim(font, lbl, px2 - px - 4);
            ctx.drawText(font, cap, px + (px2 - px - font.getWidth(cap)) / 2, y + 4, sel ? WHITE : DISPLAY_MUTED, false);
        }
        y += 22;

        // 3. Featured Postcard & List
        List<Postcard> filtered = filterPostcards(circuit.postcards());
        if (filtered.isEmpty()) {
            plate(ctx, left, y, right, y + 22, OUTLINE, NEUTRAL);
            ctx.drawText(font, trim(font, translate("journal_circuit_empty"), right - left - 16),
                left + 8, y + 7, CARD_MUTED, false);
            return;
        }

        Postcard featured = filtered.getFirst();
        if (circuit.featuredPostcardId() != null && !circuit.featuredPostcardId().isEmpty()) {
            for (Postcard p : filtered) {
                if (circuit.featuredPostcardId().equals(p.id())) {
                    featured = p;
                    break;
                }
            }
        }

        // Featured Postcard Showcase (62px tall, dynamically drawn from saved species+form+shiny!)
        boolean gold = featured.goldBorder();
        int cardH = 62;
        plate(ctx, left, y, right, y + cardH, gold ? MILESTONE_GOLD : AQUA, gold ? MILESTONE_GOLD_BACKGROUND : CARD);
        if (gold) {
            ctx.fill(left + 2, y + 2, right - 2, y + 3, MILESTONE_GOLD);
            ctx.fill(left + 2, y + cardH - 3, right - 2, y + cardH - 2, MILESTONE_GOLD);
        }

        boolean hasSecond = featured.secondarySpecies() != null && !featured.secondarySpecies().isEmpty();
        int pBoxX = left + 7;
        int pBoxY = y + 9;
        if (hasSecond) {
            drawPostcardPortrait(ctx, textures, atlasIcons, featured.primarySpecies(), featured.primaryForm(),
                featured.primaryShiny(), featured.finaleId(), pBoxX, pBoxY + 6, 32, gold, delta);
            drawPostcardPortrait(ctx, textures, atlasIcons, featured.secondarySpecies(), featured.secondaryForm(),
                featured.secondaryShiny(), featured.finaleId(), pBoxX + 35, pBoxY + 6, 32, gold, delta);
        } else {
            drawPostcardPortrait(ctx, textures, atlasIcons, featured.primarySpecies(), featured.primaryForm(),
                featured.primaryShiny(), featured.finaleId(), pBoxX, pBoxY, 44, gold, delta);
        }

        int infoX = hasSecond ? pBoxX + 74 : pBoxX + 52;
        int infoW = Math.max(40, right - 8 - infoX);
        String finTitle = translate("circuit_finale_" + featured.finaleId() + "_title");
        String headLine = (gold ? "★ " : "") + finTitle + " · " + featured.weeklyCycle();
        ctx.drawText(font, trim(font, headLine, infoW), infoX, y + 7, gold ? GOLD_INK : CARD_TEXT, false);

        String spLine = localizeSpecies(featured.primarySpecies());
        if (featured.primaryShiny()) spLine = "★ " + spLine;
        if (hasSecond) {
            String sp2 = localizeSpecies(featured.secondarySpecies());
            if (featured.secondaryShiny()) sp2 = "★ " + sp2;
            spLine = spLine + " & " + sp2;
        }
        ctx.drawText(font, trim(font, spLine, infoW), infoX, y + 19, CARD_TEXT, false);

        String route = MasterCircuitView.lineName(featured.lineIndex());
        String detailLine = route;
        if (featured.biome() != null && !featured.biome().isEmpty()) {
            detailLine = detailLine + " · " + MasterCircuitView.localizeBiome(featured.biome());
        }
        ctx.drawText(font, trim(font, detailLine, infoW), infoX, y + 31, CARD_MUTED, false);

        String badgeLine = gold ? translate("journal_circuit_gold_badge") : translate("journal_circuit_featured_hint");
        ctx.drawText(font, trim(font, badgeLine, infoW), infoX, y + 44, gold ? GOLD_INK : TAB_SELECTED, false);
        y += cardH + 4;

        // Compact clickable postcard rows
        int limit = Math.min(8, filtered.size());
        for (int i = 0; i < limit; i++) {
            Postcard p = filtered.get(i);
            boolean isFeat = p.id().equals(featured.id());
            boolean pGold = p.goldBorder();
            boolean hov = pointerInView && mouseX >= left && mouseX < right && mouseY >= y && mouseY < y + 22;
            plate(ctx, left, y, right, y + 22, isFeat ? AQUA : pGold ? MILESTONE_GOLD : OUTLINE,
                pGold ? MILESTONE_GOLD_BACKGROUND : hov ? CARD_HOVER : CARD);
            MasterCircuitView.drawCircuitIcon(ctx, textures, MasterCircuitView.ribbonTexture(p.finaleId()),
                Icon.WEEKLY, left + 4, y + 3, true);
            String rowLeft = (pGold ? "★ " : "") + translate("circuit_finale_" + p.finaleId() + "_title")
                + " · " + localizeSpecies(p.primarySpecies());
            String rowRight = p.weeklyCycle();
            int rw = font.getWidth(rowRight);
            ctx.drawText(font, trim(font, rowLeft, Math.max(24, right - left - rw - 32)),
                left + 24, y + 7, pGold ? GOLD_INK : CARD_TEXT, false);
            ctx.drawText(font, rowRight, right - 7 - rw, y + 7, CARD_MUTED, false);
            y += 24;
        }
    }

    private static void drawPostcardPortrait(DrawContext ctx, QuestScreenTextures textures, AtlasIcons atlasIcons,
                                             String species, String form, boolean shiny, String finaleId,
                                             int x, int y, int size, boolean gold, float delta) {
        plate(ctx, x, y, x + size, y + size, gold ? MILESTONE_GOLD : CARD_EDGE, HEADER);
        boolean drew = species != null && !species.isEmpty() && atlasIcons != null
            && atlasIcons.drawSpeciesPortrait(ctx, species, form, shiny, x + 2, y + 2, size - 4, delta);
        if (!drew) {
            MasterCircuitView.drawCircuitIcon(ctx, textures, MasterCircuitView.ribbonTexture(finaleId),
                Icon.WEEKLY, x + (size - 16) / 2, y + (size - 16) / 2, true);
        }
        if (shiny) {
            AtlasIcons.drawShinyEmblem(ctx, x + size - 7, y + 1);
        }
    }

    private static void drawStatCard(DrawContext ctx, TextRenderer font, int left, int top, int right, int bottom,
                                     String label, String value, int accent, int valueColor) {
        plate(ctx, left, top, right, bottom, OUTLINE, CARD);
        ctx.fill(left + 4, top + 1, right - 3, top + 2, HIGHLIGHT);
        ctx.fill(left + 1, top + 4, left + 3, bottom - 4, accent);
        Text boldValue = Text.literal(value).formatted(Formatting.BOLD);
        int valW = font.getWidth(boldValue);
        int textLeft = left + 8;
        int maxLabelW = Math.max(20, (right - 7 - valW - 6) - textLeft);
        ctx.drawText(font, trim(font, label, maxLabelW), textLeft, top + 8, CARD_MUTED, false);
        ctx.drawText(font, boldValue, right - 7 - valW, top + 8, valueColor, false);
    }

    private static void drawMilestoneCard(DrawContext ctx, TextRenderer font, QuestScreenTextures textures,
                                          AtlasIcons atlasIcons, int left, int top, int right, int bottom,
                                          String heading, CaptureRecord record, boolean shinySlot, boolean legendarySlot) {
        boolean recorded = record != null;
        int border = recorded && (shinySlot || legendarySlot) ? MILESTONE_GOLD : OUTLINE;
        int bg = !recorded ? NEUTRAL : shinySlot ? MILESTONE_GOLD_BACKGROUND : legendarySlot ? COMPLETE_BACKGROUND : CARD;
        int accent = shinySlot ? MILESTONE_GOLD : legendarySlot ? GOLD_INK : AQUA;
        plate(ctx, left, top, right, bottom, border, bg);
        ctx.fill(left + 4, top + 1, right - 3, top + 2, HIGHLIGHT);
        ctx.fill(left + 1, top + 4, left + 3, bottom - 4, recorded ? accent : CARD_EDGE);

        // Left 24x24 emblem box
        int boxLeft = left + 6;
        int boxTop = top + 4;
        plate(ctx, boxLeft, boxTop, boxLeft + 24, boxTop + 24, recorded && (shinySlot || legendarySlot) ? MILESTONE_GOLD : CARD_EDGE, HEADER);
        if (recorded) {
            boolean drewSprite = atlasIcons != null && atlasIcons.drawSpeciesSprite(ctx, record.species(), shinySlot, boxLeft + 2, boxTop + 2, 20);
            if (!drewSprite) {
                textures.drawIcon(ctx, Icon.CAPTURE, boxLeft + 4, boxTop + 4, true);
            }
            if (shinySlot) {
                AtlasIcons.drawShinyEmblem(ctx, boxLeft + 18, boxTop + 1);
            }
        } else {
            textures.drawIcon(ctx, Icon.CAPTURE, boxLeft + 4, boxTop + 4, false);
        }

        int textLeft = boxLeft + 30;
        int textRight = right - 8;
        int headingColor = recorded && (shinySlot || legendarySlot) ? GOLD_INK : CARD_TEXT;
        if (recorded) {
            String date = formatDate(record.recordedAt());
            int dateW = date.isEmpty() ? 0 : font.getWidth(date);
            int maxHeadingW = Math.max(24, textRight - textLeft - (dateW > 0 ? dateW + 8 : 0));
            ctx.drawText(font, trim(font, heading, maxHeadingW), textLeft, top + 6, headingColor, false);
            if (!date.isEmpty()) {
                ctx.drawText(font, date, textRight - dateW, top + 6, CARD_MUTED, false);
            }
            String species = localizeSpecies(record.species());
            String detail = (shinySlot ? "★ " : "")
                + Text.translatable(UI + "journal_species_level", species, record.level()).getString();
            ctx.drawText(font, trim(font, detail, Math.max(24, textRight - textLeft)), textLeft, top + 18, CARD_TEXT, false);
        } else {
            ctx.drawText(font, trim(font, heading, Math.max(24, textRight - textLeft)), textLeft, top + 6, CARD_TEXT, false);
            String empty = translate("journal_no_record");
            ctx.drawText(font, trim(font, empty, Math.max(24, textRight - textLeft)), textLeft, top + 18, CARD_MUTED, false);
        }
    }

    static String trackingLabel(String trackingSince) {
        String date = formatDate(trackingSince);
        String shown = date.isEmpty() ? translate("journal_no_record") : date;
        return Text.translatable(UI + "journal_tracking_since", shown).getString();
    }

    static String formatDate(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.isBlank()) return "";
        String trimmed = isoTimestamp.trim();
        try {
            return Instant.parse(trimmed).atZone(ZoneOffset.UTC).toLocalDate().toString();
        } catch (RuntimeException ignored) {
            try {
                return LocalDate.parse(trimmed.length() >= 10 ? trimmed.substring(0, 10) : trimmed).toString();
            } catch (RuntimeException ignoredAgain) {
                return "";
            }
        }
    }

    static String localizeSpecies(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) return translate("journal_no_record");
        int colon = speciesId.indexOf(':');
        String namespace = colon > 0 ? speciesId.substring(0, colon) : "cobblemon";
        String path = colon >= 0 ? speciesId.substring(colon + 1) : speciesId;
        String fallback = prettySpeciesName(path);
        return Text.translatableWithFallback(namespace + ".species." + path + ".name", fallback).getString();
    }

    static String prettySpeciesName(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String[] parts = raw.replace('-', '_').split("_+");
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

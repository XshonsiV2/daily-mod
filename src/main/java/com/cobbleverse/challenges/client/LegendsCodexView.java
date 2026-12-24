package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.AtlasCatalog;
import com.cobbleverse.challenges.AtlasCatalog.Chapter;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasRules.Task;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas133.CodexGuide.Labels;
import com.cobbleverse.challenges.atlas133.CodexGuide.Slot;
import com.cobbleverse.challenges.atlas133.CodexGuide.State;
import com.cobbleverse.challenges.atlas133.CodexGuide.Totals;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Entry;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import java.text.NumberFormat;
import java.util.*;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Integrated Legendary Codex browser & interactive Region Map inside Main -> Specials.
 * Uses strictly the Daily Quest 1.2.0 palette (QuestTheme) and CodexGuide for region column
 * layouts, totals, accent-insensitive search, visual complexity tiers, and portrait motion.
 */
final class LegendsCodexView {
    private static final int ROW_HEIGHT = 46;
    private static final int CARD_HEIGHT = 42;
    private static final int LINE_HEIGHT = 11;

    // Original Daily Quest Pokédex Medallion geometry (split-pane atlas + specimen scanner)
    private static final int MAP_NODE_W = 40;
    private static final int MAP_NODE_H = 40;
    private static final int MAP_COL_GAP = 24;
    private static final int MAP_ROW_GAP = 14;
    private static final int MAP_PAD = 14;

    private static final State[] STATE_CYCLE = {null, State.ACTIVE, State.DONE, State.LOCKED, State.UNAVAILABLE};
    private static final String[] TIER_CYCLE = {"", "easy", "normal", "hard", "elite"};

    private enum Section { CODEX, CHRONICLES, ARCHIVE }

    private final Deque<String> detailStack = new ArrayDeque<>();
    private final ChroniclesView chroniclesView = new ChroniclesView();
    private Section section = Section.CHRONICLES;
    private boolean mapMode;
    private boolean reducedMotion;
    private int chapterFilter = -1; // -1 = All regions (List), 0..9 = specific region
    private int stateFilterIdx;
    private int tierFilterIdx;
    private String searchQuery = "";
    private boolean searchFocused;
    private boolean shinyOnly;
    private int listScroll;
    private int detailScroll;
    private int mapScrollX;
    private int mapScrollY;
    private boolean draggingMap;
    private double dragStartX;
    private double dragStartY;
    private int dragOriginScrollX;
    private int dragOriginScrollY;
    private boolean mapDraggedMoved;
    private String selectedCodexMapId;
    private long detailOpenedAtMs;

    // Precomputed caches (never rebuilt per frame)
    private Map<String, Labels> cachedLabels = Map.of();
    private boolean labelsSpanish;
    private List<Row> filteredRows = List.of();
    private List<Slot> mapSlots = List.of();
    private Map<String, Slot> mapSlotById = Map.of();
    private List<String> mapGates = List.of();
    private int mapContentW;
    private int mapContentH;
    private List<DetailLine> detailLines = List.of();
    private int detailContentHeight;
    private String builtDetailId;
    private int builtDetailWidth;

    interface Host {
        TextRenderer font();
        NumberFormat money();
        AtlasIcons icons();
        ClientAtlasState atlas();
        boolean isSpanish();
        void playClick();
        void closeCodex();
        void openCampaignMission(String campaignMissionId);
    }

    void reset() {
        detailStack.clear();
        chroniclesView.reset();
        searchFocused = false;
        draggingMap = false;
        detailScroll = 0;
        builtDetailId = null;
    }

    boolean inDetail() {
        return section == Section.CHRONICLES ? chroniclesView.inDetail() : !detailStack.isEmpty();
    }

    boolean isSearchFocused() {
        if (section == Section.CHRONICLES) return chroniclesView.isSearchFocused();
        if (section == Section.ARCHIVE) return false;
        return searchFocused && !inDetail() && !mapMode;
    }

    private Rect subTabRect(Rect area, int idx) {
        int third = (area.width() - 4) / 3;
        int l = area.left() + idx * (third + 2);
        int r = idx == 2 ? area.right() : l + third;
        return new Rect(l, area.top(), r, area.top() + 15);
    }

    private Rect innerArea(Rect area) {
        return new Rect(area.left(), area.top() + 18, area.right(), area.bottom());
    }

    void refresh(Host host) {
        AtlasCatalog catalog = ClientAtlasState.catalog();
        CodexGuide guide = ClientAtlasState.guide();
        ClientAtlasState atlas = host.atlas();
        if (catalog == null || guide == null) {
            filteredRows = List.of();
            mapSlots = List.of();
            mapSlotById = Map.of();
            mapGates = List.of();
            return;
        }
        boolean es = host.isSpanish();
        if (cachedLabels.isEmpty() || labelsSpanish != es) {
            Map<String, Labels> built = new HashMap<>(catalog.quests().size());
            for (Row q : catalog.quests()) {
                String species = extractSpeciesHint(q);
                built.put(q.id(), new Labels(
                    ClientAtlasState.localizedTitle(q, es) + " " + ClientAtlasState.localizedTitle(q, !es),
                    species,
                    atlas.visualTier(q)
                ));
            }
            cachedLabels = Map.copyOf(built);
            labelsSpanish = es;
        }

        List<Chapter> chapters = catalog.chapters();
        String regionId = chapterFilter >= 0 && chapterFilter < chapters.size()
            ? chapters.get(chapterFilter).id() : "";
        State stateFilter = STATE_CYCLE[stateFilterIdx];
        String tierFilter = TIER_CYCLE[tierFilterIdx];

        List<String> matchedIds = guide.search(cachedLabels, atlas.guideStates(), searchQuery,
            regionId, tierFilter, stateFilter, shinyOnly);
        List<Row> rows = new ArrayList<>(matchedIds.size());
        for (String id : matchedIds) {
            Row r = catalog.row(id);
            if (r != null) rows.add(r);
        }
        filteredRows = List.copyOf(rows);

        // Build Region Map slots & non-mission prerequisite gates for selected region
        String mapRegion = !regionId.isEmpty() ? regionId : (chapters.isEmpty() ? "" : chapters.getFirst().id());
        if (!mapRegion.isEmpty()) {
            List<Slot> slots = guide.layout(mapRegion);
            Map<String, Slot> byId = new HashMap<>(slots.size());
            int maxCol = 0, maxRow = 0;
            LinkedHashSet<String> gates = new LinkedHashSet<>();
            for (Slot s : slots) {
                byId.put(s.id(), s);
                maxCol = Math.max(maxCol, s.column());
                maxRow = Math.max(maxRow, s.row());
                for (String parent : s.incoming()) {
                    if (parent.startsWith("gate52_")) gates.add(parent);
                }
            }
            mapSlots = slots;
            mapSlotById = Map.copyOf(byId);
            mapGates = List.copyOf(gates);
            mapContentW = MAP_PAD * 2 + (maxCol + 1) * MAP_NODE_W + maxCol * MAP_COL_GAP;
            mapContentH = MAP_PAD * 2 + (maxRow + 1) * MAP_NODE_H + maxRow * MAP_ROW_GAP;
        } else {
            mapSlots = List.of();
            mapSlotById = Map.of();
            mapGates = List.of();
            mapContentW = 0;
            mapContentH = 0;
        }

        builtDetailId = null;
    }

    private static String extractSpeciesHint(Row q) {
        StringBuilder sb = new StringBuilder();
        for (Task t : q.tasks()) {
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(t.target());
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Responsive Geometry (720p, 1080p, 1440p across GUI scales 2..4)
    // -------------------------------------------------------------------------

    private Rect backButton(Rect area) {
        return new Rect(area.left(), area.top(), area.left() + 48, area.top() + 17);
    }

    private Rect viewModeButton(Rect area) {
        return new Rect(area.left() + 51, area.top(), area.left() + 92, area.top() + 17);
    }

    private Rect motionButton(Rect area) {
        int w = Math.min(54, Math.max(40, area.width() / 7));
        return new Rect(area.right() - w, area.top(), area.right(), area.top() + 17);
    }

    private Rect prevChapterButton(Rect area) {
        return new Rect(area.left() + 95, area.top(), area.left() + 109, area.top() + 17);
    }

    private Rect nextChapterButton(Rect area) {
        int r = motionButton(area).left() - 3;
        return new Rect(r - 14, area.top(), r, area.top() + 17);
    }

    private Rect chapterLabelRect(Rect area) {
        return new Rect(prevChapterButton(area).right() + 2, area.top(), nextChapterButton(area).left() - 2, area.top() + 17);
    }

    // Row 2 (List filters): Search + State + Tier + Shiny
    private Rect shinyToggle(Rect area) {
        int w = Math.min(58, Math.max(40, area.width() / 6));
        return new Rect(area.right() - w, area.top() + 20, area.right(), area.top() + 36);
    }

    private Rect tierToggle(Rect area) {
        int w = Math.min(54, Math.max(38, area.width() / 7));
        int right = shinyToggle(area).left() - 2;
        return new Rect(right - w, area.top() + 20, right, area.top() + 36);
    }

    private Rect stateToggle(Rect area) {
        int w = Math.min(54, Math.max(38, area.width() / 7));
        int right = tierToggle(area).left() - 2;
        return new Rect(right - w, area.top() + 20, right, area.top() + 36);
    }

    private Rect searchBox(Rect area) {
        int right = stateToggle(area).left() - 3;
        return new Rect(area.left(), area.top() + 20, Math.max(area.left() + 40, right), area.top() + 36);
    }

    private Rect statsStrip(Rect area) {
        int top = mapMode ? area.top() + 20 : area.top() + 39;
        return new Rect(area.left(), top, area.right(), top + 13);
    }

    private boolean showCharterBanner(Host host) {
        ClientAtlasState atlas = host.atlas();
        return atlas.isAvailable() && !atlas.charterAccepted() && atlas.isEnabled(ClientAtlasState.CHARTER_GATE_ID);
    }

    private Rect charterBanner(Rect area) {
        int top = statsStrip(area).bottom() + 2;
        return new Rect(area.left(), top, area.right(), top + 18);
    }

    private Rect charterButton(Rect area) {
        Rect b = charterBanner(area);
        int w = Math.min(80, Math.max(54, b.width() / 4));
        return new Rect(b.right() - w - 3, b.top() + 2, b.right() - 3, b.bottom() - 2);
    }

    private Rect mapGatesBar(Rect area, Host host) {
        int top = showCharterBanner(host) ? charterBanner(area).bottom() + 2 : statsStrip(area).bottom() + 2;
        return new Rect(area.left(), top, area.right(), top + 17);
    }

    Rect listViewport(Rect area, Host host) {
        if (inDetail()) {
            return new Rect(area.left(), area.top() + 20, area.right(), area.bottom() - 22);
        }
        int top;
        if (mapMode) {
            top = mapGates.isEmpty()
                ? (showCharterBanner(host) ? charterBanner(area).bottom() + 2 : statsStrip(area).bottom() + 2)
                : mapGatesBar(area, host).bottom() + 2;
        } else {
            top = showCharterBanner(host) ? charterBanner(area).bottom() + 3 : statsStrip(area).bottom() + 3;
        }
        return new Rect(area.left(), top, area.right(), area.bottom());
    }

    private Rect detailActionButton(Rect area) {
        return new Rect(area.left(), area.bottom() - 19, area.right(), area.bottom());
    }

    private Rect cardClaimButton(Rect viewport, int y) {
        int w = Math.min(72, Math.max(50, viewport.width() / 4));
        int right = viewport.right() - 6;
        return new Rect(right - w, y + 23, right, y + 37);
    }

    int maxScroll(Rect area, Host host) {
        Rect vp = listViewport(area, host);
        if (inDetail()) {
            ensureDetail(host, vp.width());
            return Math.max(0, detailContentHeight - vp.height());
        }
        if (mapMode) {
            return Math.max(0, mapContentH - vp.height());
        }
        int total = filteredRows.isEmpty() ? 0 : filteredRows.size() * ROW_HEIGHT - (ROW_HEIGHT - CARD_HEIGHT);
        return Math.max(0, total - vp.height());
    }

    private int maxMapScrollX(Rect area, Host host) {
        Rect vp = listViewport(area, host);
        return Math.max(0, mapContentW - vp.width());
    }

    int scroll() {
        if (inDetail()) return detailScroll;
        return mapMode ? mapScrollY : listScroll;
    }

    void setScroll(int value, Rect area, Host host) {
        int clamped = Math.min(maxScroll(area, host), Math.max(0, value));
        if (inDetail()) detailScroll = clamped;
        else if (mapMode) mapScrollY = clamped;
        else listScroll = clamped;
    }

    void setMapScrollX(int value, Rect area, Host host) {
        mapScrollX = Math.min(maxMapScrollX(area, host), Math.max(0, value));
    }

    void scrollMapX(int delta, Rect area, Host host) {
        setMapScrollX(mapScrollX + delta, area, host);
    }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    void render(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, float delta, Host host) {
        TextRenderer font = host.font();
        drawButton(ctx, font, subTabRect(area, 0), translate("chronicle_tab_codex"), true, section == Section.CODEX, mouseX, mouseY);
        drawButton(ctx, font, subTabRect(area, 1), translate("chronicle_tab_chronicles"), true, section == Section.CHRONICLES, mouseX, mouseY);
        drawButton(ctx, font, subTabRect(area, 2), translate("chronicle_tab_archive"), true, section == Section.ARCHIVE, mouseX, mouseY);

        Rect inner = innerArea(area);
        if (section == Section.CHRONICLES) {
            chroniclesView.renderChronicles(ctx, inner, mouseX, mouseY, reducedMotion, host);
            return;
        }
        if (section == Section.ARCHIVE) {
            chroniclesView.renderArchive(ctx, inner, mouseX, mouseY, host);
            return;
        }
        if (!detailStack.isEmpty()) {
            renderDetail(ctx, inner, scrollbarTrack, mouseX, mouseY, delta, host);
            return;
        }
        renderChrome(ctx, inner, mouseX, mouseY, host);
        if (mapMode) {
            renderMap(ctx, inner, scrollbarTrack, mouseX, mouseY, host);
        } else {
            renderList(ctx, inner, scrollbarTrack, mouseX, mouseY, host);
        }
    }

    private void renderChrome(DrawContext ctx, Rect area, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // Row 1: Back + [List/Map] toggle + Region selector + Reduced Motion toggle
        drawButton(ctx, font, backButton(area), "‹ " + translate("back"), true, false, mouseX, mouseY);
        drawButton(ctx, font, viewModeButton(area),
            translate(mapMode ? "codex_view_list" : "codex_view_map"), true, mapMode, mouseX, mouseY);
        drawButton(ctx, font, prevChapterButton(area), "‹", true, false, mouseX, mouseY);
        drawButton(ctx, font, nextChapterButton(area), "›", true, false, mouseX, mouseY);
        drawButton(ctx, font, motionButton(area),
            translate(reducedMotion ? "codex_motion_off" : "codex_motion_on"), true, reducedMotion, mouseX, mouseY);

        Rect chRect = chapterLabelRect(area);
        plate(ctx, chRect.left(), chRect.top(), chRect.right(), chRect.bottom(), OUTLINE, HEADER);
        int activeRegionIdx = mapMode && chapterFilter < 0 ? 0 : chapterFilter;
        String chTitle = translate("legends_all_chapters");
        String statsRegion = "";
        if (catalog != null && activeRegionIdx >= 0 && activeRegionIdx < catalog.chapters().size()) {
            Chapter ch = catalog.chapters().get(activeRegionIdx);
            chTitle = ClientAtlasState.localizedChapter(ch, es);
            statsRegion = ch.id();
        }
        String chDisplay = trim(font, chTitle, chRect.width() - 6);
        ctx.drawText(font, chDisplay, chRect.left() + (chRect.width() - font.getWidth(chDisplay)) / 2, chRect.top() + 5, AQUA, false);

        // Row 2 (List mode only): Search + State + Visual Tier + Shiny
        if (!mapMode) {
            Rect sb = searchBox(area);
            plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : OUTLINE, OUTLINE);
            ctx.fill(sb.left() + 1, sb.top() + 1, sb.right() - 1, sb.bottom() - 1, HEADER);
            boolean emptySearch = searchQuery.isEmpty();
            String shownSearch = emptySearch ? translate("legends_search_hint")
                : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
            ctx.drawText(font, trim(font, shownSearch, sb.width() - (emptySearch ? 8 : 16)), sb.left() + 5, sb.top() + 4,
                emptySearch ? DISPLAY_MUTED : WHITE, false);
            if (!emptySearch) ctx.drawText(font, "×", sb.right() - 9, sb.top() + 4, AQUA, false);

            State st = STATE_CYCLE[stateFilterIdx];
            String stKey = st == null ? "codex_state_all" : switch (st) {
                case ACTIVE -> "codex_state_active";
                case DONE -> "codex_state_done";
                case LOCKED -> "codex_state_locked";
                case UNAVAILABLE -> "codex_state_unavailable";
            };
            drawButton(ctx, font, stateToggle(area), translate(stKey), true, st != null, mouseX, mouseY);

            String tierVal = TIER_CYCLE[tierFilterIdx];
            String tierLabel = tierVal.isEmpty() ? translate("codex_tier_all")
                : Text.translatableWithFallback(QuestText.UI + "difficulty." + tierVal, tierVal).getString();
            drawButton(ctx, font, tierToggle(area), tierLabel, true, !tierVal.isEmpty(), mouseX, mouseY);

            Rect shBtn = shinyToggle(area);
            int shFill = shinyOnly ? MILESTONE_GOLD_BACKGROUND : shBtn.contains(mouseX, mouseY) ? CLAIM_HOVER : HEADER;
            plate(ctx, shBtn.left(), shBtn.top(), shBtn.right(), shBtn.bottom(), shinyOnly ? MILESTONE_GOLD : OUTLINE, shFill);
            String shLabel = trim(font, translate("legends_shiny_only"), shBtn.width() - 6);
            ctx.drawText(font, shLabel, shBtn.left() + (shBtn.width() - font.getWidth(shLabel)) / 2, shBtn.top() + 4,
                shinyOnly ? GOLD_INK : WHITE, false);
        }

        // Stats Strip (Totals from CodexGuide: completed/294, accessible vs active, shiny/35)
        Rect stats = statsStrip(area);
        stepFill(ctx, stats.left(), stats.top(), stats.right(), stats.bottom(), HEADER);
        Totals global = atlas.totals("");
        Totals scoped = statsRegion.isEmpty() ? global : atlas.totals(statsRegion);
        String summaryLine = statsRegion.isEmpty()
            ? translate("codex_stats_bar", global.completed(), global.percent(), global.accessible(), global.active(), global.shinyCompleted())
            : scoped.completed() + "/" + scoped.all() + " (" + scoped.percent() + "%) · "
                + translate("codex_stats_bar", global.completed(), global.percent(), scoped.accessible(), scoped.active(), global.shinyCompleted());
        ctx.drawText(font, trim(font, summaryLine, stats.width() - 8), stats.left() + 4, stats.top() + 3, DISPLAY_MUTED, false);

        // Optional Charter Acceptance Banner
        if (showCharterBanner(host)) {
            Rect banner = charterBanner(area);
            plate(ctx, banner.left(), banner.top(), banner.right(), banner.bottom(), MILESTONE_GOLD, MILESTONE_GOLD_BACKGROUND);
            Rect btn = charterButton(area);
            String prompt = trim(font, translate("legends_accept_prompt"), btn.left() - banner.left() - 8);
            ctx.drawText(font, prompt, banner.left() + 5, banner.top() + 5, GOLD_INK, false);
            int btnFill = btn.contains(mouseX, mouseY) ? CLAIM_HOVER : CLAIM_BUTTON;
            plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, btnFill);
            String acceptText = trim(font, translate("legends_accept_button"), btn.width() - 6);
            ctx.drawText(font, acceptText, btn.left() + (btn.width() - font.getWidth(acceptText)) / 2, btn.top() + 3, WHITE, false);
        }
    }

    private void renderList(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        Rect vp = listViewport(area, host);
        if (vp.width() <= 0 || vp.height() <= 0) return;

        if (filteredRows.isEmpty()) {
            plate(ctx, vp.left(), vp.top(), vp.right(), Math.min(vp.bottom(), vp.top() + 24), OUTLINE, HEADER);
            String msg = trim(font, translate("empty_missions"), vp.width() - 12);
            ctx.drawText(font, msg, vp.left() + (vp.width() - font.getWidth(msg)) / 2, vp.top() + 8, DISPLAY_MUTED, false);
            return;
        }

        int scroll = scroll();
        int first = Math.max(0, scroll / ROW_HEIGHT);
        int end = Math.min(filteredRows.size(), (scroll + vp.height() + ROW_HEIGHT - 1) / ROW_HEIGHT);
        boolean inList = vp.contains(mouseX, mouseY);

        ctx.enableScissor(vp.left(), vp.top(), vp.right(), vp.bottom());
        for (int i = first; i < end; i++) {
            Row row = filteredRows.get(i);
            int y = vp.top() + i * ROW_HEIGHT - scroll;
            boolean hovered = inList && mouseY >= y && mouseY < y + CARD_HEIGHT;
            drawQuestCard(ctx, font, host, vp, row, y, hovered, mouseX, mouseY);
        }
        ctx.disableScissor();
        drawScrollbar(ctx, new Rect(scrollbarTrack.left(), vp.top(), scrollbarTrack.right(), vp.bottom()), area, host);
    }

    private void drawQuestCard(DrawContext ctx, TextRenderer font, Host host, Rect vp, Row row, int y,
                               boolean hovered, int mouseX, int mouseY) {
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        State st = atlas.state(row.id());
        boolean field = atlas.isFieldRoute(row.id());
        boolean unverified = atlas.isUnverified(row.id());
        boolean claimed = atlas.isClaimed(row.id());
        boolean pending = atlas.isPending(row.id());
        boolean ready = atlas.isReady(row);
        boolean linked = !row.node().separatePayout();

        int bg = st == State.UNAVAILABLE ? NEUTRAL
            : ready ? MILESTONE_GOLD_BACKGROUND
            : (claimed || st == State.DONE) ? COMPLETE_BACKGROUND
            : st == State.LOCKED ? NEUTRAL : CARD;
        Tier visual = visualTier(atlas.visualTier(row));
        int accent = st == State.UNAVAILABLE ? CARD_EDGE : visual.accent;
        plate(ctx, vp.left(), y, vp.right(), y + CARD_HEIGHT,
            row.shiny() && st != State.UNAVAILABLE ? MILESTONE_GOLD : OUTLINE,
            hovered ? CARD_HOVER : bg);
        ctx.fill(vp.left() + 4, y + 1, vp.right() - 3, y + 2, HIGHLIGHT);
        ctx.fill(vp.left() + 1, y + 4, vp.left() + 3, y + CARD_HEIGHT - 4, accent);

        // Icon box
        plate(ctx, vp.left() + 7, y + 9, vp.left() + 29, y + 31, CARD_EDGE, HEADER);
        if (!host.icons().draw(ctx, row.id(), vp.left() + 10, y + 12)) {
            ctx.drawText(font, row.shiny() ? "★" : "◆", vp.left() + 15, y + 16, AQUA, false);
        }

        Rect btn = cardClaimButton(vp, y);
        int textLeft = vp.left() + 34;
        int textWidth = Math.max(20, btn.left() - textLeft - 6);

        String title = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        ctx.drawText(font, trim(font, title, textWidth), textLeft, y + 6,
            row.shiny() && st != State.UNAVAILABLE ? GOLD_INK : CARD_TEXT, false);

        String subtitle;
        if (st == State.UNAVAILABLE) {
            subtitle = atlas.localizedReason(row.id());
        } else if (field) {
            Entry entry = atlas.routeEntry(row.id());
            int cur = atlas.partialAmount(row.id());
            String prefix = (entry != null && entry.count() > 1 && st != State.DONE) ? "(" + cur + "/" + entry.count() + ") " : "";
            subtitle = prefix + atlas.localizedRouteObjective(row, es);
        } else {
            subtitle = ClientAtlasState.localizedObjective(row, es);
        }
        ctx.drawText(font, trim(font, subtitle, textWidth), textLeft, y + 18, CARD_MUTED, false);

        // Bottom metadata line: reward summary or campaign link
        String meta = "";
        if (linked) {
            meta = translate("legends_linked_campaign");
        } else if (row.reward() != null) {
            List<String> parts = new ArrayList<>();
            if (field) parts.add(translate("codex_alt_badge"));
            if (row.reward().cobbleDollars() > 0) {
                parts.add(translate("reward_currency", host.money().format(row.reward().cobbleDollars())));
            }
            if (!row.reward().items().isEmpty()) parts.add(row.reward().items().size() + " item" + (row.reward().items().size() > 1 ? "s" : ""));
            if (!row.reward().draws().isEmpty()) parts.add("+" + row.reward().draws().size() + " roll" + (row.reward().draws().size() > 1 ? "s" : ""));
            meta = String.join(" · ", parts);
        }
        ctx.drawText(font, trim(font, meta, textWidth), textLeft, y + 29, linked || field ? TAB_SELECTED : CARD_MUTED, false);

        // Top-right badge (ALT / SHINY / visual tier)
        String badgeText = row.shiny() ? "SHINY" : field ? translate("codex_alt_short") : linked ? "ATLAS" : "";
        if (!badgeText.isEmpty()) {
            int bw = font.getWidth(badgeText) + 6;
            int bx = vp.right() - 6 - bw;
            int badgeBg = row.shiny() ? Tier.ELITE.badge : field ? Tier.EASY.badge : Tier.NORMAL.badge;
            int badgeInk = row.shiny() ? Tier.ELITE.ink : field ? Tier.EASY.ink : Tier.NORMAL.ink;
            stepFill(ctx, bx, y + 5, vp.right() - 6, y + 16, badgeBg);
            ctx.drawText(font, badgeText, bx + 3, y + 7, badgeInk, false);
        }

        // Action / status pill
        String statusKey = pending ? "payout_pending"
            : linked ? "legends_go_campaign"
            : claimed ? "claimed"
            : ready ? "claim"
            : st == State.DONE ? "claimed"
            : st == State.UNAVAILABLE ? (unverified ? "codex_unverified" : "legends_unavailable")
            : st == State.LOCKED ? "mission_locked" : "in_progress";
        String statusLabel = trim(font, translate(statusKey), btn.width() - 6);
        boolean actionActive = ready || (linked && st != State.UNAVAILABLE);
        int fill = pending ? MILESTONE_GOLD_BACKGROUND
            : ready ? (hovered && btn.contains(mouseX, mouseY) ? CLAIM_HOVER : CLAIM_BUTTON)
            : (linked && st != State.UNAVAILABLE) ? (hovered && btn.contains(mouseX, mouseY) ? TAB_HOVER : TAB_SELECTED)
            : (claimed || st == State.DONE) ? COMPLETE_BACKGROUND : INACTIVE;
        int ink = pending ? GOLD_INK : actionActive ? WHITE : (claimed || st == State.DONE) ? COMPLETE : CARD_MUTED;
        if (actionActive) plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, fill);
        else stepFill(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), fill);
        ctx.drawText(font, statusLabel, btn.left() + (btn.width() - font.getWidth(statusLabel)) / 2, btn.top() + 3, ink, false);
    }

    // -------------------------------------------------------------------------
    // Interactive Region Progression Map (CodexGuide.layout(region))
    // -------------------------------------------------------------------------

    private Rect codexMapCanvas(Rect vp) {
        if (vp.width() < 260) return vp;
        int scannerW = Math.min(168, Math.max(118, vp.width() * 36 / 100));
        return new Rect(vp.left(), vp.top(), vp.right() - scannerW - 3, vp.bottom());
    }

    private Rect codexScannerPanel(Rect vp) {
        if (vp.width() < 260) return new Rect(vp.right(), vp.top(), vp.right(), vp.top());
        Rect mc = codexMapCanvas(vp);
        return new Rect(mc.right() + 3, vp.top(), vp.right(), vp.bottom());
    }

    private Rect codexScannerActionBtn(Rect sc) {
        return new Rect(sc.left() + 5, sc.bottom() - 20, sc.right() - 5, sc.bottom() - 4);
    }

    private void renderMap(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // Clickable non-mission prerequisite gates bar (lets player inspect all 67 gates without inflating /294)
        if (!mapGates.isEmpty() && catalog != null) {
            Rect gbar = mapGatesBar(area, host);
            stepFill(ctx, gbar.left(), gbar.top(), gbar.right(), gbar.bottom(), HEADER);
            int x = gbar.left() + 4;
            String hdr = translate("codex_map_gates", mapGates.size()) + ":";
            ctx.drawText(font, hdr, x, gbar.top() + 4, DISPLAY_MUTED, false);
            x += font.getWidth(hdr) + 4;
            for (String gateId : mapGates) {
                Row gate = catalog.row(gateId);
                if (gate == null) continue;
                State gs = atlas.state(gateId);
                String label = (gs == State.DONE ? "✓ " : "• ") + trim(font, ClientAtlasState.localizedTitle(gate, es), 78);
                int w = font.getWidth(label) + 8;
                if (x + w > gbar.right() - 2) break;
                Rect chip = new Rect(x, gbar.top() + 2, x + w, gbar.bottom() - 2);
                boolean hover = chip.contains(mouseX, mouseY);
                int bg = gs == State.DONE ? COMPLETE_BACKGROUND : atlas.isFieldRoute(gateId) ? Tier.EASY.badge : TAB_IDLE;
                int ink = gs == State.DONE ? COMPLETE : atlas.isFieldRoute(gateId) ? Tier.EASY.ink : WHITE;
                stepFill(ctx, chip.left(), chip.top(), chip.right(), chip.bottom(), hover ? CARD_HOVER : bg);
                ctx.drawText(font, label, chip.left() + 4, chip.top() + 3, hover ? CARD_TEXT : ink, false);
                x += w + 3;
            }
        }

        Rect vp = listViewport(area, host);
        if (vp.width() <= 0 || vp.height() <= 0 || catalog == null) return;
        Rect mc = codexMapCanvas(vp);
        Rect sc = codexScannerPanel(vp);
        plate(ctx, mc.left(), mc.top(), mc.right(), mc.bottom(), OUTLINE, HEADER);

        if (mapSlots.isEmpty()) {
            String msg = trim(font, translate("codex_map_select_region"), mc.width() - 16);
            ctx.drawText(font, msg, mc.left() + (mc.width() - font.getWidth(msg)) / 2, mc.top() + 14, DISPLAY_MUTED, false);
            return;
        }

        int sx = Math.min(Math.max(0, mapContentW - mc.width()), Math.max(0, mapScrollX));
        int sy = Math.min(Math.max(0, mapContentH - mc.height()), Math.max(0, mapScrollY));
        mapScrollX = sx;
        mapScrollY = sy;

        ctx.enableScissor(mc.left() + 1, mc.top() + 1, mc.right() - 1, mc.bottom() - 1);

        // Subtle Pokédex cartographic radar grid
        for (int gx = mc.left() + 16; gx < mc.right(); gx += 32) {
            ctx.fill(gx, mc.top() + 1, gx + 1, mc.bottom() - 1, 0x2089F0EB);
        }
        for (int gy = mc.top() + 16; gy < mc.bottom(); gy += 32) {
            ctx.fill(mc.left() + 1, gy, mc.right() - 1, gy + 1, 0x2089F0EB);
        }

        // 1. Draw orthogonal radar paths strictly behind medallions
        for (Slot slot : mapSlots) {
            int cx = mc.left() + MAP_PAD + slot.column() * (MAP_NODE_W + MAP_COL_GAP) - sx;
            int cy = mc.top() + MAP_PAD + slot.row() * (MAP_NODE_H + MAP_ROW_GAP) - sy;
            int targetY = cy + MAP_NODE_H / 2;

            boolean hasCrossRegion = false;
            for (String parentId : slot.incoming()) {
                Slot parent = mapSlotById.get(parentId);
                boolean parentDone = atlas.isCompleted(parentId);
                int lineColor = slot.anyOf() ? MILESTONE_GOLD : parentDone ? AQUA : HEADER_LINE;
                if (parent == null) {
                    hasCrossRegion = true;
                    continue;
                }
                int px = mc.left() + MAP_PAD + parent.column() * (MAP_NODE_W + MAP_COL_GAP) - sx + MAP_NODE_W;
                int py = mc.top() + MAP_PAD + parent.row() * (MAP_NODE_H + MAP_ROW_GAP) - sy + MAP_NODE_H / 2;
                int midX = (px + cx) / 2;
                drawHLine(ctx, px, midX, py, lineColor);
                drawVLine(ctx, midX, py, targetY, lineColor);
                drawHLine(ctx, midX, cx, targetY, lineColor);
            }
            if (hasCrossRegion) {
                drawHLine(ctx, cx - 7, cx, targetY, MILESTONE_GOLD);
                ctx.fill(cx - 9, targetY - 2, cx - 6, targetY + 2, MILESTONE_GOLD_BACKGROUND);
            }
        }

        // 2. Draw compact Pixel-Art Medallion Cartridges (distinct silhouettes, zero truncated text boxes!)
        boolean inMc = mc.contains(mouseX, mouseY);
        Row hoveredRow = null;
        for (Slot slot : mapSlots) {
            int x = mc.left() + MAP_PAD + slot.column() * (MAP_NODE_W + MAP_COL_GAP) - sx;
            int y = mc.top() + MAP_PAD + slot.row() * (MAP_NODE_H + MAP_ROW_GAP) - sy;
            if (x + MAP_NODE_W < mc.left() || x > mc.right() || y + MAP_NODE_H < mc.top() || y > mc.bottom()) continue;

            Row row = catalog.row(slot.id());
            if (row == null) continue;
            State st = atlas.state(row.id());
            boolean ready = atlas.isReady(row);
            boolean field = atlas.isFieldRoute(row.id());
            boolean hover = inMc && mouseX >= x && mouseX < x + MAP_NODE_W && mouseY >= y && mouseY < y + MAP_NODE_H;
            boolean sel = row.id().equals(selectedCodexMapId);
            if (hover) hoveredRow = row;

            int bg = st == State.UNAVAILABLE ? TAB_IDLE
                : ready ? MILESTONE_GOLD_BACKGROUND
                : st == State.DONE ? COMPLETE_BACKGROUND
                : st == State.LOCKED ? NEUTRAL : CARD;
            int border = (hover || sel) ? AQUA
                : (row.shiny() && st != State.UNAVAILABLE) ? MILESTONE_GOLD
                : slot.anyOf() ? AQUA : (st == State.ACTIVE ? CARD_EDGE : OUTLINE);
            plate(ctx, x, y, x + MAP_NODE_W, y + MAP_NODE_H, border, hover || sel ? CARD_HOVER : bg);
            if (hover || sel) {
                ctx.fill(x - 2, y - 2, x + 5, y - 1, AQUA);
                ctx.fill(x - 2, y - 2, x - 1, y + 5, AQUA);
                ctx.fill(x + MAP_NODE_W - 5, y + MAP_NODE_H + 1, x + MAP_NODE_W + 2, y + MAP_NODE_H + 2, AQUA);
                ctx.fill(x + MAP_NODE_W + 1, y + MAP_NODE_H - 5, x + MAP_NODE_W + 2, y + MAP_NODE_H + 2, AQUA);
            }

            // Crisp 24x24 distinct pixel-art icon centered inside the medallion
            if (!host.icons().drawSized(ctx, row.id(), x + 8, y + 8, 24)) {
                ctx.drawText(font, row.shiny() ? "★" : "◆", x + 16, y + 16, AQUA, false);
            }
            // Status pip top-left (ALT / READY / DONE)
            int pipColor = ready ? MILESTONE_GOLD : st == State.DONE ? COMPLETE : field ? AQUA : st == State.ACTIVE ? CLAIM_BUTTON : HEADER_LINE;
            ctx.fill(x + 2, y + 2, x + 6, y + 6, pipColor);
        }

        ctx.disableScissor();

        // --- RIGHT: Live Pokédex Specimen Scanner ---
        Row focusRow = hoveredRow;
        if (focusRow == null && selectedCodexMapId != null) {
            Row cand = catalog.row(selectedCodexMapId);
            if (cand != null && mapSlotById.containsKey(cand.id())) focusRow = cand;
        }
        if (focusRow == null && !mapSlots.isEmpty()) focusRow = catalog.row(mapSlots.getFirst().id());

        if (sc.width() >= 90 && focusRow != null) {
            renderCodexScanner(ctx, sc, focusRow, mouseX, mouseY, host);
        }
    }

    private void renderCodexScanner(DrawContext ctx, Rect sc, Row row, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        State st = atlas.state(row.id());
        boolean ready = atlas.isReady(row);
        boolean field = atlas.isFieldRoute(row.id());
        boolean linked = row.reward() != null && !row.node().separatePayout();

        plate(ctx, sc.left(), sc.top(), sc.right(), sc.bottom(), row.shiny() ? MILESTONE_GOLD : AQUA, CARD);
        ctx.fill(sc.left() + 1, sc.top() + 1, sc.right() - 1, sc.top() + 13, HEADER);
        String badge = row.shiny() ? "★ SHINY" : field ? translate("codex_alt_short") : st.name();
        ctx.drawText(font, trim(font, badge, sc.width() - 8), sc.left() + 4, sc.top() + 3,
            row.shiny() ? MILESTONE_GOLD_BACKGROUND : AQUA, false);

        int y = sc.top() + 16;
        int pSize = Math.min(54, Math.max(38, sc.width() - 24));
        int pX = sc.left() + (sc.width() - pSize) / 2;
        host.icons().drawPortrait(ctx, row.id(), pX, y, pSize, 0f, System.currentTimeMillis() - detailOpenedAtMs, reducedMotion);
        y += pSize + 5;

        int padX = sc.left() + 5;
        int w = sc.width() - 10;
        int btnTop = codexScannerActionBtn(sc).top() - 3;

        String title = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        for (OrderedText l : font.wrapLines(Text.literal(title), w)) {
            if (y + 9 > btnTop) break;
            ctx.drawText(font, l, padX, y, row.shiny() ? GOLD_INK : CARD_TEXT, false);
            y += 10;
        }
        y += 3;
        String desc = st == State.UNAVAILABLE ? atlas.localizedReason(row.id())
            : field ? atlas.localizedRouteObjective(row, es)
            : ClientAtlasState.localizedObjective(row, es);
        for (OrderedText l : font.wrapLines(Text.literal(desc), w)) {
            if (y + 9 > btnTop) break;
            ctx.drawText(font, l, padX, y, st == State.UNAVAILABLE ? CARD_MUTED : CLAIM_BUTTON, false);
            y += 10;
        }
        String hint = ClientAtlasState.localizedHint(row, es);
        if (!hint.isBlank() && y + 12 < btnTop) {
            y += 2;
            for (OrderedText l : font.wrapLines(Text.literal(hint), w)) {
                if (y + 9 > btnTop) break;
                ctx.drawText(font, l, padX, y, CARD_MUTED, false);
                y += 10;
            }
        }

        Rect btn = codexScannerActionBtn(sc);
        String label = ready ? translate("claim")
            : (linked && st != State.UNAVAILABLE) ? translate("legends_go_campaign")
            : (es ? "Ver ficha" : "Open entry");
        drawButton(ctx, font, btn, label, true, ready, mouseX, mouseY);
    }

    // -------------------------------------------------------------------------
    // Detail View (animated portrait, ALT badge, clickable prerequisites & claim)
    // -------------------------------------------------------------------------

    private void renderDetail(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, float delta, Host host) {
        TextRenderer font = host.font();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        Row row = catalog == null ? null : catalog.row(detailStack.peek());
        if (row == null) {
            detailStack.clear();
            return;
        }
        boolean es = host.isSpanish();
        ClientAtlasState atlas = host.atlas();

        Rect back = backButton(area);
        drawButton(ctx, font, back, "‹ " + translate("back"), true, false, mouseX, mouseY);
        drawButton(ctx, font, motionButton(area),
            translate(reducedMotion ? "codex_motion_off" : "codex_motion_on"), true, reducedMotion, mouseX, mouseY);
        String headerTitle = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        int titleMax = Math.max(20, motionButton(area).left() - back.right() - 10);
        ctx.drawText(font, trim(font, headerTitle, titleMax), back.right() + 6, back.top() + 5,
            row.shiny() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);

        Rect vp = listViewport(area, host);
        plate(ctx, vp.left(), vp.top(), vp.right(), vp.bottom(), row.shiny() ? MILESTONE_GOLD : OUTLINE, CARD);
        ensureDetail(host, vp.width());

        int scroll = scroll();
        long elapsed = Math.max(0L, System.currentTimeMillis() - detailOpenedAtMs);
        ctx.enableScissor(vp.left() + 1, vp.top() + 1, vp.right() - 1, vp.bottom() - 1);

        int portraitY = vp.top() + 7 - scroll;
        if (portraitY + 46 > vp.top() && portraitY < vp.bottom()) {
            host.icons().drawPortrait(ctx, row.id(), vp.left() + 8, portraitY, 44, delta, elapsed, reducedMotion);
        }

        for (DetailLine line : detailLines) {
            int sy = vp.top() + line.y - scroll;
            if (sy >= vp.bottom()) break;
            if (sy + LINE_HEIGHT <= vp.top()) continue;
            boolean linkHover = line.linkNodeId != null && vp.contains(mouseX, mouseY)
                && mouseY >= sy && mouseY < sy + LINE_HEIGHT && mouseX >= vp.left() + line.x && mouseX < vp.right() - 8;
            if (linkHover) {
                ctx.fill(vp.left() + line.x - 2, sy - 1, vp.right() - 8, sy + LINE_HEIGHT - 1, CARD_HOVER);
            }
            ctx.drawText(font, line.text, vp.left() + line.x, sy, linkHover ? TAB_SELECTED : line.color, false);
        }
        ctx.disableScissor();
        drawScrollbar(ctx, new Rect(scrollbarTrack.left(), vp.top(), scrollbarTrack.right(), vp.bottom()), area, host);

        Rect actionRect = detailActionButton(area);
        State st = atlas.state(row.id());
        boolean ready = atlas.isReady(row);
        boolean claimed = atlas.isClaimed(row.id());
        boolean pending = atlas.isPending(row.id());
        boolean linked = row.reward() != null && !row.node().separatePayout();
        if (row.reward() == null) {
            boolean gateDone = st == State.DONE;
            drawButton(ctx, font, actionRect, translate(gateDone ? "claimed" : st == State.UNAVAILABLE ? "legends_unavailable" : "in_progress"),
                false, gateDone, mouseX, mouseY);
        } else if (linked) {
            drawButton(ctx, font, actionRect, translate("legends_go_campaign"), true, true, mouseX, mouseY);
        } else {
            String key = pending ? "payout_pending"
                : claimed ? "claimed"
                : ready ? "claim"
                : st == State.DONE ? "claimed"
                : st == State.UNAVAILABLE ? (atlas.isUnverified(row.id()) ? "codex_unverified" : "legends_unavailable")
                : st == State.LOCKED ? "mission_locked" : "in_progress";
            drawButton(ctx, font, actionRect, translate(key), ready, ready, mouseX, mouseY);
        }
    }

    private void ensureDetail(Host host, int width) {
        String id = detailStack.peek();
        if (id == null) return;
        if (id.equals(builtDetailId) && width == builtDetailWidth) return;
        AtlasCatalog catalog = ClientAtlasState.catalog();
        Row row = catalog == null ? null : catalog.row(id);
        if (row == null) return;

        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        List<DetailLine> lines = new ArrayList<>();

        int sideX = 58;
        int sideWidth = Math.max(40, width - sideX - 10);
        int sideY = 8;
        String title = ClientAtlasState.localizedTitle(row, es);
        sideY = addWrapped(lines, font, Text.literal(title).formatted(Formatting.BOLD), sideX, sideY, sideWidth, CARD_TEXT, null);
        String chapterText = row.chapter();
        for (Chapter ch : catalog.chapters()) {
            if (ch.id().equals(row.chapter())) {
                chapterText = ClientAtlasState.localizedChapter(ch, es);
                break;
            }
        }
        sideY = addWrapped(lines, font, Text.literal(chapterText), sideX, sideY, sideWidth, CARD_MUTED, null);
        if (row.shiny()) {
            sideY = addWrapped(lines, font, Text.literal("★ " + translate("legends_shiny_badge")).formatted(Formatting.BOLD),
                sideX, sideY, sideWidth, GOLD_INK, null);
        }
        if (atlas.isFieldRoute(row.id())) {
            sideY = addWrapped(lines, font, Text.literal("◆ " + translate("codex_alt_badge")).formatted(Formatting.BOLD),
                sideX, sideY, sideWidth, TAB_SELECTED, null);
        }

        int fullX = 9;
        int fullWidth = Math.max(40, width - 18);
        int y = Math.max(58, sideY + 4);

        if (atlas.isPending(row.id())) {
            y = addWrapped(lines, font, Text.translatable("message.cobbleverse_challenges.mission_reward_pending"),
                fullX, y, fullWidth, GOLD_INK, null);
            y += 3;
        }
        State st = atlas.state(row.id());
        if (st == State.UNAVAILABLE) {
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_heading")).formatted(Formatting.BOLD),
                fullX, y, fullWidth, GOLD_INK, null);
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_detail", atlas.localizedReason(row.id()))),
                fullX, y, fullWidth, GOLD_INK, null);
            y += 3;
        }

        // Alternative Expedition objective (when Route.FIELD is active)
        if (atlas.isFieldRoute(row.id())) {
            Entry entry = atlas.routeEntry(row.id());
            y = addWrapped(lines, font, Text.literal(translate("codex_alt_heading")).formatted(Formatting.BOLD),
                fullX, y, fullWidth, TAB_SELECTED, null);
            if (entry != null) {
                y = addWrapped(lines, font, Text.literal(es ? entry.es() : entry.en()), fullX, y, fullWidth, CARD_TEXT, null);
                int cur = st == State.DONE ? entry.count() : atlas.partialAmount(row.id());
                y = addWrapped(lines, font, Text.literal(translate("codex_alt_progress", cur, entry.count())),
                    fullX, y, fullWidth, st == State.DONE ? COMPLETE : TAB_SELECTED, null);
            }
            y += 3;
        }

        // Original Objectives
        y = addWrapped(lines, font, Text.literal(translate("goals")).formatted(Formatting.BOLD), fullX, y, fullWidth, TAB_SELECTED, null);
        y = addWrapped(lines, font, Text.literal(ClientAtlasState.localizedObjective(row, es)), fullX, y, fullWidth, CARD_TEXT, null);
        for (Task task : row.tasks()) {
            boolean done = atlas.isTaskDone(task.sourceTask()) || st == State.DONE;
            String target = atlas.effectiveTarget(row, task);
            y = addWrapped(lines, font, Text.literal(formatTaskLine(task, target, done)), fullX, y, fullWidth,
                done ? COMPLETE : CARD_MUTED, null);
        }

        // Field notes / hint
        String hint = ClientAtlasState.localizedHint(row, es);
        if (!hint.isBlank()) {
            y += 3;
            y = addWrapped(lines, font, Text.literal(translate("legends_server_notes")).formatted(Formatting.BOLD),
                fullX, y, fullWidth, TAB_SELECTED, null);
            y = addWrapped(lines, font, Text.literal(hint), fullX, y, fullWidth, CARD_MUTED, null);
        }

        // Navigable prerequisites (including cross-region and all 67 gates)
        if (!row.requires().isEmpty()) {
            y += 3;
            String reqHeading = "any".equals(row.mode()) ? translate("legends_any_requirement") : translate("requirements");
            y = addWrapped(lines, font, Text.literal(reqHeading).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            y = addWrapped(lines, font, Text.literal(translate("legends_click_req")), fullX, y, fullWidth, CARD_MUTED, null);
            for (String reqId : row.requires()) {
                Row parent = catalog.row(reqId);
                boolean done = atlas.isCompleted(reqId);
                String label = parent == null ? reqId : ClientAtlasState.localizedTitle(parent, es);
                if (parent != null && parent.chapter() != null && !parent.chapter().equals(row.chapter()) && parent.id().startsWith("cv52_")) {
                    label = label + " [" + translate("codex_map_cross_region") + "]";
                }
                String prefix = (done ? "✓ " : "• ") + "› ";
                y = addWrapped(lines, font, Text.literal(prefix + label), fullX, y, fullWidth, done ? COMPLETE : GOLD_INK,
                    parent == null ? null : reqId);
            }
        }

        // Rewards section (never altered by visual tier or alternative mode)
        if (row.reward() != null) {
            y += 3;
            y = addWrapped(lines, font, Text.literal(translate("prizes")).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            if (!row.node().separatePayout()) {
                y = addWrapped(lines, font, Text.literal(translate("legends_linked_campaign")), fullX, y, fullWidth, TAB_SELECTED, null);
            } else {
                List<String> prizes = new ArrayList<>();
                if (row.reward().cobbleDollars() > 0) {
                    prizes.add(translate("reward_currency", host.money().format(row.reward().cobbleDollars())));
                }
                for (var stItem : row.reward().items()) {
                    Identifier itemId = Identifier.tryParse(stItem.item());
                    Item item = itemId == null ? null : Registries.ITEM.getOrEmpty(itemId).orElse(null);
                    prizes.add(stItem.count() + " × " + (item == null ? stItem.item() : item.getName().getString()));
                }
                for (var draw : row.reward().draws()) {
                    var table = catalog.table(draw.table());
                    int options = table == null ? 0 : table.rewards().size();
                    prizes.add(translate("legends_loot_draw", draw.table(), options));
                }
                String joined = prizes.isEmpty() ? translate("none") : String.join("  ·  ", prizes);
                y = addWrapped(lines, font, Text.literal(joined), fullX, y, fullWidth, CARD_TEXT, null);
            }
        }

        detailLines = List.copyOf(lines);
        detailContentHeight = y + 6;
        builtDetailId = id;
        builtDetailWidth = width;
    }

    private static String formatTaskLine(Task task, String effectiveTarget, boolean done) {
        StringBuilder sb = new StringBuilder();
        sb.append(done ? "✓ " : "• ");
        if (task.amount() > 1) sb.append(task.amount()).append("× ");
        sb.append(task.kind()).append(": ").append(effectiveTarget);
        if (task.shinyRequired()) sb.append(" [★]");
        if (!task.form().isEmpty()) sb.append(" [").append(task.form()).append("]");
        if (!task.typesAll().isEmpty()) sb.append(" ").append(task.typesAll());
        if (task.optional()) sb.append(" ").append(translate("legends_optional_task"));
        return sb.toString();
    }

    private static int addWrapped(List<DetailLine> out, TextRenderer font, Text text, int x, int y,
                                  int width, int color, String linkNodeId) {
        for (OrderedText line : font.wrapLines(text, Math.max(1, width))) {
            out.add(new DetailLine(line, x, y, color, linkNodeId));
            y += LINE_HEIGHT;
        }
        return y + 1;
    }

    // -------------------------------------------------------------------------
    // Input Handling (List, Interactive Region Map drag/click, Detail navigation)
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button, Rect area, Host host) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT && button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return false;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (subTabRect(area, 0).contains(mx, my)) { section = Section.CODEX; host.playClick(); return true; }
            if (subTabRect(area, 1).contains(mx, my)) { section = Section.CHRONICLES; host.playClick(); return true; }
            if (subTabRect(area, 2).contains(mx, my)) { section = Section.ARCHIVE; host.playClick(); return true; }
        }
        Rect inner = innerArea(area);
        if (section != Section.CODEX) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                if (section == Section.CHRONICLES && chroniclesView.inDetail()) {
                    chroniclesView.reset();
                    host.playClick();
                } else {
                    section = Section.CODEX;
                    host.playClick();
                }
                return true;
            }
            return chroniclesView.mouseClicked(mx, my, button, inner, section == Section.ARCHIVE, host, codexId -> {
                section = Section.CODEX;
                openDetail(codexId, host);
            });
        }
        area = inner;
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (!detailStack.isEmpty()) popDetail(host);
            else host.closeCodex();
            return true;
        }

        if (motionButton(area).contains(mx, my)) {
            reducedMotion = !reducedMotion;
            host.playClick();
            return true;
        }

        if (inDetail()) {
            if (backButton(area).contains(mx, my)) {
                popDetail(host);
                return true;
            }
            AtlasCatalog catalog = ClientAtlasState.catalog();
            Row row = catalog == null ? null : catalog.row(detailStack.peek());
            if (row != null && detailActionButton(area).contains(mx, my)) {
                if (row.reward() != null && !row.node().separatePayout()) {
                    host.openCampaignMission(row.relatedCampaign());
                    host.playClick();
                } else if (host.atlas().isReady(row)) {
                    ClientChallengeState.requestAtlasClaim(row.id());
                    host.playClick();
                }
                return true;
            }
            Rect vp = listViewport(area, host);
            if (vp.contains(mx, my)) {
                int scroll = scroll();
                for (DetailLine line : detailLines) {
                    if (line.linkNodeId == null) continue;
                    int sy = vp.top() + line.y - scroll;
                    if (my >= sy && my < sy + LINE_HEIGHT && mx >= vp.left() + line.x && mx < vp.right() - 8) {
                        openDetail(line.linkNodeId, host);
                        return true;
                    }
                }
            }
            return true;
        }

        // Top controls
        if (backButton(area).contains(mx, my)) {
            host.closeCodex();
            return true;
        }
        if (viewModeButton(area).contains(mx, my)) {
            mapMode = !mapMode;
            searchFocused = false;
            draggingMap = false;
            if (mapMode && chapterFilter < 0) chapterFilter = 0;
            mapScrollX = 0;
            mapScrollY = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        AtlasCatalog catalog = ClientAtlasState.catalog();
        int chapterCount = catalog == null ? 0 : catalog.chapters().size();
        if (prevChapterButton(area).contains(mx, my) && chapterCount > 0) {
            if (mapMode) {
                chapterFilter = chapterFilter <= 0 ? chapterCount - 1 : chapterFilter - 1;
                mapScrollX = 0;
                mapScrollY = 0;
            } else {
                chapterFilter = chapterFilter <= -1 ? chapterCount - 1 : chapterFilter - 1;
                listScroll = 0;
            }
            refresh(host);
            host.playClick();
            return true;
        }
        if (nextChapterButton(area).contains(mx, my) && chapterCount > 0) {
            if (mapMode) {
                chapterFilter = chapterFilter >= chapterCount - 1 ? 0 : chapterFilter + 1;
                mapScrollX = 0;
                mapScrollY = 0;
            } else {
                chapterFilter = chapterFilter >= chapterCount - 1 ? -1 : chapterFilter + 1;
                listScroll = 0;
            }
            refresh(host);
            host.playClick();
            return true;
        }
        if (showCharterBanner(host) && charterButton(area).contains(mx, my)) {
            ClientChallengeState.requestAtlasAccept();
            host.playClick();
            return true;
        }

        if (mapMode) {
            // Check Region Gates bar clicks
            if (!mapGates.isEmpty() && catalog != null && mapGatesBar(area, host).contains(mx, my)) {
                Rect gbar = mapGatesBar(area, host);
                TextRenderer font = host.font();
                boolean es = host.isSpanish();
                int x = gbar.left() + 4 + font.getWidth(translate("codex_map_gates", mapGates.size()) + ":") + 4;
                for (String gateId : mapGates) {
                    Row gate = catalog.row(gateId);
                    if (gate == null) continue;
                    State gs = host.atlas().state(gateId);
                    String label = (gs == State.DONE ? "✓ " : "• ") + trim(font, ClientAtlasState.localizedTitle(gate, es), 78);
                    int w = font.getWidth(label) + 8;
                    if (x + w > gbar.right() - 2) break;
                    if (mx >= x && mx < x + w) {
                        openDetail(gateId, host);
                        return true;
                    }
                    x += w + 3;
                }
                return true;
            }
            Rect vp = listViewport(area, host);
            Rect sc = codexScannerPanel(vp);
            if (sc.width() >= 90 && codexScannerActionBtn(sc).contains(mx, my) && catalog != null) {
                Row focusRow = selectedCodexMapId != null ? catalog.row(selectedCodexMapId) : null;
                if (focusRow == null && !mapSlots.isEmpty()) focusRow = catalog.row(mapSlots.getFirst().id());
                if (focusRow != null) {
                    if (host.atlas().isReady(focusRow)) {
                        ClientChallengeState.requestAtlasClaim(focusRow.id());
                        host.playClick();
                    } else if (focusRow.reward() != null && !focusRow.node().separatePayout()
                            && host.atlas().state(focusRow.id()) != State.UNAVAILABLE) {
                        host.openCampaignMission(focusRow.relatedCampaign());
                        host.playClick();
                    } else {
                        openDetail(focusRow.id(), host);
                    }
                    return true;
                }
            }
            if (codexMapCanvas(vp).contains(mx, my)) {
                draggingMap = true;
                mapDraggedMoved = false;
                dragStartX = mx;
                dragStartY = my;
                dragOriginScrollX = mapScrollX;
                dragOriginScrollY = mapScrollY;
                return true;
            }
            return false;
        }

        // List mode filter controls
        searchFocused = searchBox(area).contains(mx, my);
        if (searchFocused && !searchQuery.isEmpty() && mx >= searchBox(area).right() - 14) {
            searchQuery = "";
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (stateToggle(area).contains(mx, my)) {
            stateFilterIdx = (stateFilterIdx + 1) % STATE_CYCLE.length;
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (tierToggle(area).contains(mx, my)) {
            tierFilterIdx = (tierFilterIdx + 1) % TIER_CYCLE.length;
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (shinyToggle(area).contains(mx, my)) {
            shinyOnly = !shinyOnly;
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }

        Rect vp = listViewport(area, host);
        if (vp.contains(mx, my)) {
            int index = ((int) my - vp.top() + scroll()) / ROW_HEIGHT;
            if (index >= 0 && index < filteredRows.size()) {
                int y = vp.top() + index * ROW_HEIGHT - scroll();
                if (my >= y && my < y + CARD_HEIGHT) {
                    Row row = filteredRows.get(index);
                    Rect btn = cardClaimButton(vp, y);
                    if (btn.contains(mx, my)) {
                        if (host.atlas().isReady(row)) {
                            ClientChallengeState.requestAtlasClaim(row.id());
                            host.playClick();
                            return true;
                        }
                        if (!row.node().separatePayout() && host.atlas().state(row.id()) != State.UNAVAILABLE) {
                            host.openCampaignMission(row.relatedCampaign());
                            host.playClick();
                            return true;
                        }
                    }
                    openDetail(row.id(), host);
                    return true;
                }
            }
        }
        return false;
    }

    boolean mouseDragged(double mx, double my, int button, Rect area, Host host) {
        Rect inner = innerArea(area);
        if (section == Section.CHRONICLES) return chroniclesView.mouseDragged(mx, my, button, inner);
        if (section != Section.CODEX) return false;
        area = inner;
        if (!mapMode || !detailStack.isEmpty() || !draggingMap || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        double dx = mx - dragStartX;
        double dy = my - dragStartY;
        if (dx * dx + dy * dy > 16.0) mapDraggedMoved = true;
        setMapScrollX(dragOriginScrollX - (int) Math.round(dx), area, host);
        setScroll(dragOriginScrollY - (int) Math.round(dy), area, host);
        return true;
    }

    boolean mouseReleased(double mx, double my, int button, Rect area, Host host) {
        Rect inner = innerArea(area);
        if (section == Section.CHRONICLES) return chroniclesView.mouseReleased(mx, my, button, inner, host);
        if (section != Section.CODEX) return false;
        area = inner;
        if (!draggingMap || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        draggingMap = false;
        if (mapMode && detailStack.isEmpty() && !mapDraggedMoved) {
            Rect mc = codexMapCanvas(listViewport(area, host));
            if (mc.contains(mx, my)) {
                for (Slot slot : mapSlots) {
                    int x = mc.left() + MAP_PAD + slot.column() * (MAP_NODE_W + MAP_COL_GAP) - mapScrollX;
                    int y = mc.top() + MAP_PAD + slot.row() * (MAP_NODE_H + MAP_ROW_GAP) - mapScrollY;
                    if (mx >= x && mx < x + MAP_NODE_W && my >= y && my < y + MAP_NODE_H) {
                        if (slot.id().equals(selectedCodexMapId)) {
                            openDetail(slot.id(), host);
                        } else {
                            selectedCodexMapId = slot.id();
                            host.playClick();
                        }
                        return true;
                    }
                }
            }
        }
        return true;
    }

    boolean mouseScrolled(double mx, double my, double verticalAmount, boolean shiftDown, Rect area, Host host) {
        Rect inner = innerArea(area);
        if (section != Section.CODEX) {
            return chroniclesView.mouseScrolled(mx, my, verticalAmount, inner, section == Section.ARCHIVE);
        }
        if (shiftDown && verticalAmount != 0) {
            scrollMapX(-(int) Math.round(verticalAmount * 36), inner, host);
        } else if (verticalAmount != 0) {
            setScroll(scroll() - (int) Math.round(verticalAmount * 29), inner, host);
        }
        return true;
    }

    boolean keyPressed(int keyCode, Rect area, Host host) {
        Rect inner = innerArea(area);
        if (section == Section.CHRONICLES) {
            if (chroniclesView.keyPressed(keyCode, inner, host)) return true;
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                host.closeCodex();
                return true;
            }
            return false;
        }
        if (section == Section.ARCHIVE) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                host.closeCodex();
                return true;
            }
            return false;
        }
        area = inner;
        if (searchFocused && detailStack.isEmpty() && !mapMode) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) { searchFocused = false; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchQuery.isEmpty()) {
                    searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                    listScroll = 0;
                    refresh(host);
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) { searchFocused = false; return true; }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!detailStack.isEmpty()) popDetail(host);
            else host.closeCodex();
            return true;
        }
        if (mapMode && detailStack.isEmpty()) {
            if (keyCode == GLFW.GLFW_KEY_LEFT) { setMapScrollX(mapScrollX - 48, area, host); return true; }
            if (keyCode == GLFW.GLFW_KEY_RIGHT) { setMapScrollX(mapScrollX + 48, area, host); return true; }
        }
        return false;
    }

    boolean charTyped(char chr, Host host) {
        if (section == Section.CHRONICLES) return chroniclesView.charTyped(chr);
        if (section != Section.CODEX) return false;
        if (!searchFocused || !detailStack.isEmpty() || mapMode) return false;
        if (Character.isISOControl(chr) || searchQuery.length() >= 48) return true;
        searchQuery += chr;
        listScroll = 0;
        refresh(host);
        return true;
    }

    private void openDetail(String nodeId, Host host) {
        detailStack.push(nodeId);
        detailScroll = 0;
        builtDetailId = null;
        searchFocused = false;
        draggingMap = false;
        detailOpenedAtMs = System.currentTimeMillis();
        host.playClick();
    }

    private void popDetail(Host host) {
        if (!detailStack.isEmpty()) detailStack.pop();
        detailScroll = 0;
        builtDetailId = null;
        detailOpenedAtMs = System.currentTimeMillis();
        host.playClick();
    }

    // -------------------------------------------------------------------------
    // Shared Daily Quest 1.2.0 Drawing Primitives
    // -------------------------------------------------------------------------

    private static Tier visualTier(String name) {
        return switch (name) {
            case "easy" -> Tier.EASY;
            case "normal" -> Tier.NORMAL;
            case "hard" -> Tier.HARD;
            case "elite" -> Tier.ELITE;
            default -> Tier.UNKNOWN;
        };
    }

    private static void drawHLine(DrawContext ctx, int x1, int x2, int y, int color) {
        ctx.fill(Math.min(x1, x2), y, Math.max(x1, x2) + 1, y + 1, color);
    }

    private static void drawVLine(DrawContext ctx, int x, int y1, int y2, int color) {
        ctx.fill(x, Math.min(y1, y2), x + 1, Math.max(y1, y2) + 1, color);
    }

    private void drawScrollbar(DrawContext ctx, Rect track, Rect area, Host host) {
        int max = maxScroll(area, host);
        if (max <= 0) return;
        int h = track.height();
        int thumbH = Math.min(h, Math.max(12, h * h / Math.max(1, h + max)));
        int thumbTop = track.top() + (h - thumbH) * scroll() / Math.max(1, max);
        ctx.fill(track.left(), track.top(), track.right(), track.bottom(), OUTLINE);
        ctx.fill(track.left(), thumbTop, track.right(), thumbTop + thumbH, AQUA);
    }

    private static void drawButton(DrawContext ctx, TextRenderer font, Rect r, String label,
                                   boolean enabled, boolean selected, int mx, int my) {
        int fill = selected ? TAB_SELECTED : enabled && r.contains(mx, my) ? CLAIM_HOVER : HEADER;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), OUTLINE, fill);
        String cap = trim(font, label, r.width() - 6);
        ctx.drawText(font, cap, r.left() + (r.width() - font.getWidth(cap)) / 2, r.top() + (r.height() - 8) / 2,
            selected ? AQUA : enabled ? WHITE : DISPLAY_MUTED, false);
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

    private static String trim(TextRenderer font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.getWidth(text) <= maxWidth) return text;
        String ellipsis = "…";
        int rem = maxWidth - font.getWidth(ellipsis);
        return rem > 0 ? font.trimToWidth(text, rem) + ellipsis : "";
    }

    private record DetailLine(OrderedText text, int x, int y, int color, String linkNodeId) {}
}

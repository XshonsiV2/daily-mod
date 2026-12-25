package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.LivingAtlasRenderer.*;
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
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.CodexMapLayout;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.MapNode;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ScreenRect;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportState;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import java.text.NumberFormat;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Daily Quest 1.3.5 — The Living Atlas dedicated Legendary Codex, Chronicles & Archive view.
 *
 * Uses the full Pokédex interior (dedicated 2-row header matching the Galar artistic reference:
 *   Row 1: [Book Icon] Códice Legendario | [Códice (294)] [Crónicas (160)] [Archivo] | [×]
 *   Row 2: [‹ Volver] | [‹ Región ›] | [Progress Bar + done/total] | [🔍] [Lista/Mapa]
 *   Main Area (~83% usable height): ~72% full-bleed regional pixel-art map + ~28% interactive right-hand Inspector)
 *
 * Strictly preserves Daily Quest 1.2.0 QuestTheme colors, all 294 Codex quests, all 160 Chronicles,
 * all 67 gates, and server-authoritative progression & claims.
 */
final class LegendsCodexView {
    private static final int ROW_HEIGHT = 46;
    private static final int CARD_HEIGHT = 42;
    private static final int LINE_HEIGHT = 11;

    private static final State[] STATE_CYCLE = {null, State.ACTIVE, State.DONE, State.LOCKED, State.UNAVAILABLE};
    private static final String[] TIER_CYCLE = {"", "easy", "normal", "hard", "elite"};

    private static final Map<String, RegionPlan> CODEX_PLAN_CACHE = new ConcurrentHashMap<>();

    private enum Section { CODEX, CHRONICLES, ECHOES, ARCHIVE }

    private final Deque<String> detailStack = new ArrayDeque<>();
    private final ChroniclesView chroniclesView = new ChroniclesView();
    private final EchoesView echoesView = new EchoesView();
    private final CodexMapLayout codexCamera = new CodexMapLayout();

    private Section section = Section.CODEX;
    private boolean mapMode = true;
    private boolean showMapFilters = false;
    private boolean showMinimap = false;
    private boolean reducedMotion = false;
    private int chapterFilter = 0; // 0..9 specific region (or -1 for All in List mode)
    private int stateFilterIdx = 0;
    private int tierFilterIdx = 0;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private boolean shinyOnly = false;
    private int listScroll = 0;
    private int detailScroll = 0;
    private int inspectorScroll = 0;

    // Map drag & stable selection state
    private boolean draggingMap = false;
    private boolean mapDraggedMoved = false;
    private double lastDragX = 0;
    private double lastDragY = 0;
    private String pinnedCodexMapId = null;
    private String lastShownCodexMapId = null;
    private long focusChangedAtMs = 0L;
    private long detailOpenedAtMs = 0L;

    // Precomputed caches (never rebuilt per frame)
    private Map<String, Labels> cachedLabels = Map.of();
    private boolean labelsSpanish;
    private List<Row> filteredRows = List.of();
    private Set<String> filteredIdSet = Set.of();
    private List<Slot> mapSlots = List.of();
    private Map<String, Slot> mapSlotById = Map.of();
    private List<String> mapGates = List.of();
    private List<DetailLine> detailLines = List.of();
    private int detailContentHeight;
    private String builtDetailId;
    private int builtDetailWidth;

    // Clickable prerequisite hits inside right-hand Side Inspector
    private final List<ReqHit> inspectorReqHits = new ArrayList<>();
    private record ReqHit(Rect rect, String reqId) {}

    interface Host {
        TextRenderer font();
        NumberFormat money();
        AtlasIcons icons();
        ClientAtlasState atlas();
        boolean isSpanish();
        void playClick();
        void drawBookIcon(DrawContext ctx, int x, int y);
        void closeScreen();
        void closeCodex();
        void openCampaignMission(String campaignMissionId);
    }

    static void clearCaches() {
        CODEX_PLAN_CACHE.clear();
        ChroniclesView.clearCaches();
        EchoesView.clearCaches();
    }

    void reset() {
        detailStack.clear();
        chroniclesView.reset();
        searchFocused = false;
        draggingMap = false;
        detailScroll = 0;
        inspectorScroll = 0;
        builtDetailId = null;
    }

    boolean inDetail() {
        return section == Section.CHRONICLES ? chroniclesView.inDetail() : !detailStack.isEmpty();
    }

    boolean isSearchFocused() {
        if (section == Section.CHRONICLES) return chroniclesView.isSearchFocused();
        if (section == Section.ARCHIVE) return false;
        return searchFocused && !inDetail();
    }

    private int activeRegionIndex() {
        AtlasCatalog cat = ClientAtlasState.catalog();
        int count = cat == null ? 10 : Math.max(1, cat.chapters().size());
        return chapterFilter < 0 ? 0 : Math.floorMod(chapterFilter, count);
    }

    void refresh(Host host) {
        AtlasCatalog catalog = ClientAtlasState.catalog();
        CodexGuide guide = ClientAtlasState.guide();
        ClientAtlasState atlas = host.atlas();
        if (catalog == null || guide == null) {
            filteredRows = List.of();
            filteredIdSet = Set.of();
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
        Set<String> idSet = new HashSet<>(matchedIds.size());
        for (String id : matchedIds) {
            Row r = catalog.row(id);
            if (r != null) {
                rows.add(r);
                idSet.add(id);
            }
        }
        filteredRows = List.copyOf(rows);
        filteredIdSet = Set.copyOf(idSet);

        String mapRegion = !regionId.isEmpty() ? regionId : (chapters.isEmpty() ? "" : chapters.getFirst().id());
        if (!mapRegion.isEmpty()) {
            List<Slot> slots = guide.layout(mapRegion);
            Map<String, Slot> byId = new HashMap<>(slots.size());
            LinkedHashSet<String> gates = new LinkedHashSet<>();
            for (Slot s : slots) {
                byId.put(s.id(), s);
                for (String parent : s.incoming()) {
                    if (parent.startsWith("gate52_")) gates.add(parent);
                }
            }
            mapSlots = slots;
            mapSlotById = Map.copyOf(byId);
            mapGates = List.copyOf(gates);
        } else {
            mapSlots = List.of();
            mapSlotById = Map.of();
            mapGates = List.of();
        }
        builtDetailId = null;
    }

    private RegionPlan codexPlanFor(String regionId, List<Slot> slots) {
        return CODEX_PLAN_CACHE.computeIfAbsent(regionId, id -> CodexMapLayout.buildForCodex(id, slots));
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
    // Dedicated 2-Row Codex Header Geometry (matches Galar mockup cleanly!)
    // -------------------------------------------------------------------------

    private Rect row1Rect(Rect area) {
        return new Rect(area.left(), area.top(), area.right(), area.top() + 21);
    }

    private Rect closeXBtn(Rect area) {
        Rect r1 = row1Rect(area);
        return new Rect(r1.right() - 19, r1.top() + 1, r1.right(), r1.bottom() - 1);
    }

    static int[] computeTopTabWidths(int maxTabsW, int[] labelWidths) {
        int n = labelWidths.length;
        int gaps = Math.max(0, n - 1) * 2;
        int avail = Math.max(n * 24, maxTabsW - gaps);
        int[] widths = new int[n];
        for (int pad : new int[]{10, 8, 6, 4}) {
            int sum = 0;
            for (int i = 0; i < n; i++) {
                widths[i] = labelWidths[i] + pad;
                sum += widths[i];
            }
            if (sum <= avail) return widths;
        }
        int sum = 0;
        for (int w : widths) sum += w;
        int used = 0;
        for (int i = 0; i < n; i++) {
            widths[i] = (i == n - 1)
                ? Math.max(18, avail - used)
                : Math.max(18, widths[i] * avail / Math.max(1, sum));
            used += widths[i];
        }
        return widths;
    }

    private Rect[] topSectionTabs(Rect area, TextRenderer font) {
        Rect r1 = row1Rect(area);
        int closeL = closeXBtn(area).left() - 4;
        String[] labels = {
            translate("chronicle_tab_codex"),
            translate("chronicle_tab_chronicles"),
            translate("echoes140_tab_echoes"),
            translate("chronicle_tab_archive")
        };
        int[] labelW = new int[4];
        for (int i = 0; i < 4; i++) {
            labelW[i] = font == null ? 64 : font.getWidth(labels[i]);
        }
        int minLeftReserve = r1.left() + 26;
        int maxTabsW = Math.max(140, closeL - minLeftReserve);
        int[] w = computeTopTabWidths(maxTabsW, labelW);
        int totalW = w[0] + w[1] + w[2] + w[3] + 6;
        int x = closeL - totalW;
        Rect[] tabs = new Rect[4];
        for (int i = 0; i < 4; i++) {
            tabs[i] = new Rect(x, r1.top() + 1, x + w[i], r1.bottom() - 1);
            x += w[i] + 2;
        }
        return tabs;
    }

    private Rect hudToggleBtn(Rect area) {
        Rect r2 = row2Rect(area);
        return new Rect(r2.right() - 56, r2.top(), r2.right(), r2.bottom());
    }

    private Rect row2Rect(Rect area) {
        return new Rect(area.left(), area.top() + 24, area.right(), area.top() + 41);
    }

    private Rect backBtn(Rect area) {
        Rect r2 = row2Rect(area);
        return new Rect(r2.left(), r2.top(), r2.left() + 50, r2.bottom());
    }

    private Rect viewModeBtn(Rect area) {
        Rect r2 = row2Rect(area);
        int w = Math.min(44, Math.max(34, area.width() / 10));
        return new Rect(r2.right() - w, r2.top(), r2.right(), r2.bottom());
    }

    private Rect filterToggleBtn(Rect area) {
        Rect r2 = row2Rect(area);
        int r = viewModeBtn(area).left() - 3;
        return new Rect(r - 18, r2.top(), r, r2.bottom());
    }

    private Rect regionBox(Rect area) {
        Rect r2 = row2Rect(area);
        int left = backBtn(area).right() + 6;
        int w = Math.min(144, Math.max(84, area.width() * 30 / 100));
        return new Rect(left, r2.top(), left + w, r2.bottom());
    }

    private Rect prevRegionBtn(Rect area) {
        Rect rb = regionBox(area);
        return new Rect(rb.left(), rb.top(), rb.left() + 14, rb.bottom());
    }

    private Rect nextRegionBtn(Rect area) {
        Rect rb = regionBox(area);
        return new Rect(rb.right() - 14, rb.top(), rb.right(), rb.bottom());
    }

    private Rect progressArea(Rect area) {
        Rect r2 = row2Rect(area);
        int left = regionBox(area).right() + 8;
        int right = filterToggleBtn(area).left() - 6;
        return new Rect(left, r2.top(), Math.max(left, right), r2.bottom());
    }

    private Rect mainWorkspace(Rect area) {
        int top = section == Section.ARCHIVE ? area.top() + 44 : area.top() + 44;
        return new Rect(area.left(), top, area.right(), area.bottom());
    }

    // List-mode filter row (inside mainWorkspace)
    private Rect listFilterRow(Rect main) {
        return new Rect(main.left(), main.top(), main.right(), main.top() + 17);
    }

    private Rect listShinyBtn(Rect row) {
        int w = Math.min(54, Math.max(38, row.width() / 7));
        return new Rect(row.right() - w, row.top(), row.right(), row.bottom());
    }

    private Rect listTierBtn(Rect row) {
        int w = Math.min(50, Math.max(36, row.width() / 8));
        int r = listShinyBtn(row).left() - 2;
        return new Rect(r - w, row.top(), r, row.bottom());
    }

    private Rect listStateBtn(Rect row) {
        int w = Math.min(52, Math.max(38, row.width() / 8));
        int r = listTierBtn(row).left() - 2;
        return new Rect(r - w, row.top(), r, row.bottom());
    }

    private Rect listSearchBox(Rect row) {
        return new Rect(row.left(), row.top(), Math.max(row.left() + 44, listStateBtn(row).left() - 3), row.bottom());
    }

    // Map overlay filter strip (only shown when user toggles [🔍])
    private Rect mapFilterBar(Rect mc) {
        return new Rect(mc.left() + 6, mc.top() + 5, mc.right() - 6, mc.top() + 22);
    }

    private Rect mapMotionBtn(Rect bar) {
        return new Rect(bar.right() - 28, bar.top(), bar.right(), bar.bottom());
    }

    private Rect mapShinyBtn(Rect bar) {
        int r = mapMotionBtn(bar).left() - 2;
        return new Rect(r - 22, bar.top(), r, bar.bottom());
    }

    private Rect mapStateBtn(Rect bar) {
        int r = mapShinyBtn(bar).left() - 2;
        return new Rect(r - 44, bar.top(), r, bar.bottom());
    }

    private Rect mapSearchBox(Rect bar) {
        return new Rect(bar.left(), bar.top(), Math.max(bar.left() + 36, mapStateBtn(bar).left() - 2), bar.bottom());
    }

    private Rect inspectorPrimaryBtn(Rect sc) {
        return new Rect(sc.left() + 6, sc.bottom() - 25, sc.right() - 6, sc.bottom() - 5);
    }

    private Rect detailActionButton(Rect main) {
        return new Rect(main.left(), main.bottom() - 20, main.right(), main.bottom());
    }

    private Rect cardClaimButton(Rect vp, int y) {
        int w = Math.min(72, Math.max(50, vp.width() / 4));
        int right = vp.right() - 6;
        return new Rect(right - w, y + 23, right, y + 37);
    }

    private Rect listViewport(Rect area) {
        Rect main = mainWorkspace(area);
        if (!detailStack.isEmpty()) {
            return new Rect(main.left(), main.top() + 20, main.right(), main.bottom() - 24);
        }
        return new Rect(main.left(), listFilterRow(main).bottom() + 3, main.right(), main.bottom());
    }

    int maxScroll(Rect area, Host host) {
        Rect vp = listViewport(area);
        if (!detailStack.isEmpty()) {
            ensureDetail(host, vp.width());
            return Math.max(0, detailContentHeight - vp.height());
        }
        int total = filteredRows.isEmpty() ? 0 : filteredRows.size() * ROW_HEIGHT - (ROW_HEIGHT - CARD_HEIGHT);
        return Math.max(0, total - vp.height());
    }

    int scroll() {
        return !detailStack.isEmpty() ? detailScroll : listScroll;
    }

    void setScroll(int value, Rect area, Host host) {
        int clamped = Math.min(maxScroll(area, host), Math.max(0, value));
        if (!detailStack.isEmpty()) detailScroll = clamped;
        else listScroll = clamped;
    }

    // -------------------------------------------------------------------------
    // Rendering — Dedicated Living Atlas Chrome + Active Section
    // -------------------------------------------------------------------------

    void render(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, float delta, Host host) {
        drawEquippedFrameAccent(ctx, area, host.atlas().echoes().selectedFrame());
        renderDedicatedHeader(ctx, area, mouseX, mouseY, host);

        Rect main = mainWorkspace(area);
        if (section == Section.ECHOES) {
            echoesView.renderEchoes(ctx, main, mouseX, mouseY, host);
            return;
        }
        if (section == Section.ARCHIVE) {
            echoesView.renderExpandedArchive(ctx, main, mouseX, mouseY, chroniclesView, host);
            return;
        }
        if (section == Section.CHRONICLES) {
            chroniclesView.renderWorkspace(ctx, main, activeRegionIndex(), mapMode, showMapFilters, reducedMotion,
                mouseX, mouseY, delta, host);
            return;
        }
        if (!detailStack.isEmpty()) {
            renderDetail(ctx, area, scrollbarTrack, mouseX, mouseY, delta, host);
            return;
        }
        if (mapMode) {
            renderCodexMap(ctx, main, mouseX, mouseY, delta, host);
        } else {
            renderCodexList(ctx, area, scrollbarTrack, mouseX, mouseY, host);
        }
    }

    /** Applies optional unlockable decorative inner trim strictly within Daily Quest 1.2.0 QuestTheme colors. */
    private static void drawEquippedFrameAccent(DrawContext ctx, Rect area, String frameId) {
        if (frameId == null || "cos_frame_classic".equals(frameId)) return;
        int trimColor = switch (frameId) {
            case "cos_frame_brass" -> MILESTONE_GOLD;
            case "cos_frame_echo" -> AQUA;
            case "cos_frame_gold" -> MILESTONE_GOLD_BACKGROUND;
            default -> 0;
        };
        if (trimColor == 0) return;
        ctx.fill(area.left() - 2, area.top() - 2, area.right() + 2, area.top() - 1, trimColor);
        ctx.fill(area.left() - 2, area.bottom() + 1, area.right() + 2, area.bottom() + 2, trimColor);
    }

    private void renderDedicatedHeader(DrawContext ctx, Rect area, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        ChronicleCatalog chrCat = ClientAtlasState.chroniclesCatalog();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // --- ROW 1: [Book Icon] Códice Legendario | [Códice (294)] [Crónicas (160)] [Archivo] | [×] ---
        Rect r1 = row1Rect(area);
        plate(ctx, r1.left(), r1.top(), r1.right(), r1.bottom(), OUTLINE, HEADER);
        ctx.fill(r1.left() + 2, r1.bottom() - 2, r1.right() - 2, r1.bottom() - 1, HEADER_LINE);

        host.drawBookIcon(ctx, r1.left() + 4, r1.top() + 2);
        Rect[] sectionTabs = topSectionTabs(area, font);
        int titleMaxW = sectionTabs[0].left() - (r1.left() + 26);
        if (titleMaxW >= 24) {
            ctx.drawText(font, trim(font, translate("legends_codex"), titleMaxW), r1.left() + 24, r1.top() + 6, WHITE, false);
        }

        drawSectionTab(ctx, font, sectionTabs[0], translate("chronicle_tab_codex"), section == Section.CODEX, mouseX, mouseY);
        drawSectionTab(ctx, font, sectionTabs[1], translate("chronicle_tab_chronicles"), section == Section.CHRONICLES, mouseX, mouseY);
        drawSectionTab(ctx, font, sectionTabs[2], translate("echoes140_tab_echoes"), section == Section.ECHOES, mouseX, mouseY);
        drawSectionTab(ctx, font, sectionTabs[3], translate("chronicle_tab_archive"), section == Section.ARCHIVE, mouseX, mouseY);

        Rect xBtn = closeXBtn(area);
        drawTealActionBtn(ctx, font, xBtn, "×", true, false, mouseX, mouseY);

        // --- ROW 2: [‹ Volver] | [‹ Región ›] | [Progress Bar + done/total] | [🔍] [Lista/Mapa] ---
        Rect r2 = row2Rect(area);
        drawTealActionBtn(ctx, font, backBtn(area), "‹ " + translate("back"), true, false, mouseX, mouseY);

        if (section == Section.ECHOES || section == Section.ARCHIVE) {
            var esSnap = atlas.echoes();
            String sum;
            if (section == Section.ECHOES) {
                sum = "R" + esSnap.currentRank() + " · " + translate("echoes140_tab_echoes") + " "
                    + esSnap.completedEchoes().size() + "/20 · " + (es ? "Misterios " : "Mysteries ")
                    + esSnap.completedMysteries().size() + "/10 · " + (es ? "Reliquias " : "Relics ") + esSnap.relics().size() + "/20";
            } else {
                CodexGuide.Totals ct = atlas.totals("");
                int done = ct.completed() + atlas.chronicles().completed().size();
                sum = translate("atlas135_collection_pct", 100 * done / 454, done, 454);
            }
            Rect hudB = hudToggleBtn(area);
            ctx.drawText(font, trim(font, sum, hudB.left() - backBtn(area).right() - 14),
                backBtn(area).right() + 8, r2.top() + 5, AQUA, false);
            drawTealActionBtn(ctx, font, hudB, QuestHud.hudShortLabel(), true, QuestHud.isHudVisible(), mouseX, mouseY);
            return;
        }

        // Region selector [< Region >]
        Rect rb = regionBox(area);
        plate(ctx, rb.left(), rb.top(), rb.right(), rb.bottom(), OUTLINE, HEADER);
        drawTealActionBtn(ctx, font, prevRegionBtn(area), "‹", true, false, mouseX, mouseY);
        drawTealActionBtn(ctx, font, nextRegionBtn(area), "›", true, false, mouseX, mouseY);

        int regIdx = activeRegionIndex();
        String regionDisplay = translate("legends_all_chapters");
        int progDone = 0;
        int progTotal = 294;
        if (section == Section.CHRONICLES && chrCat != null && !chrCat.regions().isEmpty()) {
            var reg = chrCat.regions().get(Math.floorMod(regIdx, chrCat.regions().size()));
            regionDisplay = reg.displayName(es);
            progTotal = 16;
            for (var ce : chrCat.entriesForRegion(reg.id())) if (atlas.isChronicleCompleted(ce.id())) progDone++;
        } else if (catalog != null && !catalog.chapters().isEmpty()) {
            if (!mapMode && chapterFilter < 0) {
                Totals gt = atlas.totals("");
                progDone = gt.completed();
                progTotal = gt.all();
            } else {
                Chapter ch = catalog.chapters().get(regIdx);
                regionDisplay = shortRegionName(ch, es);
                Totals rt = atlas.totals(ch.id());
                progDone = rt.completed();
                progTotal = rt.all();
            }
        }
        int labelL = prevRegionBtn(area).right() + 2;
        int labelR = nextRegionBtn(area).left() - 2;
        String shownReg = trim(font, regionDisplay, labelR - labelL);
        ctx.drawText(font, shownReg, labelL + (labelR - labelL - font.getWidth(shownReg)) / 2, rb.top() + 5, AQUA, false);

        // Regional Progress Bar + Count (matches Galar mockup exact sleek recessed bar + "0/36")
        Rect pa = progressArea(area);
        if (pa.width() >= 48) {
            String countStr = progDone + "/" + progTotal;
            int cw = font.getWidth(countStr);
            int barRight = pa.right() - cw - 6;
            int barY = pa.top() + 5;
            if (barRight - pa.left() >= 24) {
                plate(ctx, pa.left(), barY, barRight, barY + 7, OUTLINE, HEADER);
                ctx.fill(pa.left() + 1, barY + 1, barRight - 1, barY + 2, HEADER_LINE);
                int fillW = progTotal > 0 ? (barRight - pa.left() - 2) * progDone / progTotal : 0;
                if (fillW > 0) {
                    ctx.fill(pa.left() + 1, barY + 1, pa.left() + 1 + fillW, barY + 6,
                        progDone == progTotal ? COMPLETE_BACKGROUND : AQUA);
                }
            }
            ctx.drawText(font, countStr, pa.right() - cw, pa.top() + 5, WHITE, false);
        }

        // Right controls: [🔍] filter toggle + [Lista/Mapa]
        drawTealActionBtn(ctx, font, filterToggleBtn(area), "?", true, showMapFilters || !searchQuery.isEmpty() || stateFilterIdx != 0 || shinyOnly, mouseX, mouseY);
        drawTealActionBtn(ctx, font, viewModeBtn(area), translate(mapMode ? "codex_view_list" : "codex_view_map"), true, mapMode, mouseX, mouseY);
    }

    private static void drawSectionTab(DrawContext ctx, TextRenderer font, Rect r, String label,
                                       boolean active, int mx, int my) {
        boolean hov = r.contains(mx, my);
        int edge = active ? AQUA : hov ? HEADER_LINE : OUTLINE;
        int fill = active ? TAB_SELECTED : hov ? TAB_HOVER : TAB_IDLE;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), OUTLINE, edge);
        ctx.fill(r.left() + 2, r.top() + 2, r.right() - 2, r.bottom() - 2, fill);
        String cap = trim(font, label, r.width() - 6);
        ctx.drawText(font, cap, r.left() + (r.width() - font.getWidth(cap)) / 2, r.top() + 6,
            active ? WHITE : DISPLAY_MUTED, false);
    }

    private static String shortRegionName(Chapter ch, boolean es) {
        String full = ClientAtlasState.localizedChapter(ch, es);
        int dot = full.indexOf('·');
        return dot > 0 ? full.substring(0, dot).trim() : full;
    }

    // -------------------------------------------------------------------------
    // Codex Interactive Living Atlas Map (72% full-bleed map + 28% Inspector)
    // -------------------------------------------------------------------------

    private void renderCodexMap(DrawContext ctx, Rect mainArea, int mouseX, int mouseY, float delta, Host host) {
        AtlasCatalog catalog = ClientAtlasState.catalog();
        if (catalog == null || catalog.chapters().isEmpty()) return;
        Chapter ch = catalog.chapters().get(activeRegionIndex());
        RegionPlan plan = codexPlanFor(ch.id(), mapSlots);

        Rect mc = mapCanvas(mainArea);
        Rect sc = inspectorPanel(mainArea);
        ViewportState cam = codexCamera.viewport("codex:" + ch.id());
        if (!cam.initialized) {
            cam.fitToViewport(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        }
        cam.clamp(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());

        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // Hit-test hover first for chain highlight + live preview
        boolean inMc = mc.contains(mouseX, mouseY) && !isOverMapControl(mc, showMinimap, mouseX, mouseY)
            && !(showMapFilters && mapFilterBar(mc).contains(mouseX, mouseY));
        Row hoveredRow = null;
        if (inMc) {
            for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
                ScreenRect sr = CodexMapLayout.toScreen(node, cam, mc.left(), mc.top());
                if (sr.contains(mouseX, mouseY)) {
                    hoveredRow = catalog.row(node.id());
                    break;
                }
            }
        }

        // Stable hover-preview + click-pinning (stays locked while moving cursor into right panel!)
        Row focusRow = resolveStableCodexFocus(catalog, hoveredRow, sc.contains(mouseX, mouseY));
        String focusId = focusRow == null ? null : focusRow.id();
        if (focusId != null && !focusId.equals(lastShownCodexMapId)) {
            lastShownCodexMapId = focusId;
            inspectorScroll = 0;
            focusChangedAtMs = System.currentTimeMillis();
        }
        Set<String> chain = CodexMapLayout.connectedChain(plan, focusId);
        boolean filterActive = !searchQuery.isBlank() || stateFilterIdx != 0 || tierFilterIdx != 0 || shinyOnly;
        boolean sealUnsigned = needsCharterSeal(atlas);

        // --- LEFT (~72%): Illustrated Full-Bleed Regional Map ---
        ctx.enableScissor(mc.left(), mc.top(), mc.right(), mc.bottom());
        Identifier mapTex = host.icons().regionalMap(ch.id());
        drawRegionalMapBackground(ctx, mc, mapTex, cam, plan.contentWidth(), plan.contentHeight());

        // 1. Thick dark-cased orthogonal connections strictly behind medallions
        drawOrthogonalConnections(ctx, mc, plan, cam, chain, atlas::isCompleted,
            id -> {
                Slot s = mapSlotById.get(id);
                return s != null && s.anyOf();
            }, reducedMotion);

        // 2. Viewport-culled Beveled Octagonal Medallions with dark name pills below
        for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
            Row row = catalog.row(node.id());
            if (row == null) continue;
            Slot slot = mapSlotById.get(node.id());
            ScreenRect sr = CodexMapLayout.toScreen(node, cam, mc.left(), mc.top());

            boolean hov = hoveredRow != null && row.id().equals(hoveredRow.id());
            boolean sel = row.id().equals(focusId);
            boolean field = atlas.isFieldRoute(row.id());
            boolean hasCross = slot != null && slot.incoming().stream().anyMatch(pid -> !plan.byId().containsKey(pid));
            boolean dimmed = filterActive && !filteredIdSet.contains(row.id());
            NodeStatus nst = resolveCodexNodeStatus(row, atlas, sealUnsigned);

            String label = ClientAtlasState.localizedTitle(row, es);
            drawOctagonalMedallion(ctx, font, sr, nst, sel, hov, row.shiny(), field, hasCross, dimmed, label,
                (c, ax, ay, asz) -> {
                    if (!host.icons().drawSized(c, row.id(), ax, ay, asz, false)) {
                        c.drawText(font, row.shiny() ? "★" : "◆", ax + asz / 3, ay + asz / 3, AQUA, false);
                    }
                }, reducedMotion);
        }

        // 3. Optional floating Search & Filter bar when toggled via [?]
        if (showMapFilters) {
            Rect bar = mapFilterBar(mc);
            plate(ctx, bar.left() - 2, bar.top() - 2, bar.right() + 2, bar.bottom() + 2, AQUA, 0xEE153542);
            Rect sb = mapSearchBox(bar);
            plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : HEADER_LINE, HEADER);
            String stxt = searchQuery.isEmpty() ? translate("legends_search_hint")
                : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
            ctx.drawText(font, trim(font, stxt, sb.width() - 12), sb.left() + 4, sb.top() + 5,
                searchQuery.isEmpty() ? DISPLAY_MUTED : WHITE, false);

            State st = STATE_CYCLE[stateFilterIdx];
            String stKey = st == null ? "codex_state_all" : switch (st) {
                case ACTIVE -> "codex_state_active";
                case DONE -> "codex_state_done";
                case LOCKED -> "codex_state_locked";
                case UNAVAILABLE -> "codex_state_unavailable";
            };
            drawTealActionBtn(ctx, font, mapStateBtn(bar), translate(stKey), true, st != null, mouseX, mouseY);
            drawTealActionBtn(ctx, font, mapShinyBtn(bar), "★", true, shinyOnly, mouseX, mouseY);
            drawTealActionBtn(ctx, font, mapMotionBtn(bar), reducedMotion ? "FX-" : "FX+", true, !reducedMotion, mouseX, mouseY);
        }

        // 4. Floating on-map controls ([+][-] bottom-left + [⊞][◎][↺][M] bottom-right + optional Minimap)
        drawMapOverlayControls(ctx, font, mc, showMinimap, mouseX, mouseY);
        if (showMinimap) {
            drawMinimap(ctx, mc, plan, cam, id -> {
                Row r = catalog.row(id);
                if (r != null && atlas.isReady(r)) return MILESTONE_GOLD_BACKGROUND;
                State s = atlas.state(id);
                return s == State.DONE ? COMPLETE : s == State.ACTIVE ? AQUA : DISPLAY_MUTED;
            });
        }
        ctx.disableScissor();

        // --- RIGHT (~28%): Interactive Scrollable Side Inspector Panel ---
        if (sc.width() >= 96 && focusRow != null) {
            renderCodexSideInspector(ctx, sc, focusRow, ch, mouseX, mouseY, delta, host, catalog);
        } else if (hoveredRow != null) {
            List<Text> tip = List.of(
                Text.literal((hoveredRow.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(hoveredRow, es)),
                Text.literal(statusExplanation(hoveredRow, atlas, es))
            );
            ctx.drawTooltip(font, tip, mouseX, mouseY);
        }
    }

    private Row resolveStableCodexFocus(AtlasCatalog catalog, Row hovered, boolean overInspector) {
        if (hovered != null) return hovered;
        if (overInspector && lastShownCodexMapId != null && mapSlotById.containsKey(lastShownCodexMapId)) {
            Row kept = catalog.row(lastShownCodexMapId);
            if (kept != null) return kept;
        }
        if (pinnedCodexMapId != null && mapSlotById.containsKey(pinnedCodexMapId)) {
            Row pinned = catalog.row(pinnedCodexMapId);
            if (pinned != null) return pinned;
        }
        if (!mapSlots.isEmpty()) return catalog.row(mapSlots.getFirst().id());
        return null;
    }

    private boolean needsCharterSeal(ClientAtlasState atlas) {
        return atlas.isAvailable() && !atlas.charterAccepted() && atlas.isEnabled(ClientAtlasState.CHARTER_GATE_ID);
    }

    private boolean rowBlockedBySeal(Row row, ClientAtlasState atlas) {
        if (!needsCharterSeal(atlas)) return false;
        if (row.requires().contains(ClientAtlasState.CHARTER_GATE_ID)) return true;
        State st = atlas.state(row.id());
        return st == State.LOCKED;
    }

    private NodeStatus resolveCodexNodeStatus(Row row, ClientAtlasState atlas, boolean sealUnsigned) {
        State st = atlas.state(row.id());
        if (atlas.isReady(row)) return NodeStatus.READY_REWARD;
        if (atlas.isClaimed(row.id())) return NodeStatus.CLAIMED;
        if (st == State.DONE) return NodeStatus.COMPLETED;
        if (st == State.UNAVAILABLE) {
            if (sealUnsigned && row.requires().contains(ClientAtlasState.CHARTER_GATE_ID)) return NodeStatus.NEEDS_SEAL;
            return atlas.isUnverified(row.id()) ? NodeStatus.UNVERIFIED_SPAWN : NodeStatus.MISSING_ADDON;
        }
        if (st == State.LOCKED) {
            return sealUnsigned && row.requires().contains(ClientAtlasState.CHARTER_GATE_ID)
                ? NodeStatus.NEEDS_SEAL : NodeStatus.LOCKED;
        }
        return atlas.partialAmount(row.id()) > 0 ? NodeStatus.IN_PROGRESS : NodeStatus.AVAILABLE;
    }

    private String statusExplanation(Row row, ClientAtlasState atlas, boolean es) {
        NodeStatus st = resolveCodexNodeStatus(row, atlas, needsCharterSeal(atlas));
        return switch (st) {
            case NEEDS_SEAL -> translate("atlas135_status_needs_seal");
            case LOCKED -> translate("mission_locked");
            case READY_REWARD -> translate("atlas135_status_ready");
            case CLAIMED -> translate("claimed");
            case COMPLETED -> translate("claimed");
            case MISSING_ADDON -> translate("atlas135_status_missing_addon");
            case UNVERIFIED_SPAWN -> translate("atlas135_status_unverified");
            case IN_PROGRESS -> translate("in_progress");
            case AVAILABLE -> atlas.isFieldRoute(row.id()) ? translate("atlas135_status_alt") : translate("atlas135_status_discovered");
            case UNKNOWN_SECRET -> translate("chronicle_secret_locked");
        };
    }

    private void renderCodexSideInspector(DrawContext ctx, Rect sc, Row row, Chapter ch,
                                          int mouseX, int mouseY, float delta, Host host, AtlasCatalog catalog) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        boolean ready = atlas.isReady(row);
        boolean field = atlas.isFieldRoute(row.id());
        boolean linked = row.reward() != null && !row.node().separatePayout();
        boolean sealAction = rowBlockedBySeal(row, atlas);
        NodeStatus nst = resolveCodexNodeStatus(row, atlas, needsCharterSeal(atlas));

        inspectorReqHits.clear();
        drawInspectorChrome(ctx, sc, row.shiny() || ready || sealAction);

        int padX = sc.left() + 7;
        int innerW = sc.width() - 14;
        int y = sc.top() + 6;

        // 1. Showcase the selected variant using the same asset as its map node.
        int artSz = Math.min(72, Math.max(48, sc.width() - 26));
        int artX = sc.left() + (sc.width() - artSz) / 2;
        long elapsed = Math.max(0L, System.currentTimeMillis() - focusChangedAtMs);
        if (!host.icons().drawShowcase(ctx, row.id(), artX, y, artSz, delta, elapsed, reducedMotion, false)) {
            Identifier fallback = host.icons().sealQuill();
            if (fallback != null) ctx.drawTexture(fallback, artX + 6, y + 6, artSz - 12, artSz - 12, 0f, 0f, 16, 16, 16, 16);
        }
        y += artSz + 4;

        // 2. Dark Name Banner Pill (exact Galar mockup style!)
        String title = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        drawNameBanner(ctx, font, padX - 1, y, innerW + 2, title, row.shiny());
        y += 20;

        // 3. Clear Status Row with icon (never bare vague "No disponible"!)
        String stLabel = statusExplanation(row, atlas, es);
        int stColor = switch (nst) {
            case READY_REWARD -> MILESTONE_GOLD_BACKGROUND;
            case CLAIMED, COMPLETED -> COMPLETE_BACKGROUND;
            case AVAILABLE, IN_PROGRESS -> AQUA;
            case MISSING_ADDON, UNVERIFIED_SPAWN -> MILESTONE_GOLD_BACKGROUND;
            default -> DISPLAY_MUTED;
        };
        String shownSt = trim(font, stLabel, innerW - 14);
        int stX = sc.left() + (sc.width() - font.getWidth(shownSt)) / 2;
        if (nst == NodeStatus.LOCKED || nst == NodeStatus.NEEDS_SEAL) {
            drawPixelLock(ctx, Math.max(padX, stX - 12), y - 1, nst == NodeStatus.NEEDS_SEAL ? MILESTONE_GOLD_BACKGROUND : DISPLAY_MUTED);
        }
        ctx.drawText(font, shownSt, stX, y, stColor, false);
        y += 14;

        // 4. Independent Scrollable Middle Details
        Rect btn = inspectorPrimaryBtn(sc);
        Rect body = new Rect(sc.left() + 4, y, sc.right() - 4, btn.top() - 4);
        int textW = Math.max(20, innerW - 5);
        if (body.height() > 16) {
            ctx.enableScissor(body.left(), body.top(), body.right(), body.bottom());
            int curY = body.top() + 1 - inspectorScroll;

            // Requirement Section ("Requisito" in AQUA, matching Galar mockup!)
            if (sealAction || !row.requires().isEmpty()) {
                String reqTitle = translate("atlas135_requirement");
                if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                    ctx.drawText(font, reqTitle, sc.left() + (sc.width() - 5 - font.getWidth(reqTitle)) / 2, curY, AQUA, false);
                }
                curY += 11;

                if (sealAction) {
                    String sealName = translate("atlas135_seal_required");
                    String sealTrim = trim(font, sealName, textW);
                    if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        ctx.drawText(font, sealTrim,
                            sc.left() + (sc.width() - 5 - font.getWidth(sealTrim)) / 2, curY, WHITE, false);
                    }
                    curY += 12;
                }
                for (String reqId : row.requires()) {
                    if (sealAction && ClientAtlasState.CHARTER_GATE_ID.equals(reqId)) continue;
                    Row parent = catalog.row(reqId);
                    boolean pDone = atlas.isCompleted(reqId);
                    String pLabel = (pDone ? "✓ " : "→ ") + (parent == null ? reqId : ClientAtlasState.localizedTitle(parent, es));
                    String trimmed = trim(font, pLabel, textW);
                    Rect hit = new Rect(padX, curY, padX + textW, curY + 10);
                    if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        boolean hovReq = body.contains(mouseX, mouseY) && hit.contains(mouseX, mouseY);
                        if (hovReq) ctx.fill(padX - 1, curY - 1, padX + textW + 1, curY + 9, TAB_HOVER);
                        ctx.drawText(font, trimmed, padX, curY, pDone ? COMPLETE_BACKGROUND : (hovReq ? AQUA : WHITE), false);
                        if (parent != null) inspectorReqHits.add(new ReqHit(hit, reqId));
                    }
                    curY += 11;
                }
                curY += 3;
            }

            // Missing addon / unverified explanation (always explains WHY!)
            if (nst == NodeStatus.MISSING_ADDON || nst == NodeStatus.UNVERIFIED_SPAWN) {
                String reason = atlas.localizedReason(row.id());
                if (!reason.isBlank()) {
                    curY = drawWrappedClipped(ctx, font, reason, padX, curY, textW, MILESTONE_GOLD_BACKGROUND, body.top(), body.bottom());
                    curY += 3;
                }
            }

            // Objective / Alternative Route + progress bar
            String obj = field ? atlas.localizedRouteObjective(row, es) : ClientAtlasState.localizedObjective(row, es);
            if (!obj.isBlank()) {
                curY = drawWrappedClipped(ctx, font, obj, padX, curY, textW, WHITE, body.top(), body.bottom());
                curY += 2;
            }
            if (field) {
                Entry re = atlas.routeEntry(row.id());
                if (re != null && re.count() > 1) {
                    int cur = atlas.isCompleted(row.id()) ? re.count() : atlas.partialAmount(row.id());
                    if (lineFitsVertically(curY, 5, body.top(), body.bottom())) {
                        ctx.fill(padX, curY, padX + textW, curY + 5, OUTLINE);
                        ctx.fill(padX + 1, curY + 1, padX + 1 + ((textW - 2) * cur / re.count()), curY + 4, AQUA);
                    }
                    curY += 8;
                    if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        ctx.drawText(font, cur + "/" + re.count(), padX, curY, AQUA, false);
                    }
                    curY += 10;
                }
            }

            // Field Hint / Narrative clue
            String hint = ClientAtlasState.localizedHint(row, es);
            if (!hint.isBlank()) {
                curY = drawWrappedClipped(ctx, font, hint, padX, curY, textW, DISPLAY_MUTED, body.top(), body.bottom());
                curY += 3;
            }

            // Rewards preview with currency & live item icons
            if (row.reward() != null && row.node().separatePayout()) {
                if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                    ctx.drawText(font, translate("prizes"), padX, curY, MILESTONE_GOLD_BACKGROUND, false);
                }
                curY += 10;
                if (row.reward().cobbleDollars() > 0) {
                    String cur = translate("reward_currency", host.money().format(row.reward().cobbleDollars()));
                    if (lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        ctx.drawText(font, trim(font, cur, textW), padX, curY, MILESTONE_GOLD_BACKGROUND, false);
                    }
                    curY += 10;
                }
                int ix = padX;
                boolean itemVis = lineFitsVertically(curY, 16, body.top(), body.bottom());
                for (var stItem : row.reward().items()) {
                    Identifier iid = Identifier.tryParse(stItem.item());
                    Item item = iid == null ? null : Registries.ITEM.getOrEmpty(iid).orElse(null);
                    if (item != null && ix + 18 <= padX + textW) {
                        if (itemVis) ctx.drawItemWithoutEntity(new ItemStack(item, stItem.count()), ix, curY);
                        ix += 18;
                    }
                }
                if (ix > padX) curY += 18;
            }

            int contentH = (curY + inspectorScroll) - body.top() + 2;
            int maxSc = computeInspectorMaxScroll(contentH, body.height());
            inspectorScroll = Math.max(0, Math.min(maxSc, inspectorScroll));
            ctx.disableScissor();
            drawMiniScrollbar(ctx, body, inspectorScroll, maxSc);
        }

        // 5. Primary CTA Button (Golden "[🪶 Firmar sello]" or "[★ Reclamar]" or Teal "[Abrir ficha completa]")
        if (sealAction) {
            drawGoldenActionBtn(ctx, font, btn, host.icons().sealQuill(), translate("atlas135_sign_seal"),
                btn.contains(mouseX, mouseY));
        } else if (ready) {
            drawGoldenActionBtn(ctx, font, btn, null, "★ " + translate("claim"), btn.contains(mouseX, mouseY));
        } else if (linked && atlas.state(row.id()) != State.UNAVAILABLE) {
            drawTealActionBtn(ctx, font, btn, translate("legends_go_campaign"), true, true, mouseX, mouseY);
        } else {
            drawTealActionBtn(ctx, font, btn, translate("atlas135_open_dossier"), true, false, mouseX, mouseY);
        }
    }

    // -------------------------------------------------------------------------
    // Codex List Mode (Search + State + Tier + Shiny + Cards)
    // -------------------------------------------------------------------------

    private void renderCodexList(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        Rect main = mainWorkspace(area);
        Rect fRow = listFilterRow(main);

        Rect sb = listSearchBox(fRow);
        plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : OUTLINE, HEADER);
        boolean emptySearch = searchQuery.isEmpty();
        String shownSearch = emptySearch ? translate("legends_search_hint")
            : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        ctx.drawText(font, trim(font, shownSearch, sb.width() - (emptySearch ? 8 : 16)), sb.left() + 5, sb.top() + 5,
            emptySearch ? DISPLAY_MUTED : WHITE, false);
        if (!emptySearch) ctx.drawText(font, "×", sb.right() - 10, sb.top() + 5, AQUA, false);

        State st = STATE_CYCLE[stateFilterIdx];
        String stKey = st == null ? "codex_state_all" : switch (st) {
            case ACTIVE -> "codex_state_active";
            case DONE -> "codex_state_done";
            case LOCKED -> "codex_state_locked";
            case UNAVAILABLE -> "codex_state_unavailable";
        };
        drawTealActionBtn(ctx, font, listStateBtn(fRow), translate(stKey), true, st != null, mouseX, mouseY);

        String tierVal = TIER_CYCLE[tierFilterIdx];
        String tierLabel = tierVal.isEmpty() ? translate("codex_tier_all")
            : Text.translatableWithFallback(QuestText.UI + "difficulty." + tierVal, tierVal).getString();
        drawTealActionBtn(ctx, font, listTierBtn(fRow), tierLabel, true, !tierVal.isEmpty(), mouseX, mouseY);

        Rect shBtn = listShinyBtn(fRow);
        int shFill = shinyOnly ? MILESTONE_GOLD_BACKGROUND : shBtn.contains(mouseX, mouseY) ? CLAIM_HOVER : HEADER;
        plate(ctx, shBtn.left(), shBtn.top(), shBtn.right(), shBtn.bottom(), shinyOnly ? MILESTONE_GOLD : OUTLINE, shFill);
        String shLabel = trim(font, translate("legends_shiny_only"), shBtn.width() - 6);
        ctx.drawText(font, shLabel, shBtn.left() + (shBtn.width() - font.getWidth(shLabel)) / 2, shBtn.top() + 5,
            shinyOnly ? GOLD_INK : WHITE, false);

        Rect vp = listViewport(area);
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

        plate(ctx, vp.left() + 7, y + 7, vp.left() + 31, y + 31, CARD_EDGE, HEADER);
        if (!host.icons().drawSized(ctx, row.id(), vp.left() + 9, y + 9, 20)) {
            ctx.drawText(font, row.shiny() ? "★" : "◆", vp.left() + 16, y + 15, AQUA, false);
        }

        Rect btn = cardClaimButton(vp, y);
        int textLeft = vp.left() + 36;
        int textWidth = Math.max(20, btn.left() - textLeft - 6);

        String title = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        ctx.drawText(font, trim(font, title, textWidth), textLeft, y + 6,
            row.shiny() && st != State.UNAVAILABLE ? GOLD_INK : CARD_TEXT, false);

        String subtitle = st == State.UNAVAILABLE ? atlas.localizedReason(row.id())
            : field ? atlas.localizedRouteObjective(row, es)
            : ClientAtlasState.localizedObjective(row, es);
        ctx.drawText(font, trim(font, subtitle, textWidth), textLeft, y + 18, CARD_MUTED, false);

        String meta = linked ? translate("legends_linked_campaign") : formatRewardMeta(row, field, host);
        ctx.drawText(font, trim(font, meta, textWidth), textLeft, y + 29, linked || field ? TAB_SELECTED : CARD_MUTED, false);

        String statusLabel = trim(font, pending ? translate("payout_pending") : statusExplanation(row, atlas, es), btn.width() - 6);
        boolean sealBtn = rowBlockedBySeal(row, atlas);
        boolean actionActive = ready || sealBtn || (linked && st != State.UNAVAILABLE);
        if (ready || sealBtn) {
            drawGoldenActionBtn(ctx, font, btn, null, sealBtn ? translate("atlas135_sign_seal") : translate("claim"),
                hovered && btn.contains(mouseX, mouseY));
        } else {
            int fill = pending ? MILESTONE_GOLD_BACKGROUND
                : (linked && st != State.UNAVAILABLE) ? (hovered && btn.contains(mouseX, mouseY) ? TAB_HOVER : TAB_SELECTED)
                : (claimed || st == State.DONE) ? COMPLETE_BACKGROUND : INACTIVE;
            int ink = pending ? GOLD_INK : actionActive ? WHITE : (claimed || st == State.DONE) ? COMPLETE : CARD_MUTED;
            stepFill(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), fill);
            ctx.drawText(font, statusLabel, btn.left() + (btn.width() - font.getWidth(statusLabel)) / 2, btn.top() + 3, ink, false);
        }
    }

    private static String formatRewardMeta(Row row, boolean field, Host host) {
        if (row.reward() == null) return "";
        List<String> parts = new ArrayList<>();
        if (field) parts.add(translate("codex_alt_badge"));
        if (row.reward().cobbleDollars() > 0) parts.add(translate("reward_currency", host.money().format(row.reward().cobbleDollars())));
        if (!row.reward().items().isEmpty()) parts.add(row.reward().items().size() + " item" + (row.reward().items().size() > 1 ? "s" : ""));
        if (!row.reward().draws().isEmpty()) parts.add("+" + row.reward().draws().size() + " roll" + (row.reward().draws().size() > 1 ? "s" : ""));
        return String.join(" · ", parts);
    }

    // -------------------------------------------------------------------------
    // Full Codex Dossier Detail View
    // -------------------------------------------------------------------------

    private void renderDetail(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, float delta, Host host) {
        TextRenderer font = host.font();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        Row row = catalog == null ? null : catalog.row(detailStack.peek());
        if (row == null) { detailStack.clear(); return; }
        boolean es = host.isSpanish();
        ClientAtlasState atlas = host.atlas();
        Rect main = mainWorkspace(area);

        Rect dBack = new Rect(main.left(), main.top(), main.left() + 52, main.top() + 17);
        drawTealActionBtn(ctx, font, dBack, "‹ " + translate("back"), true, false, mouseX, mouseY);
        String headerTitle = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        ctx.drawText(font, trim(font, headerTitle, main.width() - 62), dBack.right() + 6, dBack.top() + 5,
            row.shiny() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);

        Rect vp = listViewport(area);
        plate(ctx, vp.left(), vp.top(), vp.right(), vp.bottom(), row.shiny() ? MILESTONE_GOLD : OUTLINE, CARD);
        ensureDetail(host, vp.width());

        int scroll = scroll();
        long elapsed = Math.max(0L, System.currentTimeMillis() - detailOpenedAtMs);
        ctx.enableScissor(vp.left() + 1, vp.top() + 1, vp.right() - 1, vp.bottom() - 1);

        int portraitY = vp.top() + 7 - scroll;
        if (portraitY + 56 > vp.top() && portraitY < vp.bottom()) {
            if (!host.icons().drawPortrait(ctx, row.id(), vp.left() + 8, portraitY, 54, delta, elapsed, reducedMotion)) {
                Identifier fallback = host.icons().sealQuill();
                if (fallback != null) ctx.drawTexture(fallback, vp.left() + 14, portraitY + 6, 42, 42, 0f, 0f, 16, 16, 16, 16);
            }
        }

        for (DetailLine line : detailLines) {
            int sy = vp.top() + line.y - scroll;
            if (sy >= vp.bottom()) break;
            if (sy + LINE_HEIGHT <= vp.top()) continue;
            boolean linkHover = line.linkNodeId != null && vp.contains(mouseX, mouseY)
                && mouseY >= sy && mouseY < sy + LINE_HEIGHT && mxIn(mouseX, vp.left() + line.x, vp.right() - 8);
            if (linkHover) ctx.fill(vp.left() + line.x - 2, sy - 1, vp.right() - 8, sy + LINE_HEIGHT - 1, CARD_HOVER);
            ctx.drawText(font, line.text, vp.left() + line.x, sy, linkHover ? TAB_SELECTED : line.color, false);
        }
        ctx.disableScissor();
        drawScrollbar(ctx, new Rect(scrollbarTrack.left(), vp.top(), scrollbarTrack.right(), vp.bottom()), area, host);

        Rect actionRect = detailActionButton(main);
        State st = atlas.state(row.id());
        boolean ready = atlas.isReady(row);
        boolean claimed = atlas.isClaimed(row.id());
        boolean pending = atlas.isPending(row.id());
        boolean linked = row.reward() != null && !row.node().separatePayout();
        if (rowBlockedBySeal(row, atlas)) {
            drawGoldenActionBtn(ctx, font, actionRect, host.icons().sealQuill(), translate("atlas135_sign_seal"),
                actionRect.contains(mouseX, mouseY));
        } else if (ready) {
            drawGoldenActionBtn(ctx, font, actionRect, null, "★ " + translate("claim"), actionRect.contains(mouseX, mouseY));
        } else if (linked) {
            drawTealActionBtn(ctx, font, actionRect, translate("legends_go_campaign"), true, true, mouseX, mouseY);
        } else {
            String key = pending ? "payout_pending" : (claimed || st == State.DONE) ? "claimed" : "in_progress";
            drawTealActionBtn(ctx, font, actionRect, statusExplanation(row, atlas, es).isEmpty() ? translate(key) : statusExplanation(row, atlas, es),
                false, false, mouseX, mouseY);
        }
    }

    private static boolean mxIn(int mx, int left, int right) {
        return mx >= left && mx < right;
    }

    private void ensureDetail(Host host, int width) {
        String id = detailStack.peek();
        if (id == null || (id.equals(builtDetailId) && width == builtDetailWidth)) return;
        AtlasCatalog catalog = ClientAtlasState.catalog();
        Row row = catalog == null ? null : catalog.row(id);
        if (row == null) return;

        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        List<DetailLine> lines = new ArrayList<>();

        int sideX = 68;
        int sideWidth = Math.max(40, width - sideX - 10);
        int sideY = 8;
        sideY = addWrapped(lines, font, Text.literal(ClientAtlasState.localizedTitle(row, es)).formatted(Formatting.BOLD), sideX, sideY, sideWidth, CARD_TEXT, null);
        String chapterText = row.chapter();
        for (Chapter ch : catalog.chapters()) {
            if (ch.id().equals(row.chapter())) { chapterText = ClientAtlasState.localizedChapter(ch, es); break; }
        }
        sideY = addWrapped(lines, font, Text.literal(chapterText), sideX, sideY, sideWidth, CARD_MUTED, null);
        sideY = addWrapped(lines, font, Text.literal(statusExplanation(row, atlas, es)).formatted(Formatting.BOLD), sideX, sideY, sideWidth, TAB_SELECTED, null);
        if (row.shiny()) {
            sideY = addWrapped(lines, font, Text.literal("★ " + translate("legends_shiny_badge")).formatted(Formatting.BOLD), sideX, sideY, sideWidth, GOLD_INK, null);
        }

        int fullX = 9;
        int fullWidth = Math.max(40, width - 18);
        int y = Math.max(66, sideY + 4);

        State st = atlas.state(row.id());
        if (st == State.UNAVAILABLE) {
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_heading")).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_detail", atlas.localizedReason(row.id()))), fullX, y, fullWidth, GOLD_INK, null);
            y += 3;
        }
        if (atlas.isFieldRoute(row.id())) {
            Entry entry = atlas.routeEntry(row.id());
            y = addWrapped(lines, font, Text.literal(translate("codex_alt_heading")).formatted(Formatting.BOLD), fullX, y, fullWidth, TAB_SELECTED, null);
            if (entry != null) {
                y = addWrapped(lines, font, Text.literal(es ? entry.es() : entry.en()), fullX, y, fullWidth, CARD_TEXT, null);
                int cur = st == State.DONE ? entry.count() : atlas.partialAmount(row.id());
                y = addWrapped(lines, font, Text.literal(translate("codex_alt_progress", cur, entry.count())), fullX, y, fullWidth, st == State.DONE ? COMPLETE : TAB_SELECTED, null);
            }
            y += 3;
        }

        y = addWrapped(lines, font, Text.literal(translate("goals")).formatted(Formatting.BOLD), fullX, y, fullWidth, TAB_SELECTED, null);
        y = addWrapped(lines, font, Text.literal(ClientAtlasState.localizedObjective(row, es)), fullX, y, fullWidth, CARD_TEXT, null);
        for (Task task : row.tasks()) {
            boolean done = atlas.isTaskDone(task.sourceTask()) || st == State.DONE;
            y = addWrapped(lines, font, Text.literal(formatTaskLine(task, atlas.effectiveTarget(row, task), done)), fullX, y, fullWidth, done ? COMPLETE : CARD_MUTED, null);
        }

        String hint = ClientAtlasState.localizedHint(row, es);
        if (!hint.isBlank()) {
            y += 3;
            y = addWrapped(lines, font, Text.literal(translate("legends_server_notes")).formatted(Formatting.BOLD), fullX, y, fullWidth, TAB_SELECTED, null);
            y = addWrapped(lines, font, Text.literal(hint), fullX, y, fullWidth, CARD_MUTED, null);
        }

        if (!row.requires().isEmpty()) {
            y += 3;
            String reqHeading = "any".equals(row.mode()) ? translate("legends_any_requirement") : translate("requirements");
            y = addWrapped(lines, font, Text.literal(reqHeading).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            for (String reqId : row.requires()) {
                Row parent = catalog.row(reqId);
                boolean done = atlas.isCompleted(reqId);
                String label = (done ? "✓ " : "• ") + "› " + (parent == null ? reqId : ClientAtlasState.localizedTitle(parent, es));
                y = addWrapped(lines, font, Text.literal(label), fullX, y, fullWidth, done ? COMPLETE : GOLD_INK, parent == null ? null : reqId);
            }
        }

        if (row.reward() != null) {
            y += 3;
            y = addWrapped(lines, font, Text.literal(translate("prizes")).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            if (!row.node().separatePayout()) {
                y = addWrapped(lines, font, Text.literal(translate("legends_linked_campaign")), fullX, y, fullWidth, TAB_SELECTED, null);
            } else {
                List<String> prizes = new ArrayList<>();
                if (row.reward().cobbleDollars() > 0) prizes.add(translate("reward_currency", host.money().format(row.reward().cobbleDollars())));
                for (var stItem : row.reward().items()) {
                    Identifier itemId = Identifier.tryParse(stItem.item());
                    Item item = itemId == null ? null : Registries.ITEM.getOrEmpty(itemId).orElse(null);
                    prizes.add(stItem.count() + " × " + (item == null ? stItem.item() : item.getName().getString()));
                }
                for (var draw : row.reward().draws()) {
                    var table = catalog.table(draw.table());
                    prizes.add(translate("legends_loot_draw", draw.table(), table == null ? 0 : table.rewards().size()));
                }
                y = addWrapped(lines, font, Text.literal(prizes.isEmpty() ? translate("none") : String.join("  ·  ", prizes)), fullX, y, fullWidth, CARD_TEXT, null);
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
    // Input Handling
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button, Rect area, Host host) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT && button != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return false;

        // Right-click navigates back cleanly
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (section == Section.CHRONICLES && chroniclesView.inDetail()) {
                chroniclesView.reset(); host.playClick(); return true;
            }
            if (!detailStack.isEmpty()) { popDetail(host); return true; }
            host.closeCodex();
            return true;
        }

        // Row 1 clicks: [Códice] [Crónicas] [Ecos] [Archivo] [×]
        if (closeXBtn(area).contains(mx, my)) { host.closeScreen(); return true; }
        Rect[] sectionTabs = topSectionTabs(area, host.font());
        if (sectionTabs[0].contains(mx, my)) { section = Section.CODEX; detailStack.clear(); host.playClick(); return true; }
        if (sectionTabs[1].contains(mx, my)) { section = Section.CHRONICLES; chroniclesView.reset(); host.playClick(); return true; }
        if (sectionTabs[2].contains(mx, my)) { section = Section.ECHOES; host.playClick(); return true; }
        if (sectionTabs[3].contains(mx, my)) { section = Section.ARCHIVE; host.playClick(); return true; }

        // Row 2 shared clicks: [‹ Volver], [HUD], [‹ Región ›], [?], [Lista/Mapa]
        if (backBtn(area).contains(mx, my)) {
            if (!detailStack.isEmpty()) popDetail(host);
            else if (section == Section.CHRONICLES && chroniclesView.inDetail()) { chroniclesView.reset(); host.playClick(); }
            else host.closeCodex();
            return true;
        }

        Rect main = mainWorkspace(area);
        if (section == Section.ECHOES || section == Section.ARCHIVE) {
            if (hudToggleBtn(area).contains(mx, my)) {
                QuestHud.cycleHudPlacement();
                host.playClick();
                return true;
            }
            if (section == Section.ECHOES) {
                return echoesView.mouseClicked(mx, my, button);
            }
            if (echoesView.mouseClicked(mx, my, button)) return true;
            if (echoesView.archiveSub() == EchoesView.ArchiveSub.OVERVIEW) {
                Rect arcBody = new Rect(main.left(), main.top() + 20, main.right(), main.bottom());
                return chroniclesView.mouseClicked(mx, my, button, arcBody, activeRegionIndex(), mapMode, showMapFilters, true, host, id -> {});
            }
            return true;
        }

        AtlasCatalog catalog = ClientAtlasState.catalog();
        int chapterCount = catalog == null ? 10 : Math.max(1, catalog.chapters().size());
        if (prevRegionBtn(area).contains(mx, my)) {
            stepRegion(-1, chapterCount, host);
            return true;
        }
        if (nextRegionBtn(area).contains(mx, my)) {
            stepRegion(1, chapterCount, host);
            return true;
        }
        if (filterToggleBtn(area).contains(mx, my)) {
            showMapFilters = !showMapFilters;
            if (!showMapFilters) searchFocused = false;
            host.playClick();
            return true;
        }
        if (viewModeBtn(area).contains(mx, my)) {
            mapMode = !mapMode;
            searchFocused = false;
            draggingMap = false;
            if (mapMode && chapterFilter < 0) chapterFilter = 0;
            refresh(host);
            host.playClick();
            return true;
        }

        if (section == Section.CHRONICLES) {
            return chroniclesView.mouseClicked(mx, my, button, main, activeRegionIndex(), mapMode, showMapFilters, false, host, codexId -> {
                section = Section.CODEX;
                jumpToCodexId(codexId, host);
            });
        }

        // Codex Detail clicks
        if (!detailStack.isEmpty()) {
            Rect dBack = new Rect(main.left(), main.top(), main.left() + 52, main.top() + 17);
            if (dBack.contains(mx, my)) { popDetail(host); return true; }
            Row row = catalog == null ? null : catalog.row(detailStack.peek());
            if (row != null && detailActionButton(main).contains(mx, my)) {
                if (rowBlockedBySeal(row, host.atlas())) {
                    ClientChallengeState.requestAtlasAccept();
                    host.playClick();
                } else if (row.reward() != null && !row.node().separatePayout()) {
                    host.openCampaignMission(row.relatedCampaign());
                    host.playClick();
                } else if (host.atlas().isReady(row)) {
                    ClientChallengeState.requestAtlasClaim(row.id());
                    host.playClick();
                }
                return true;
            }
            Rect vp = listViewport(area);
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

        // Codex Map Mode clicks
        if (mapMode && catalog != null && !catalog.chapters().isEmpty()) {
            Chapter ch = catalog.chapters().get(activeRegionIndex());
            RegionPlan plan = codexPlanFor(ch.id(), mapSlots);
            ViewportState cam = codexCamera.viewport("codex:" + ch.id());
            Rect mc = mapCanvas(main);
            Rect sc = inspectorPanel(main);

            if (showMapFilters && mapFilterBar(mc).contains(mx, my)) {
                Rect bar = mapFilterBar(mc);
                if (mapSearchBox(bar).contains(mx, my)) { searchFocused = true; return true; }
                searchFocused = false;
                if (mapStateBtn(bar).contains(mx, my)) { stateFilterIdx = (stateFilterIdx + 1) % STATE_CYCLE.length; refresh(host); host.playClick(); return true; }
                if (mapShinyBtn(bar).contains(mx, my)) { shinyOnly = !shinyOnly; refresh(host); host.playClick(); return true; }
                if (mapMotionBtn(bar).contains(mx, my)) { reducedMotion = !reducedMotion; host.playClick(); return true; }
                return true;
            }
            searchFocused = false;

            // Right-hand Inspector clickable requirements + primary CTA button
            if (sc.width() >= 96 && sc.contains(mx, my)) {
                if (inspectorPrimaryBtn(sc).contains(mx, my)) {
                    Row focus = resolveStableCodexFocus(catalog, null, true);
                    if (focus != null) {
                        if (rowBlockedBySeal(focus, host.atlas())) {
                            ClientChallengeState.requestAtlasAccept();
                            host.playClick();
                        } else if (host.atlas().isReady(focus)) {
                            ClientChallengeState.requestAtlasClaim(focus.id());
                            host.playClick();
                        } else if (focus.reward() != null && !focus.node().separatePayout()
                                && host.atlas().state(focus.id()) != State.UNAVAILABLE) {
                            host.openCampaignMission(focus.relatedCampaign());
                            host.playClick();
                        } else {
                            openDetail(focus.id(), host);
                        }
                        return true;
                    }
                }
                for (ReqHit hit : inspectorReqHits) {
                    if (hit.rect.contains(mx, my)) {
                        MapNode target = plan.byId().get(hit.reqId);
                        if (target != null) {
                            pinnedCodexMapId = hit.reqId;
                            lastShownCodexMapId = hit.reqId;
                            focusChangedAtMs = System.currentTimeMillis();
                            cam.centerOn(target, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                            host.playClick();
                        } else {
                            openDetail(hit.reqId, host);
                        }
                        return true;
                    }
                }
                return true;
            }

            // Floating on-map controls
            if (zoomInBtn(mc).contains(mx, my)) {
                cam.zoomAt(1.25f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5,
                    mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (zoomOutBtn(mc).contains(mx, my)) {
                cam.zoomAt(0.80f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5,
                    mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (fitBtn(mc).contains(mx, my)) {
                cam.fitToViewport(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (locateBtn(mc).contains(mx, my)) {
                locateNextCodexNode(plan, mc, cam, catalog, host.atlas());
                host.playClick(); return true;
            }
            if (resetBtn(mc).contains(mx, my)) {
                cam.reset();
                host.playClick(); return true;
            }
            if (minimapBtn(mc).contains(mx, my)) {
                showMinimap = !showMinimap;
                host.playClick(); return true;
            }
            if (showMinimap && mc.width() >= 165 && mc.height() >= 110 && minimapRect(mc).contains(mx, my)) {
                Rect mm = minimapRect(mc);
                float relX = (float) (mx - mm.left()) / Math.max(1, mm.width());
                float relY = (float) (my - mm.top()) / Math.max(1, mm.height());
                cam.panX = relX * plan.contentWidth() * cam.zoom - mc.width() * 0.5f;
                cam.panY = relY * plan.contentHeight() * cam.zoom - mc.height() * 0.5f;
                cam.clamp(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (mc.contains(mx, my)) {
                draggingMap = true;
                mapDraggedMoved = false;
                lastDragX = mx;
                lastDragY = my;
                return true;
            }
            return false;
        }

        // Codex List Mode clicks
        Rect fRow = listFilterRow(main);
        searchFocused = listSearchBox(fRow).contains(mx, my);
        if (searchFocused) {
            if (!searchQuery.isEmpty() && mx >= listSearchBox(fRow).right() - 14) {
                searchQuery = ""; listScroll = 0; refresh(host); host.playClick();
            }
            return true;
        }
        if (listStateBtn(fRow).contains(mx, my)) { stateFilterIdx = (stateFilterIdx + 1) % STATE_CYCLE.length; listScroll = 0; refresh(host); host.playClick(); return true; }
        if (listTierBtn(fRow).contains(mx, my)) { tierFilterIdx = (tierFilterIdx + 1) % TIER_CYCLE.length; listScroll = 0; refresh(host); host.playClick(); return true; }
        if (listShinyBtn(fRow).contains(mx, my)) { shinyOnly = !shinyOnly; listScroll = 0; refresh(host); host.playClick(); return true; }

        Rect vp = listViewport(area);
        if (vp.contains(mx, my)) {
            int index = ((int) my - vp.top() + scroll()) / ROW_HEIGHT;
            if (index >= 0 && index < filteredRows.size()) {
                int y = vp.top() + index * ROW_HEIGHT - scroll();
                if (my >= y && my < y + CARD_HEIGHT) {
                    Row row = filteredRows.get(index);
                    if (cardClaimButton(vp, y).contains(mx, my)) {
                        if (rowBlockedBySeal(row, host.atlas())) {
                            ClientChallengeState.requestAtlasAccept(); host.playClick(); return true;
                        }
                        if (host.atlas().isReady(row)) {
                            ClientChallengeState.requestAtlasClaim(row.id()); host.playClick(); return true;
                        }
                        if (!row.node().separatePayout() && host.atlas().state(row.id()) != State.UNAVAILABLE) {
                            host.openCampaignMission(row.relatedCampaign()); host.playClick(); return true;
                        }
                    }
                    openDetail(row.id(), host);
                    return true;
                }
            }
        }
        return false;
    }

    private void stepRegion(int delta, int chapterCount, Host host) {
        if (mapMode || section == Section.CHRONICLES) {
            chapterFilter = Math.floorMod(activeRegionIndex() + delta, chapterCount);
        } else {
            int totalChoices = chapterCount + 1; // -1 (All) .. chapterCount-1
            int shifted = Math.floorMod((chapterFilter + 1) + delta, totalChoices);
            chapterFilter = shifted - 1;
        }
        listScroll = 0;
        inspectorScroll = 0;
        pinnedCodexMapId = null;
        lastShownCodexMapId = null;
        focusChangedAtMs = System.currentTimeMillis();
        chroniclesView.onRegionChanged();
        refresh(host);
        host.playClick();
    }

    private void jumpToCodexId(String codexId, Host host) {
        AtlasCatalog cat = ClientAtlasState.catalog();
        if (cat != null) {
            Row r = cat.row(codexId);
            if (r != null) {
                for (int i = 0; i < cat.chapters().size(); i++) {
                    if (cat.chapters().get(i).id().equals(r.chapter())) {
                        chapterFilter = i;
                        break;
                    }
                }
                pinnedCodexMapId = codexId;
                lastShownCodexMapId = codexId;
                refresh(host);
            }
        }
        openDetail(codexId, host);
    }

    boolean mouseDragged(double mx, double my, int button, Rect area, Host host) {
        Rect main = mainWorkspace(area);
        if (section == Section.CHRONICLES) return chroniclesView.mouseDragged(mx, my, button, main, activeRegionIndex(), mapMode);
        if (section != Section.CODEX || !mapMode || !detailStack.isEmpty() || !draggingMap || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        AtlasCatalog catalog = ClientAtlasState.catalog();
        if (catalog == null || catalog.chapters().isEmpty()) return false;
        Chapter ch = catalog.chapters().get(activeRegionIndex());
        RegionPlan plan = codexPlanFor(ch.id(), mapSlots);
        Rect mc = mapCanvas(main);
        double dx = mx - lastDragX, dy = my - lastDragY;
        if (dx * dx + dy * dy > 9.0) mapDraggedMoved = true;
        codexCamera.viewport("codex:" + ch.id()).panBy((float) dx, (float) dy, mc.width(), mc.height(),
            plan.contentWidth(), plan.contentHeight());
        lastDragX = mx;
        lastDragY = my;
        return true;
    }

    boolean mouseReleased(double mx, double my, int button, Rect area, Host host) {
        Rect main = mainWorkspace(area);
        if (section == Section.CHRONICLES) return chroniclesView.mouseReleased(mx, my, button, main, activeRegionIndex(), mapMode, host);
        if (section != Section.CODEX || !draggingMap || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        draggingMap = false;
        if (mapMode && detailStack.isEmpty() && !mapDraggedMoved) {
            AtlasCatalog catalog = ClientAtlasState.catalog();
            if (catalog != null && !catalog.chapters().isEmpty()) {
                Chapter ch = catalog.chapters().get(activeRegionIndex());
                RegionPlan plan = codexPlanFor(ch.id(), mapSlots);
                ViewportState cam = codexCamera.viewport("codex:" + ch.id());
                Rect mc = mapCanvas(main);
                if (mc.contains(mx, my)) {
                    for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
                        if (CodexMapLayout.toScreen(node, cam, mc.left(), mc.top()).contains(mx, my)) {
                            if (node.id().equals(pinnedCodexMapId)) {
                                openDetail(node.id(), host);
                            } else {
                                pinnedCodexMapId = node.id();
                                lastShownCodexMapId = node.id();
                                inspectorScroll = 0;
                                focusChangedAtMs = System.currentTimeMillis();
                                host.playClick();
                            }
                            return true;
                        }
                    }
                }
            }
        }
        return true;
    }

    boolean mouseScrolled(double mx, double my, double verticalAmount, boolean shiftDown, Rect area, Host host) {
        Rect main = mainWorkspace(area);
        if (section == Section.ECHOES) {
            return echoesView.mouseScrolled(mx, my, verticalAmount, main, false);
        }
        if (section == Section.ARCHIVE) {
            if (echoesView.archiveSub() != EchoesView.ArchiveSub.OVERVIEW) {
                return echoesView.mouseScrolled(mx, my, verticalAmount, main, true);
            }
            return chroniclesView.mouseScrolled(mx, my, verticalAmount, main, activeRegionIndex(), mapMode, true);
        }
        if (section != Section.CODEX) {
            return chroniclesView.mouseScrolled(mx, my, verticalAmount, main, activeRegionIndex(), mapMode, false);
        }
        if (!detailStack.isEmpty()) {
            setScroll(scroll() - (int) Math.round(verticalAmount * 24), area, host);
            return true;
        }
        if (mapMode) {
            Rect sc = inspectorPanel(main);
            if (sc.width() >= 96 && sc.contains(mx, my)) {
                inspectorScroll = Math.max(0, inspectorScroll - (int) Math.round(verticalAmount * 18));
                return true;
            }
            AtlasCatalog catalog = ClientAtlasState.catalog();
            if (catalog == null || catalog.chapters().isEmpty()) return false;
            Chapter ch = catalog.chapters().get(activeRegionIndex());
            RegionPlan plan = codexPlanFor(ch.id(), mapSlots);
            Rect mc = mapCanvas(main);
            if (!mc.contains(mx, my)) return false;
            float factor = verticalAmount > 0 ? 1.15f : 0.87f;
            codexCamera.viewport("codex:" + ch.id()).zoomAt(factor, mx, my, mc.left(), mc.top(),
                mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
            return true;
        }
        setScroll(scroll() - (int) Math.round(verticalAmount * 29), area, host);
        return true;
    }

    boolean keyPressed(int keyCode, Rect area, Host host) {
        Rect main = mainWorkspace(area);
        if (section == Section.CHRONICLES) {
            if (chroniclesView.keyPressed(keyCode, main, activeRegionIndex(), mapMode, host)) return true;
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) { host.closeCodex(); return true; }
            return false;
        }
        if (section == Section.ARCHIVE || section == Section.ECHOES) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) { host.closeCodex(); return true; }
            return false;
        }
        if (searchFocused && detailStack.isEmpty()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER) { searchFocused = false; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                listScroll = 0; refresh(host); return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (!detailStack.isEmpty()) popDetail(host);
            else host.closeCodex();
            return true;
        }
        if (mapMode && detailStack.isEmpty()) {
            AtlasCatalog catalog = ClientAtlasState.catalog();
            if (catalog == null || catalog.chapters().isEmpty()) return false;
            Chapter ch = catalog.chapters().get(activeRegionIndex());
            RegionPlan plan = codexPlanFor(ch.id(), mapSlots);
            Rect mc = mapCanvas(main);
            ViewportState cam = codexCamera.viewport("codex:" + ch.id());
            return switch (keyCode) {
                case GLFW.GLFW_KEY_LEFT -> { cam.panBy(44f, 0f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_RIGHT -> { cam.panBy(-44f, 0f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_UP -> { cam.panBy(0f, 44f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_DOWN -> { cam.panBy(0f, -44f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> { cam.zoomAt(1.2f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> { cam.zoomAt(0.83f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_F -> { cam.fitToViewport(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_L -> { locateNextCodexNode(plan, mc, cam, catalog, host.atlas()); yield true; }
                case GLFW.GLFW_KEY_R -> { cam.reset(); yield true; }
                case GLFW.GLFW_KEY_M -> { showMinimap = !showMinimap; yield true; }
                case GLFW.GLFW_KEY_SLASH -> { showMapFilters = true; searchFocused = true; yield true; }
                default -> false;
            };
        }
        return false;
    }

    boolean charTyped(char chr, Host host) {
        if (section == Section.CHRONICLES) return chroniclesView.charTyped(chr);
        if (section != Section.CODEX || !searchFocused || !detailStack.isEmpty()) return false;
        if (Character.isISOControl(chr) || searchQuery.length() >= 48) return true;
        searchQuery += chr;
        listScroll = 0;
        refresh(host);
        return true;
    }

    private void locateNextCodexNode(RegionPlan plan, Rect mc, ViewportState cam, AtlasCatalog catalog, ClientAtlasState atlas) {
        MapNode target = null;
        for (MapNode n : plan.nodes()) {
            Row r = catalog.row(n.id());
            if (r != null && atlas.isReady(r)) { target = n; break; }
            if (target == null && atlas.state(n.id()) == State.ACTIVE) target = n;
        }
        if (target == null && !plan.nodes().isEmpty()) target = plan.nodes().getFirst();
        if (target != null) {
            pinnedCodexMapId = target.id();
            lastShownCodexMapId = target.id();
            focusChangedAtMs = System.currentTimeMillis();
            cam.centerOn(target, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        }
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

    private static Tier visualTier(String name) {
        return switch (name) {
            case "easy" -> Tier.EASY;
            case "normal" -> Tier.NORMAL;
            case "hard" -> Tier.HARD;
            case "elite" -> Tier.ELITE;
            default -> Tier.UNKNOWN;
        };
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

    static boolean lineFitsVertically(int lineY, int lineH, int viewTop, int viewBottom) {
        return lineY >= viewTop && lineY + lineH <= viewBottom;
    }

    static int computeInspectorMaxScroll(int contentHeight, int viewHeight) {
        return Math.max(0, contentHeight - Math.max(0, viewHeight));
    }

    static void drawMiniScrollbar(DrawContext ctx, Rect view, int scroll, int maxScroll) {
        if (maxScroll <= 0 || view.height() < 12) return;
        int trackLeft = view.right() - 3;
        int trackRight = view.right() - 1;
        int h = view.height();
        int thumbH = Math.min(h, Math.max(10, h * h / Math.max(1, h + maxScroll)));
        int thumbTop = view.top() + (h - thumbH) * Math.max(0, Math.min(scroll, maxScroll)) / Math.max(1, maxScroll);
        ctx.fill(trackLeft, view.top(), trackRight, view.bottom(), OUTLINE);
        ctx.fill(trackLeft, thumbTop, trackRight, thumbTop + thumbH, AQUA);
    }

    private static int drawWrappedClipped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color, int viewTop, int viewBottom) {
        for (OrderedText line : font.wrapLines(Text.literal(text), Math.max(16, width))) {
            if (lineFitsVertically(y, 9, viewTop, viewBottom)) {
                ctx.drawText(font, line, left, y, color, false);
            }
            y += 10;
        }
        return y;
    }

    private record DetailLine(OrderedText text, int x, int y, int color, String linkNodeId) {}
}

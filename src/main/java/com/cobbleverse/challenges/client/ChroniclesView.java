package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.RegionInfo;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Stage;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.atlas134.CodexMapLayout;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.MapNode;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.OrthogonalEdge;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ScreenRect;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.Segment;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportState;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Interactive Legendary Chronicles (160 entries) & Archive/Trophies browser inside the Codex.
 * Strictly uses Daily Quest 1.2.0 QuestTheme colors, caches textures/plans/search without disk reads
 * per frame, renders orthogonal connectors strictly behind nodes, supports cursor-anchored zoom,
 * drag-to-pan, keyboard nav, locate, reset, optional minimap, per-region viewport memory, and hides
 * locked secrets across list, map, tooltips, and search.
 */
final class ChroniclesView {
    private static final int ROW_H = 44;
    private static final int CARD_H = 40;
    private static final DateTimeFormatter HIST_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());

    // Static texture identifier & plan caches (cleared cleanly on resource reload if needed)
    private static final Map<String, Identifier> TEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, RegionPlan> PLAN_CACHE = new ConcurrentHashMap<>();

    private final CodexMapLayout camera = new CodexMapLayout();
    private boolean mapMode = true;
    private boolean showMinimap = true;
    private int regionIndex = 0;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private int listScroll = 0;
    private int archiveScroll = 0;
    private int detailScroll = 0;
    private String detailId = null;
    private String selectedMapId = null;
    private long detailOpenedAtMs = 0L;
    private long lastClaimAnimMs = 0L;

    // Drag tracking
    private boolean dragging = false;
    private boolean draggedMoved = false;
    private double lastDragX = 0;
    private double lastDragY = 0;

    // Precomputed search & list cache
    private List<Entry> cachedFiltered = List.of();
    private String cachedFilterKey = "";
    private List<OrderedText> detailWrapped = List.of();
    private String builtDetailKey = "";

    interface Callback {
        void openCodexQuest(String codexId);
    }

    static void clearCaches() {
        TEX_CACHE.clear();
        PLAN_CACHE.clear();
    }

    void reset() {
        detailId = null;
        searchFocused = false;
        dragging = false;
        detailScroll = 0;
        builtDetailKey = "";
    }

    boolean inDetail() { return detailId != null; }
    boolean isSearchFocused() { return searchFocused && !inDetail() && !mapMode; }

    private static Identifier tex(String relPath) {
        return TEX_CACHE.computeIfAbsent(relPath,
            k -> Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/chronicles/" + k + ".png"));
    }

    private static int texSize(String relPath) {
        if (relPath.startsWith("indicators/")) return 16;
        if (relPath.startsWith("items/")) return 32;
        if (relPath.startsWith("relics/")) return 48;
        if (relPath.startsWith("badges/") || relPath.startsWith("structures/") || relPath.startsWith("trophies/")) return 64;
        if (relPath.startsWith("portraits/")) return 96;
        if (relPath.startsWith("illustrations/")) return 128;
        if (relPath.startsWith("landscapes/")) return 256;
        return 32;
    }

    private static void drawIcon(DrawContext ctx, String relPath, int x, int y, int size) {
        if (relPath == null || relPath.isEmpty()) return;
        int nativeSz = texSize(relPath);
        ctx.drawTexture(tex(relPath), x, y, size, size, 0f, 0f, nativeSz, nativeSz, nativeSz, nativeSz);
    }

    private static RegionPlan planFor(ChronicleCatalog cat, String regionId) {
        return PLAN_CACHE.computeIfAbsent(regionId,
            id -> CodexMapLayout.buildForChronicles(id, cat.entriesForRegion(id)));
    }

    private static String norm(String s) {
        if (s == null || s.isEmpty()) return "";
        String decomposed = Normalizer.normalize(s, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{InCombiningDiacriticalMarks}+", "").toLowerCase(Locale.ROOT);
    }

    private void ensureFiltered(LegendsCodexView.Host host) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) {
            cachedFiltered = List.of();
            return;
        }
        RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
        ClientAtlasState atlas = host.atlas();
        String key = reg.id() + "|" + host.isSpanish() + "|" + searchQuery + "|" + atlas.chronicles().unlocked().size() + "|" + atlas.chronicles().completed().size();
        if (key.equals(cachedFilterKey)) return;
        cachedFilterKey = key;

        String q = norm(searchQuery.trim());
        List<Entry> out = new ArrayList<>();
        for (Entry e : cat.entriesForRegion(reg.id())) {
            boolean visible = atlas.isChronicleVisible(e);
            if (!q.isEmpty()) {
                // Strictly hide locked secrets from search results!
                if (!visible) continue;
                var txt = e.text(host.isSpanish());
                String hay = norm(txt.title() + " " + txt.story() + " " + txt.clue() + " " + e.category());
                if (!hay.contains(q)) continue;
            }
            out.add(e);
        }
        cachedFiltered = List.copyOf(out);
    }

    // -------------------------------------------------------------------------
    // Geometry helpers
    // -------------------------------------------------------------------------

    private Rect viewBtn(Rect area) { return new Rect(area.left(), area.top(), area.left() + 42, area.top() + 16); }
    private Rect prevRegBtn(Rect area) { return new Rect(area.left() + 45, area.top(), area.left() + 58, area.top() + 16); }
    private Rect miniBtn(Rect area) { return new Rect(area.right() - 20, area.top(), area.right(), area.top() + 16); }
    private Rect resetBtn(Rect area) { return new Rect(miniBtn(area).left() - 22, area.top(), miniBtn(area).left() - 2, area.top() + 16); }
    private Rect locateBtn(Rect area) { return new Rect(resetBtn(area).left() - 22, area.top(), resetBtn(area).left() - 2, area.top() + 16); }
    private Rect zoomInBtn(Rect area) { return new Rect(locateBtn(area).left() - 16, area.top(), locateBtn(area).left() - 2, area.top() + 16); }
    private Rect zoomOutBtn(Rect area) { return new Rect(zoomInBtn(area).left() - 16, area.top(), zoomInBtn(area).left() - 2, area.top() + 16); }
    private Rect nextRegBtn(Rect area) {
        int r = mapMode ? zoomOutBtn(area).left() - 3 : area.right();
        return new Rect(r - 13, area.top(), r, area.top() + 16);
    }
    private Rect regLabelRect(Rect area) {
        return new Rect(prevRegBtn(area).right() + 2, area.top(), Math.max(prevRegBtn(area).right() + 24, nextRegBtn(area).left() - 2), area.top() + 16);
    }
    private Rect searchRect(Rect area) { return new Rect(area.left(), area.top() + 19, area.right(), area.top() + 34); }
    private Rect statsBar(Rect area) {
        int top = mapMode ? area.top() + 19 : area.top() + 37;
        return new Rect(area.left(), top, area.right(), top + 12);
    }
    private Rect viewport(Rect area) {
        int top = statsBar(area).bottom() + 2;
        return new Rect(area.left(), top, area.right(), area.bottom());
    }
    private Rect mapCanvas(Rect vp) {
        if (vp.width() < 260) return vp;
        int scannerW = Math.min(168, Math.max(118, vp.width() * 36 / 100));
        return new Rect(vp.left(), vp.top(), vp.right() - scannerW - 3, vp.bottom());
    }
    private Rect scannerPanel(Rect vp) {
        if (vp.width() < 260) return new Rect(vp.right(), vp.top(), vp.right(), vp.top());
        Rect mc = mapCanvas(vp);
        return new Rect(mc.right() + 3, vp.top(), vp.right(), vp.bottom());
    }
    private Rect scannerOpenBtn(Rect sc) {
        return new Rect(sc.left() + 5, sc.bottom() - 20, sc.right() - 5, sc.bottom() - 4);
    }
    private Rect minimapRect(Rect mc) {
        int w = Math.min(72, Math.max(48, mc.width() / 4));
        int h = Math.min(44, Math.max(30, mc.height() / 4));
        return new Rect(mc.right() - w - 5, mc.bottom() - h - 5, mc.right() - 5, mc.bottom() - 5);
    }

    // -------------------------------------------------------------------------
    // Chronicles main render (List / Map / Detail)
    // -------------------------------------------------------------------------

    void renderChronicles(DrawContext ctx, Rect area, int mouseX, int mouseY, boolean reducedMotion,
                          LegendsCodexView.Host host) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return;
        if (detailId != null) {
            renderDetail(ctx, area, mouseX, mouseY, reducedMotion, host, cat);
            return;
        }
        ensureFiltered(host);
        RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
        TextRenderer font = host.font();
        boolean es = host.isSpanish();
        ClientAtlasState atlas = host.atlas();

        // Top controls
        drawBtn(ctx, font, viewBtn(area), translate(mapMode ? "codex_view_list" : "codex_view_map"), true, mapMode, mouseX, mouseY);
        drawBtn(ctx, font, prevRegBtn(area), "‹", true, false, mouseX, mouseY);
        drawBtn(ctx, font, nextRegBtn(area), "›", true, false, mouseX, mouseY);
        if (mapMode) {
            drawBtn(ctx, font, zoomOutBtn(area), "-", true, false, mouseX, mouseY);
            drawBtn(ctx, font, zoomInBtn(area), "+", true, false, mouseX, mouseY);
            drawBtn(ctx, font, locateBtn(area), "◎", true, false, mouseX, mouseY);
            drawBtn(ctx, font, resetBtn(area), "↺", true, false, mouseX, mouseY);
            drawBtn(ctx, font, miniBtn(area), "M", true, showMinimap, mouseX, mouseY);
        }

        Rect rr = regLabelRect(area);
        plate(ctx, rr.left(), rr.top(), rr.right(), rr.bottom(), OUTLINE, HEADER);
        String rName = trim(font, reg.displayName(es), rr.width() - 6);
        ctx.drawText(font, rName, rr.left() + (rr.width() - font.getWidth(rName)) / 2, rr.top() + 4, AQUA, false);

        if (!mapMode) {
            Rect sb = searchRect(area);
            plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : OUTLINE, HEADER);
            String txt = searchQuery.isEmpty() ? translate("legends_search_hint")
                : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
            ctx.drawText(font, trim(font, txt, sb.width() - 10), sb.left() + 4, sb.top() + 4,
                searchQuery.isEmpty() ? DISPLAY_MUTED : WHITE, false);
        }

        // Separated 160 Chronicles stats strip
        int regComp = 0, regSec = 0, totComp = atlas.chronicles().completed().size();
        for (Entry e : cat.entriesForRegion(reg.id())) {
            if (atlas.isChronicleCompleted(e.id())) {
                regComp++;
                if (e.isSecret()) regSec++;
            }
        }
        Rect sb = statsBar(area);
        ctx.fill(sb.left(), sb.top(), sb.right(), sb.bottom(), HEADER);
        String statTxt = translate("chronicle_stats_bar", regComp, 16, totComp, 160, regSec, 3);
        ctx.drawText(font, trim(font, statTxt, sb.width() - 8), sb.left() + 4, sb.top() + 2, DISPLAY_MUTED, false);

        if (mapMode) {
            renderMap(ctx, viewport(area), reg, mouseX, mouseY, reducedMotion, host, cat);
        } else {
            renderList(ctx, viewport(area), mouseX, mouseY, host);
        }
    }

    private void renderMap(DrawContext ctx, Rect vp, RegionInfo reg, int mouseX, int mouseY,
                           boolean reducedMotion, LegendsCodexView.Host host, ChronicleCatalog cat) {
        RegionPlan plan = planFor(cat, reg.id());
        Rect mc = mapCanvas(vp);
        Rect sc = scannerPanel(vp);
        ViewportState cam = camera.viewport(reg.id());
        cam.clamp(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // --- LEFT: Original Daily Quest Pokédex Radar Medallion Canvas ---
        plate(ctx, mc.left(), mc.top(), mc.right(), mc.bottom(), OUTLINE, HEADER);
        ctx.enableScissor(mc.left() + 1, mc.top() + 1, mc.right() - 1, mc.bottom() - 1);

        // Subtle cartographic Pokédex radar grid (distinct from FTB Quests flat gray!)
        for (int gx = mc.left() + 16; gx < mc.right(); gx += 32) {
            ctx.fill(gx, mc.top() + 1, gx + 1, mc.bottom() - 1, 0x2289F0EB);
        }
        for (int gy = mc.top() + 16; gy < mc.bottom(); gy += 32) {
            ctx.fill(mc.left() + 1, gy, mc.right() - 1, gy + 1, 0x2289F0EB);
        }

        // Framed regional pixel-art landscape watermark in top-right of radar
        int landSize = Math.min(58, Math.max(38, mc.height() / 3));
        drawIcon(ctx, reg.landscapeIcon(), mc.right() - landSize - 5, mc.top() + 5, landSize);
        ctx.fill(mc.right() - landSize - 5, mc.top() + 5, mc.right() - 5, mc.top() + 5 + landSize, 0x55183C45);
        ctx.drawBorder(mc.right() - landSize - 5, mc.top() + 5, landSize, landSize, HEADER_LINE);

        // 1. Orthogonal radar paths strictly behind medallions
        long now = System.currentTimeMillis();
        boolean pulse = !reducedMotion && ((now / 450L) % 2L == 0L);
        for (OrthogonalEdge edge : plan.edges()) {
            boolean done = atlas.isChronicleCompleted(edge.fromId());
            int lineColor = done ? (pulse ? AQUA : COMPLETE) : HEADER_LINE;
            for (Segment s : edge.segments()) {
                int x1 = mc.left() + Math.round(s.x1() * cam.zoom - cam.panX);
                int y1 = mc.top() + Math.round(s.y1() * cam.zoom - cam.panY);
                int x2 = mc.left() + Math.round(s.x2() * cam.zoom - cam.panX);
                int y2 = mc.top() + Math.round(s.y2() * cam.zoom - cam.panY);
                if (x1 == x2) {
                    ctx.fill(x1, Math.min(y1, y2), x1 + 2, Math.max(y1, y2) + 2, lineColor);
                } else {
                    ctx.fill(Math.min(x1, x2), y1, Math.max(x1, x2) + 2, y1 + 2, lineColor);
                }
            }
        }

        // 2. Viewport-culled Pixel-Art Medallion Cartridges (NO truncated text boxes!)
        Entry hoveredEntry = null;
        for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
            Entry e = cat.entry(node.id());
            if (e == null) continue;
            ScreenRect sr = CodexMapLayout.toScreen(node, cam, mc.left(), mc.top());
            boolean visible = atlas.isChronicleVisible(e);
            boolean clm = atlas.isChronicleClaimed(e.id());
            boolean ready = atlas.isChronicleReady(e.id());
            boolean unlk = atlas.isChronicleUnlocked(e.id());
            boolean hov = mc.contains(mouseX, mouseY) && sr.contains(mouseX, mouseY);
            boolean sel = e.id().equals(selectedMapId);
            if (hov) hoveredEntry = e;

            int border = (hov || sel) ? AQUA : ready ? MILESTONE_GOLD : clm ? COMPLETE : e.isFinale() ? MILESTONE_GOLD : (unlk ? CARD_EDGE : OUTLINE);
            int bg = clm ? COMPLETE_BACKGROUND : ready ? MILESTONE_GOLD_BACKGROUND : unlk ? (hov || sel ? CARD_HOVER : CARD) : TAB_IDLE;
            // Pokédex cartridge bevel
            plate(ctx, sr.x(), sr.y(), sr.x() + sr.w(), sr.y() + sr.h(), border, bg);
            if (hov || sel) {
                // Pokédex targeting corner brackets
                ctx.fill(sr.x() - 2, sr.y() - 2, sr.x() + 5, sr.y() - 1, AQUA);
                ctx.fill(sr.x() - 2, sr.y() - 2, sr.x() - 1, sr.y() + 5, AQUA);
                ctx.fill(sr.x() + sr.w() - 5, sr.y() + sr.h() + 1, sr.x() + sr.w() + 2, sr.y() + sr.h() + 2, AQUA);
                ctx.fill(sr.x() + sr.w() + 1, sr.y() + sr.h() - 5, sr.x() + sr.w() + 2, sr.y() + sr.h() + 2, AQUA);
            }

            // Big centered pixel-art icon (28px at 1.0x)
            int iconSz = Math.max(14, Math.min(sr.w() - 10, sr.h() - 10));
            String iconPath = visible ? e.icon() : "indicators/ind_secret";
            drawIcon(ctx, iconPath, sr.x() + (sr.w() - iconSz) / 2, sr.y() + (sr.h() - iconSz) / 2, iconSz);

            // Crisp 16px status pip in top-right
            String ind = clm ? "indicators/ind_claimed" : ready ? "indicators/ind_ready"
                : !visible ? "indicators/ind_secret" : unlk ? (e.isFinale() ? "indicators/ind_finale" : "indicators/ind_active")
                : "indicators/ind_locked";
            drawIcon(ctx, ind, sr.x() + sr.w() - 10, sr.y() + 1, 9);
        }

        // 3. Optional Minimap overlay
        if (showMinimap && mc.width() >= 150 && mc.height() >= 100) {
            Rect mm = minimapRect(mc);
            plate(ctx, mm.left(), mm.top(), mm.right(), mm.bottom(), AQUA, 0xCC153542);
            float sx = (mm.width() - 4) / (float) Math.max(1, plan.contentWidth());
            float sy = (mm.height() - 4) / (float) Math.max(1, plan.contentHeight());
            for (MapNode n : plan.nodes()) {
                int nx = mm.left() + 2 + Math.round(n.centerX() * sx);
                int ny = mm.top() + 2 + Math.round(n.centerY() * sy);
                int c = atlas.isChronicleClaimed(n.id()) ? COMPLETE
                    : atlas.isChronicleReady(n.id()) ? MILESTONE_GOLD
                    : atlas.isChronicleUnlocked(n.id()) ? AQUA : DISPLAY_MUTED;
                ctx.fill(nx - 1, ny - 1, nx + 2, ny + 2, c);
            }
            ScreenRect vBox = CodexMapLayout.minimapViewportRect(plan, cam, mc.width(), mc.height(),
                mm.left() + 2, mm.top() + 2, mm.width() - 4, mm.height() - 4);
            ctx.drawBorder(vBox.x(), vBox.y(), vBox.w(), vBox.h(), WHITE);
        }
        ctx.disableScissor();

        // --- RIGHT: Live Pokédex Field Scanner Panel ---
        Entry focusEntry = hoveredEntry != null ? hoveredEntry : resolveDefaultFocus(cat, reg.id(), atlas);
        if (sc.width() >= 90 && focusEntry != null) {
            renderFieldScanner(ctx, sc, focusEntry, mouseX, mouseY, host);
        } else if (hoveredEntry != null) {
            boolean vis = atlas.isChronicleVisible(hoveredEntry);
            List<Text> tip = new ArrayList<>();
            tip.add(Text.literal(vis ? hoveredEntry.text(es).title() : "??? · " + translate("chronicle_secret_locked")));
            if (vis) tip.add(Text.literal(hoveredEntry.text(es).nextAction()));
            ctx.drawTooltip(font, tip, mouseX, mouseY);
        }
    }

    private Entry resolveDefaultFocus(ChronicleCatalog cat, String regId, ClientAtlasState atlas) {
        if (selectedMapId != null) {
            Entry sel = cat.entry(selectedMapId);
            if (sel != null && regId.equals(sel.region())) return sel;
        }
        for (Entry e : cat.entriesForRegion(regId)) {
            if (atlas.isChronicleReady(e.id())) return e;
        }
        for (Entry e : cat.entriesForRegion(regId)) {
            if (atlas.isChronicleUnlocked(e.id()) && !atlas.isChronicleCompleted(e.id())) return e;
        }
        List<Entry> list = cat.entriesForRegion(regId);
        return list.isEmpty() ? null : list.getFirst();
    }

    private void renderFieldScanner(DrawContext ctx, Rect sc, Entry e, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        boolean vis = atlas.isChronicleVisible(e);
        boolean comp = atlas.isChronicleCompleted(e.id());
        boolean clm = atlas.isChronicleClaimed(e.id());
        boolean ready = atlas.isChronicleReady(e.id());

        plate(ctx, sc.left(), sc.top(), sc.right(), sc.bottom(), AQUA, CARD);
        // Top Pokédex scanner strip
        ctx.fill(sc.left() + 1, sc.top() + 1, sc.right() - 1, sc.top() + 13, HEADER);
        String tag = !vis ? "???" : e.category().toUpperCase(Locale.ROOT) + " · " + "★".repeat(Math.max(1, Math.min(5, e.difficulty())));
        ctx.drawText(font, trim(font, tag, sc.width() - 8), sc.left() + 4, sc.top() + 3, AQUA, false);

        int y = sc.top() + 16;
        int artSz = Math.min(54, Math.max(36, sc.width() - 20));
        int artX = sc.left() + (sc.width() - artSz) / 2;
        plate(ctx, artX - 2, y, artX + artSz + 2, y + artSz + 2, OUTLINE, HEADER);
        String scenePath = resolveScenePath(e, atlas);
        if (vis && !scenePath.isEmpty()) {
            drawIcon(ctx, scenePath, artX, y + 1, artSz);
        } else {
            drawIcon(ctx, vis ? e.icon() : "indicators/ind_secret", artX + 6, y + 7, artSz - 12);
        }
        y += artSz + 6;

        int padX = sc.left() + 5;
        int w = sc.width() - 10;
        int btnTop = scannerOpenBtn(sc).top() - 3;

        if (!vis) {
            ctx.drawText(font, trim(font, translate("chronicle_secret_locked"), w), padX, y, CARD_TEXT, false);
            y += 12;
            for (OrderedText l : font.wrapLines(Text.literal(translate("chronicle_secret_hint")), w)) {
                if (y + 9 > btnTop) break;
                ctx.drawText(font, l, padX, y, CARD_MUTED, false);
                y += 10;
            }
        } else {
            var txt = e.text(es);
            for (OrderedText l : font.wrapLines(Text.literal(txt.title()), w)) {
                if (y + 9 > btnTop) break;
                ctx.drawText(font, l, padX, y, CARD_TEXT, false);
                y += 10;
            }
            y += 3;
            // Stage progress bar
            int stages = Math.max(1, e.safeStages().size());
            int done = comp ? stages : atlas.chronicleStageIndex(e.id());
            if (y + 12 < btnTop) {
                ctx.fill(padX, y, padX + w, y + 4, TRACK);
                ctx.fill(padX, y, padX + (w * done / stages), y + 4, clm ? COMPLETE : ready ? MILESTONE_GOLD : CLAIM_BUTTON);
                y += 7;
            }
            // Clear "what to do" / story clue
            String guidance = comp ? txt.epilogue() : txt.nextAction();
            for (OrderedText l : font.wrapLines(Text.literal(guidance), w)) {
                if (y + 9 > btnTop) break;
                ctx.drawText(font, l, padX, y, CLAIM_BUTTON, false);
                y += 10;
            }
            if (!comp && y + 12 < btnTop) {
                y += 2;
                for (OrderedText l : font.wrapLines(Text.literal(txt.story()), w)) {
                    if (y + 9 > btnTop) break;
                    ctx.drawText(font, l, padX, y, CARD_MUTED, false);
                    y += 10;
                }
            }
        }

        // Bottom action button inside scanner
        Rect btn = scannerOpenBtn(sc);
        String bLabel = ready ? translate("claim") : translate("chronicle_open_codex_link").replace("Códice", "Ficha").replace("Codex Entry", "Dossier");
        if (!ready) bLabel = es ? "Abrir ficha" : "Open dossier";
        drawBtn(ctx, font, btn, bLabel, true, ready, mouseX, mouseY);
    }

    private void renderList(DrawContext ctx, Rect vp, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        plate(ctx, vp.left(), vp.top(), vp.right(), vp.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(vp.left() + 1, vp.top() + 1, vp.right() - 1, vp.bottom() - 1);

        int maxS = Math.max(0, cachedFiltered.size() * ROW_H - vp.height() + 6);
        listScroll = Math.max(0, Math.min(maxS, listScroll));

        for (int i = 0; i < cachedFiltered.size(); i++) {
            int y = vp.top() + 4 + i * ROW_H - listScroll;
            if (y + CARD_H < vp.top() || y > vp.bottom()) continue;
            Entry e = cachedFiltered.get(i);
            boolean vis = atlas.isChronicleVisible(e);
            boolean ready = atlas.isChronicleReady(e.id());
            boolean clm = atlas.isChronicleClaimed(e.id());
            boolean unlk = atlas.isChronicleUnlocked(e.id());
            boolean hov = vp.contains(mouseX, mouseY) && mouseX >= vp.left() + 4 && mouseX < vp.right() - 4 && mouseY >= y && mouseY < y + CARD_H;

            int border = ready ? MILESTONE_GOLD : (clm ? COMPLETE : (hov ? AQUA : CARD_EDGE));
            int bg = clm ? COMPLETE_BACKGROUND : (ready ? MILESTONE_GOLD_BACKGROUND : (unlk ? (hov ? CARD_HOVER : CARD) : INACTIVE));
            plate(ctx, vp.left() + 4, y, vp.right() - 4, y + CARD_H, border, bg);

            drawIcon(ctx, vis ? e.icon() : "indicators/ind_secret", vp.left() + 9, y + 6, 28);
            int tx = vp.left() + 42;
            int rightLimit = vp.right() - (ready ? 66 : 12);
            String title = vis ? e.text(es).title() : "??? · " + translate("chronicle_secret_locked");
            ctx.drawText(font, trim(font, title, rightLimit - tx), tx, y + 6, CARD_TEXT, false);
            String sub = !vis ? translate("chronicle_secret_hint")
                : clm ? e.text(es).epilogue()
                : e.text(es).nextAction();
            ctx.drawText(font, trim(font, sub, rightLimit - tx), tx, y + 18, CARD_MUTED, false);

            // Stage progress bar
            int stages = Math.max(1, e.safeStages().size());
            int doneStages = atlas.isChronicleCompleted(e.id()) ? stages : atlas.chronicleStageIndex(e.id());
            int barW = Math.min(96, Math.max(40, rightLimit - tx));
            ctx.fill(tx, y + 31, tx + barW, y + 35, TRACK);
            ctx.fill(tx, y + 31, tx + (barW * doneStages / stages), y + 35, clm ? COMPLETE : (ready ? MILESTONE_GOLD : CLAIM_BUTTON));

            if (ready) {
                Rect cbtn = new Rect(vp.right() - 62, y + 11, vp.right() - 8, y + 29);
                drawBtn(ctx, font, cbtn, translate("claim"), true, true, mouseX, mouseY);
            }
        }
        ctx.disableScissor();
    }

    private void renderDetail(DrawContext ctx, Rect area, int mouseX, int mouseY, boolean reducedMotion,
                              LegendsCodexView.Host host, ChronicleCatalog cat) {
        Entry e = cat.entry(detailId);
        if (e == null) { detailId = null; return; }
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        boolean vis = atlas.isChronicleVisible(e);
        boolean comp = atlas.isChronicleCompleted(e.id());
        boolean clm = atlas.isChronicleClaimed(e.id());
        boolean ready = atlas.isChronicleReady(e.id());

        // Header bar
        Rect back = new Rect(area.left(), area.top(), area.left() + 48, area.top() + 16);
        drawBtn(ctx, font, back, "‹ " + translate("back"), true, false, mouseX, mouseY);
        String heading = vis ? e.text(es).title() : "???";
        ctx.drawText(font, trim(font, heading, area.width() - 56), area.left() + 54, area.top() + 4, AQUA, false);

        Rect body = new Rect(area.left(), area.top() + 19, area.right(), area.bottom() - 22);
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, CARD);
        ctx.enableScissor(body.left() + 1, body.top() + 1, body.right() - 1, body.bottom() - 1);

        int y = body.top() + 6 - detailScroll;
        int left = body.left() + 8;
        int right = body.right() - 8;

        // Progressive illustration (e.g. Kanto Frost Feather 1/2/3 reveal) or relic + portrait
        String scenePath = resolveScenePath(e, atlas);
        int artSz = 64;
        plate(ctx, left, y, left + artSz + 4, y + artSz + 4, OUTLINE, HEADER);
        if (vis && !scenePath.isEmpty()) {
            drawIcon(ctx, scenePath, left + 2, y + 2, artSz);
        } else {
            drawIcon(ctx, vis ? e.icon() : "indicators/ind_secret", left + 10, y + 10, artSz - 16);
        }

        int infoX = left + artSz + 10;
        int infoW = Math.max(60, right - infoX);
        if (!vis) {
            ctx.drawText(font, translate("chronicle_secret_locked"), infoX, y + 6, CARD_TEXT, false);
            ctx.drawText(font, trim(font, translate("chronicle_secret_hint"), infoW), infoX, y + 20, CARD_MUTED, false);
        } else {
            var txt = e.text(es);
            String catBadge = e.category().toUpperCase(Locale.ROOT) + " · ★".repeat(Math.max(1, Math.min(5, e.difficulty())));
            ctx.drawText(font, trim(font, catBadge, infoW), infoX, y + 2, GOLD_INK, false);
            int ty = y + 14;
            for (OrderedText line : font.wrapLines(Text.literal(txt.story()), infoW)) {
                ctx.drawText(font, line, infoX, ty, CARD_TEXT, false);
                ty += 10;
            }
            ty += 4;
            ctx.drawText(font, translate("chronicle_clue_label"), infoX, ty, CLAIM_BUTTON, false);
            ty += 10;
            for (OrderedText line : font.wrapLines(Text.literal(txt.clue()), infoW)) {
                ctx.drawText(font, line, infoX, ty, CARD_MUTED, false);
                ty += 10;
            }
            y = Math.max(y + artSz + 10, ty + 6);

            // Stage checklist
            int curStage = comp ? e.safeStages().size() : atlas.chronicleStageIndex(e.id());
            int curProg = atlas.chronicleStageProgress(e.id());
            ctx.drawText(font, translate("chronicle_stages_label", curStage, e.safeStages().size()), left, y, CLAIM_BUTTON, false);
            y += 12;
            for (int i = 0; i < e.safeStages().size(); i++) {
                Stage st = e.safeStages().get(i);
                boolean stDone = i < curStage;
                String mark = stDone ? "✓ " : (i == curStage ? "▶ " : "• ");
                String progStr = stDone ? (st.safeCount() + "/" + st.safeCount())
                    : (i == curStage ? (curProg + "/" + st.safeCount()) : ("0/" + st.safeCount()));
                String desc = mark + st.kind() + " (" + st.target() + ") [" + progStr + "]";
                ctx.drawText(font, trim(font, desc, right - left), left + 4, y, stDone ? COMPLETE : CARD_TEXT, false);
                y += 11;
            }

            if (comp) {
                y += 4;
                ctx.drawText(font, translate("chronicle_epilogue_label"), left, y, COMPLETE, false);
                y += 11;
                for (OrderedText line : font.wrapLines(Text.literal(txt.epilogue()), right - left)) {
                    ctx.drawText(font, line, left + 4, y, CARD_TEXT, false);
                    y += 10;
                }
            }

            // Reward summary
            y += 6;
            if (e.reward() != null) {
                String rew = translate("chronicle_reward_label", host.money().format(e.reward().cobbleDollars()));
                ctx.drawText(font, trim(font, rew, right - left), left, y, GOLD_INK, false);
                y += 12;
            }
        }
        ctx.disableScissor();

        // Footer action buttons: Claim + Linked Codex Quest jump
        Rect footer = new Rect(area.left(), area.bottom() - 19, area.right(), area.bottom());
        boolean hasLink = vis && e.linkedCodexId() != null && !e.linkedCodexId().isBlank();
        if (ready) {
            Rect claimBtn = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
            drawBtn(ctx, font, claimBtn, translate("claim"), true, true, mouseX, mouseY);
        } else if (clm) {
            Rect claimedPill = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
            drawBtn(ctx, font, claimedPill, "✓ " + translate("claimed"), false, false, mouseX, mouseY);
        }
        if (hasLink) {
            Rect linkBtn = new Rect(footer.left() + footer.width() / 2 + 2, footer.top(), footer.right(), footer.bottom());
            drawBtn(ctx, font, linkBtn, translate("chronicle_open_codex_link"), true, false, mouseX, mouseY);
        }
    }

    private static String resolveScenePath(Entry e, ClientAtlasState atlas) {
        if ("chr_kanto_frost_feather".equals(e.id())) {
            int st = atlas.isChronicleCompleted(e.id()) ? 3 : Math.min(3, atlas.chronicleStageIndex(e.id()) + 1);
            return "illustrations/scene_kanto_frost_" + st;
        }
        return e.scene() == null ? "" : e.scene();
    }

    // -------------------------------------------------------------------------
    // Archive / Trophies / History / Titles view
    // -------------------------------------------------------------------------

    void renderArchive(DrawContext ctx, Rect area, int mouseX, int mouseY, LegendsCodexView.Host host) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null) return;
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        var cd = atlas.chronicles();

        plate(ctx, area.left(), area.top(), area.right(), area.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(area.left() + 1, area.top() + 1, area.right() - 1, area.bottom() - 1);

        int x = area.left() + 6;
        int w = area.width() - 12;
        int y = area.top() + 6 - archiveScroll;

        // 1. Separated Summary: 294 Codex vs 160 Chronicles
        CodexGuide.Totals codexTot = atlas.totals("");
        plate(ctx, x, y, x + w, y + 30, OUTLINE, HEADER);
        ctx.drawText(font, translate("chronicle_archive_codex", codexTot.completed(), 294, codexTot.shinyCompleted(), 35), x + 5, y + 5, AQUA, false);
        int secretsDone = 0;
        for (Entry e : cat.entries()) if (e.isSecret() && atlas.isChronicleCompleted(e.id())) secretsDone++;
        ctx.drawText(font, translate("chronicle_archive_chronicles", cd.completed().size(), 160, secretsDone, 30), x + 5, y + 17, WHITE, false);
        y += 35;

        // 2. Titles & Master of the Atlas
        ctx.drawText(font, translate("chronicle_titles_heading"), x, y, AQUA, false);
        y += 12;
        boolean masterUnlocked = cd.titles().contains(ChronicleManager.MASTER_TITLE_ID);
        String masterName = cat.masterTitle() == null ? "Maestro del Atlas" : cat.masterTitle().displayName(es);
        plate(ctx, x, y, x + w, y + 22, masterUnlocked ? MILESTONE_GOLD : OUTLINE, masterUnlocked ? MILESTONE_GOLD_BACKGROUND : HEADER);
        drawIcon(ctx, masterUnlocked ? "trophies/trophy_atlas_master" : "indicators/ind_locked", x + 4, y + 3, 16);
        String mLabel = masterName + (masterUnlocked ? " ★" : " (160/160)");
        ctx.drawText(font, trim(font, mLabel, w - 26), x + 24, y + 7, masterUnlocked ? GOLD_INK : DISPLAY_MUTED, false);
        y += 26;

        // 3. Regional Badges & Per-Generation Stats
        ctx.drawText(font, translate("chronicle_regions_heading"), x, y, AQUA, false);
        y += 12;
        for (RegionInfo reg : cat.regions()) {
            boolean hasBadge = cd.badges().contains("badge_" + reg.slug());
            int rDone = 0;
            for (Entry e : cat.entriesForRegion(reg.id())) if (atlas.isChronicleCompleted(e.id())) rDone++;
            CodexGuide.Totals rt = atlas.totals(reg.id());
            plate(ctx, x, y, x + w, y + 22, hasBadge ? COMPLETE : OUTLINE, CARD);
            drawIcon(ctx, hasBadge ? reg.badgeIcon() : "indicators/ind_locked", x + 3, y + 3, 16);
            String rowTxt = reg.displayName(es) + " · " + translate("chronicle_tab_codex") + " " + rt.completed() + "/" + rt.all()
                + " · " + translate("chronicle_tab_chronicles") + " " + rDone + "/16";
            ctx.drawText(font, trim(font, rowTxt, w - 24), x + 22, y + 7, CARD_TEXT, false);
            y += 24;
        }

        // 4. Completion History with Dates
        y += 4;
        ctx.drawText(font, translate("chronicle_history_heading"), x, y, AQUA, false);
        y += 12;
        if (cd.history().isEmpty()) {
            ctx.drawText(font, translate("chronicle_history_empty"), x + 4, y, DISPLAY_MUTED, false);
            y += 14;
        } else {
            for (var en : cd.history().entrySet()) {
                Entry ce = cat.entry(en.getKey());
                if (ce == null) continue;
                String date = HIST_FMT.format(Instant.ofEpochMilli(en.getValue()));
                String line = date + " · " + ce.text(es).title();
                ctx.drawText(font, trim(font, line, w - 6), x + 4, y, WHITE, false);
                y += 11;
            }
        }
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // Input Handling
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button, Rect area, boolean archiveMode,
                         LegendsCodexView.Host host, Callback cb) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return false;
        if (archiveMode) {
            // Allow selecting unlocked Master title if clicked
            if (host.atlas().chronicles().titles().contains(ChronicleManager.MASTER_TITLE_ID)) {
                ClientChallengeState.requestChronicleTitle(ChronicleManager.MASTER_TITLE_ID);
                host.playClick();
            }
            return true;
        }
        if (detailId != null) {
            Entry e = cat.entry(detailId);
            Rect back = new Rect(area.left(), area.top(), area.left() + 48, area.top() + 16);
            if (back.contains(mx, my)) { detailId = null; host.playClick(); return true; }
            if (e != null) {
                Rect footer = new Rect(area.left(), area.bottom() - 19, area.right(), area.bottom());
                boolean vis = host.atlas().isChronicleVisible(e);
                boolean hasLink = vis && e.linkedCodexId() != null && !e.linkedCodexId().isBlank();
                if (host.atlas().isChronicleReady(e.id())) {
                    Rect claimBtn = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
                    if (claimBtn.contains(mx, my)) {
                        ClientChallengeState.requestChronicleClaim(e.id());
                        lastClaimAnimMs = System.currentTimeMillis();
                        host.playClick();
                        return true;
                    }
                }
                if (hasLink) {
                    Rect linkBtn = new Rect(footer.left() + footer.width() / 2 + 2, footer.top(), footer.right(), footer.bottom());
                    if (linkBtn.contains(mx, my)) {
                        cb.openCodexQuest(e.linkedCodexId());
                        host.playClick();
                        return true;
                    }
                }
            }
            return false;
        }

        RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
        RegionPlan plan = planFor(cat, reg.id());
        Rect vp = viewport(area);
        ViewportState cam = camera.viewport(reg.id());

        if (viewBtn(area).contains(mx, my)) { mapMode = !mapMode; searchFocused = false; host.playClick(); return true; }
        if (prevRegBtn(area).contains(mx, my)) { regionIndex = Math.floorMod(regionIndex - 1, cat.regions().size()); listScroll = 0; host.playClick(); return true; }
        if (nextRegBtn(area).contains(mx, my)) { regionIndex = Math.floorMod(regionIndex + 1, cat.regions().size()); listScroll = 0; host.playClick(); return true; }

        if (mapMode) {
            Rect mc = mapCanvas(vp);
            Rect sc = scannerPanel(vp);
            if (sc.width() >= 90 && scannerOpenBtn(sc).contains(mx, my)) {
                Entry focus = resolveDefaultFocus(cat, reg.id(), host.atlas());
                if (focus != null) {
                    if (host.atlas().isChronicleReady(focus.id())) {
                        ClientChallengeState.requestChronicleClaim(focus.id());
                        lastClaimAnimMs = System.currentTimeMillis();
                    } else {
                        detailId = focus.id(); detailScroll = 0; detailOpenedAtMs = System.currentTimeMillis();
                    }
                    host.playClick();
                    return true;
                }
            }
            if (zoomInBtn(area).contains(mx, my)) {
                cam.zoomAt(1.25f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (zoomOutBtn(area).contains(mx, my)) {
                cam.zoomAt(0.80f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (resetBtn(area).contains(mx, my)) { cam.reset(); host.playClick(); return true; }
            if (miniBtn(area).contains(mx, my)) { showMinimap = !showMinimap; host.playClick(); return true; }
            if (locateBtn(area).contains(mx, my)) {
                locateNextActive(reg, plan, mc, host.atlas());
                host.playClick(); return true;
            }
            if (showMinimap && minimapRect(mc).contains(mx, my)) {
                Rect mm = minimapRect(mc);
                float relX = (float) (mx - mm.left()) / Math.max(1, mm.width());
                float relY = (float) (my - mm.top()) / Math.max(1, mm.height());
                cam.panX = relX * plan.contentWidth() * cam.zoom - mc.width() * 0.5f;
                cam.panY = relY * plan.contentHeight() * cam.zoom - mc.height() * 0.5f;
                cam.clamp(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
                host.playClick(); return true;
            }
            if (mc.contains(mx, my) && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                dragging = true; draggedMoved = false; lastDragX = mx; lastDragY = my;
                return true;
            }
            return false;
        }

        // List mode clicks
        searchFocused = searchRect(area).contains(mx, my);
        if (searchFocused) return true;
        if (vp.contains(mx, my)) {
            int idx = ((int) my - vp.top() - 4 + listScroll) / ROW_H;
            if (idx >= 0 && idx < cachedFiltered.size()) {
                Entry e = cachedFiltered.get(idx);
                int y = vp.top() + 4 + idx * ROW_H - listScroll;
                if (host.atlas().isChronicleReady(e.id())) {
                    Rect cbtn = new Rect(vp.right() - 62, y + 11, vp.right() - 8, y + 29);
                    if (cbtn.contains(mx, my)) {
                        ClientChallengeState.requestChronicleClaim(e.id());
                        lastClaimAnimMs = System.currentTimeMillis();
                        host.playClick();
                        return true;
                    }
                }
                detailId = e.id(); detailScroll = 0; detailOpenedAtMs = System.currentTimeMillis();
                host.playClick();
                return true;
            }
        }
        return false;
    }

    boolean mouseDragged(double mx, double my, int button, Rect area) {
        if (!mapMode || !dragging || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return false;
        RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
        RegionPlan plan = planFor(cat, reg.id());
        Rect mc = mapCanvas(viewport(area));
        double dx = mx - lastDragX, dy = my - lastDragY;
        if (dx * dx + dy * dy > 9.0) draggedMoved = true;
        camera.viewport(reg.id()).panBy((float) dx, (float) dy, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        lastDragX = mx; lastDragY = my;
        return true;
    }

    boolean mouseReleased(double mx, double my, int button, Rect area, LegendsCodexView.Host host) {
        if (!dragging || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        dragging = false;
        if (mapMode && !draggedMoved && detailId == null) {
            ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
            if (cat != null && !cat.regions().isEmpty()) {
                RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
                RegionPlan plan = planFor(cat, reg.id());
                Rect mc = mapCanvas(viewport(area));
                ViewportState cam = camera.viewport(reg.id());
                if (mc.contains(mx, my)) {
                    for (MapNode n : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
                        if (CodexMapLayout.toScreen(n, cam, mc.left(), mc.top()).contains(mx, my)) {
                            if (n.id().equals(selectedMapId)) {
                                detailId = n.id(); detailScroll = 0; detailOpenedAtMs = System.currentTimeMillis();
                            } else {
                                selectedMapId = n.id();
                            }
                            host.playClick();
                            return true;
                        }
                    }
                }
            }
        }
        return true;
    }

    boolean mouseScrolled(double mx, double my, double amount, Rect area, boolean archiveMode) {
        if (archiveMode) {
            archiveScroll = Math.max(0, archiveScroll - (int) Math.round(amount * 24));
            return true;
        }
        if (detailId != null) {
            detailScroll = Math.max(0, detailScroll - (int) Math.round(amount * 20));
            return true;
        }
        if (mapMode) {
            ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
            if (cat == null || cat.regions().isEmpty()) return false;
            RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
            RegionPlan plan = planFor(cat, reg.id());
            Rect mc = mapCanvas(viewport(area));
            if (!mc.contains(mx, my)) return false;
            float factor = amount > 0 ? 1.15f : 0.87f;
            camera.viewport(reg.id()).zoomAt(factor, mx, my, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
            return true;
        }
        listScroll = Math.max(0, listScroll - (int) Math.round(amount * 28));
        return true;
    }

    boolean keyPressed(int keyCode, Rect area, LegendsCodexView.Host host) {
        if (searchFocused && !mapMode && detailId == null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER) { searchFocused = false; return true; }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !searchQuery.isEmpty()) {
                searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                listScroll = 0; return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (detailId != null) { detailId = null; host.playClick(); return true; }
            return false;
        }
        if (mapMode && detailId == null) {
            ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
            if (cat == null || cat.regions().isEmpty()) return false;
            RegionInfo reg = cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
            RegionPlan plan = planFor(cat, reg.id());
            Rect vp = viewport(area);
            ViewportState cam = camera.viewport(reg.id());
            return switch (keyCode) {
                case GLFW.GLFW_KEY_LEFT -> { cam.panBy(42f, 0f, vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_RIGHT -> { cam.panBy(-42f, 0f, vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_UP -> { cam.panBy(0f, 42f, vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_DOWN -> { cam.panBy(0f, -42f, vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> { cam.zoomAt(1.2f, vp.left() + vp.width() * 0.5, vp.top() + vp.height() * 0.5, vp.left(), vp.top(), vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> { cam.zoomAt(0.83f, vp.left() + vp.width() * 0.5, vp.top() + vp.height() * 0.5, vp.left(), vp.top(), vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_L -> { locateNextActive(reg, plan, vp, host.atlas()); yield true; }
                case GLFW.GLFW_KEY_R -> { cam.reset(); yield true; }
                case GLFW.GLFW_KEY_M -> { showMinimap = !showMinimap; yield true; }
                default -> false;
            };
        }
        return false;
    }

    boolean charTyped(char chr) {
        if (!searchFocused || mapMode || detailId != null) return false;
        if (Character.isISOControl(chr) || searchQuery.length() >= 48) return true;
        searchQuery += chr;
        listScroll = 0;
        return true;
    }

    private void locateNextActive(RegionInfo reg, RegionPlan plan, Rect vp, ClientAtlasState atlas) {
        MapNode target = null;
        for (MapNode n : plan.nodes()) {
            if (atlas.isChronicleReady(n.id())) { target = n; break; }
            if (target == null && atlas.isChronicleUnlocked(n.id()) && !atlas.isChronicleCompleted(n.id())) target = n;
        }
        if (target == null && !plan.nodes().isEmpty()) target = plan.nodes().getFirst();
        camera.viewport(reg.id()).centerOn(target, vp.width(), vp.height(), plan.contentWidth(), plan.contentHeight());
    }

    private static void drawBtn(DrawContext ctx, TextRenderer font, Rect r, String label, boolean enabled,
                                boolean active, int mx, int my) {
        boolean hov = enabled && r.contains(mx, my);
        int bg = active ? TAB_SELECTED : (hov ? CLAIM_HOVER : HEADER);
        int border = active ? AQUA : OUTLINE;
        plate(ctx, r.left(), r.top(), r.right(), r.bottom(), border, bg);
        String t = trim(font, label, r.width() - 4);
        ctx.drawText(font, t, r.left() + (r.width() - font.getWidth(t)) / 2, r.top() + 4, enabled ? WHITE : DISPLAY_MUTED, false);
    }

    private static void plate(DrawContext ctx, int l, int t, int r, int b, int border, int fill) {
        ctx.fill(l, t, r, b, border);
        if (r - l > 2 && b - t > 2) ctx.fill(l + 1, t + 1, r - 1, b - 1, fill);
    }

    private static String trim(TextRenderer font, String text, int maxW) {
        if (text == null || maxW <= 4) return "";
        return font.getWidth(text) <= maxW ? text : font.trimToWidth(text, Math.max(0, maxW - 6)) + "…";
    }
}

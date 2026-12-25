package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.LivingAtlasRenderer.*;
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
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ScreenRect;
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
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Interactive Legendary Chronicles (160 entries) & Visual Archive Collection inside The Living Atlas.
 * Shares LivingAtlasRenderer identically with the Legendary Codex across all 10 regions:
 * full-bleed 480x270 regional pixel-art maps, dark-cased orthogonal paths, beveled octagonal medallions
 * with dark name pills below, cursor-anchored zoom, drag-to-pan, fit-to-screen, locate, reset, minimap,
 * per-region camera memory, stable hover-preview + click-pinning, and strict secret hiding everywhere.
 */
final class ChroniclesView {
    private static final int ROW_H = 44;
    private static final int CARD_H = 40;
    private static final DateTimeFormatter HIST_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());

    private static final String[] REGION_RELICS = {
        "relics/relic_frost_feather", "relics/relic_johto_bell", "relics/relic_hoenn_meteor",
        "relics/relic_sinnoh_flute", "relics/relic_unova_stone", "relics/relic_kalos_prism",
        "relics/relic_alola_zcrest", "relics/relic_galar_crown", "relics/relic_paldea_tera",
        "relics/relic_paradox_lens"
    };

    private static final Map<String, Identifier> TEX_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, RegionPlan> PLAN_CACHE = new ConcurrentHashMap<>();

    private final CodexMapLayout camera = new CodexMapLayout();
    private boolean showMinimap = false;
    private String searchQuery = "";
    private boolean searchFocused = false;
    private int listScroll = 0;
    private int archiveScroll = 0;
    private int detailScroll = 0;
    private int inspectorScroll = 0;
    private String detailId = null;
    private String pinnedMapId = null;
    private String lastShownMapId = null;
    private long focusChangedAtMs = 0L;
    private long detailOpenedAtMs = 0L;

    // Drag state
    private boolean dragging = false;
    private boolean draggedMoved = false;
    private double lastDragX = 0;
    private double lastDragY = 0;

    // Precomputed list cache
    private List<Entry> cachedFiltered = List.of();
    private String cachedFilterKey = "";

    // Clickable archive title hits & finale interactive hits populated cleanly during render
    private final List<TitleHit> archiveTitleHits = new ArrayList<>();
    private final List<ActionHit> detailActionHits = new ArrayList<>();
    private final Map<String, Integer> sinnohTypeCursor = new HashMap<>();
    private record TitleHit(Rect rect, String titleId) {}
    private record ActionHit(Rect rect, String chronicleId, String action, String arg) {}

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
        inspectorScroll = 0;
    }

    boolean inDetail() { return detailId != null; }
    boolean isSearchFocused() { return searchFocused && !inDetail(); }

    void onRegionChanged() {
        listScroll = 0;
        inspectorScroll = 0;
        pinnedMapId = null;
        lastShownMapId = null;
        focusChangedAtMs = System.currentTimeMillis();
    }

    private static Identifier tex(String relPath) {
        return TEX_CACHE.computeIfAbsent(relPath,
            k -> Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/chronicles/" + k + ".png"));
    }

    private static void drawChronicleTex(DrawContext ctx, String relPath, int x, int y, int size) {
        if (relPath == null || relPath.isEmpty() || size <= 0) return;
        AtlasIcons.drawPixelAligned(ctx, tex(relPath), x, y, size, size, 0.0F);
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

    private RegionInfo activeRegion(ChronicleCatalog cat, int regionIndex) {
        return cat.regions().get(Math.floorMod(regionIndex, cat.regions().size()));
    }

    private void ensureFiltered(LegendsCodexView.Host host, ChronicleCatalog cat, RegionInfo reg) {
        ClientAtlasState atlas = host.atlas();
        String key = reg.id() + "|" + host.isSpanish() + "|" + searchQuery + "|"
            + atlas.chronicles().unlocked().size() + "|" + atlas.chronicles().completed().size();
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

    private boolean matchesSearch(Entry e, ClientAtlasState atlas, boolean es) {
        String q = norm(searchQuery.trim());
        if (q.isEmpty()) return true;
        if (!atlas.isChronicleVisible(e)) return false;
        var txt = e.text(es);
        return norm(txt.title() + " " + txt.story() + " " + txt.clue() + " " + e.category()).contains(q);
    }

    private Rect overlaySearchRect(Rect mc) {
        return new Rect(mc.left() + 6, mc.top() + 5, mc.right() - 6, mc.top() + 21);
    }

    private Rect listSearchRect(Rect mainArea) {
        return new Rect(mainArea.left(), mainArea.top(), mainArea.right(), mainArea.top() + 17);
    }

    private Rect inspectorPrimaryBtn(Rect sc) {
        return new Rect(sc.left() + 6, sc.bottom() - 25, sc.right() - 6, sc.bottom() - 5);
    }

    // -------------------------------------------------------------------------
    // 1. Main Chronicles Workspace (Map / List / Detail) inside dedicated chrome
    // -------------------------------------------------------------------------

    void renderWorkspace(DrawContext ctx, Rect mainArea, int regionIndex, boolean mapMode,
                         boolean showMapSearch, boolean reducedMotion, int mouseX, int mouseY,
                         float delta, LegendsCodexView.Host host) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return;
        if (detailId != null) {
            renderDetail(ctx, mainArea, mouseX, mouseY, delta, reducedMotion, host, cat);
            return;
        }
        RegionInfo reg = activeRegion(cat, regionIndex);
        ensureFiltered(host, cat, reg);
        if (mapMode) {
            renderMap(ctx, mainArea, reg, showMapSearch, mouseX, mouseY, delta, reducedMotion, host, cat);
        } else {
            renderList(ctx, mainArea, mouseX, mouseY, host);
        }
    }

    private void renderMap(DrawContext ctx, Rect mainArea, RegionInfo reg, boolean showMapSearch,
                           int mouseX, int mouseY, float delta, boolean reducedMotion,
                           LegendsCodexView.Host host, ChronicleCatalog cat) {
        RegionPlan plan = planFor(cat, reg.id());
        Rect mc = mapCanvas(mainArea);
        Rect sc = inspectorPanel(mainArea);
        ViewportState cam = camera.viewport("chr:" + reg.id());
        if (!cam.initialized) {
            cam.fitToViewport(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        }
        cam.clamp(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());

        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        // Hit-test hover first so we can highlight the selected chain cleanly
        boolean inMc = mc.contains(mouseX, mouseY) && !isOverMapControl(mc, showMinimap, mouseX, mouseY)
            && !(showMapSearch && overlaySearchRect(mc).contains(mouseX, mouseY));
        Entry hoveredEntry = null;
        if (inMc) {
            for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
                ScreenRect sr = CodexMapLayout.toScreen(node, cam, mc.left(), mc.top());
                if (sr.contains(mouseX, mouseY)) {
                    hoveredEntry = cat.entry(node.id());
                    break;
                }
            }
        }

        // Stable hover-preview + click-pinning (stays rock-solid when sliding mouse into right Inspector!)
        Entry focusEntry = resolveStableFocus(cat, reg.id(), atlas, hoveredEntry, sc.contains(mouseX, mouseY));
        String focusId = focusEntry == null ? null : focusEntry.id();
        if (focusId != null && !focusId.equals(lastShownMapId)) {
            lastShownMapId = focusId;
            inspectorScroll = 0;
            focusChangedAtMs = System.currentTimeMillis();
        }
        Set<String> chain = CodexMapLayout.connectedChain(plan, focusId);

        // --- LEFT (~72%): Full-Bleed Illustrated Regional Pixel-Art Map ---
        ctx.enableScissor(mc.left(), mc.top(), mc.right(), mc.bottom());
        Identifier mapTex = host.icons().regionalMap(reg.slug());
        drawRegionalMapBackground(ctx, mc, mapTex, cam, plan.contentWidth(), plan.contentHeight());

        // 1. Dark-cased orthogonal connections strictly behind medallions
        drawOrthogonalConnections(ctx, mc, plan, cam, chain, atlas::isChronicleCompleted, id -> false, reducedMotion);

        // 2. Viewport-culled Beveled Octagonal Medallions with dark name pills below
        boolean hasSearch = !searchQuery.isBlank();
        for (MapNode node : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
            Entry e = cat.entry(node.id());
            if (e == null) continue;
            ScreenRect sr = CodexMapLayout.toScreen(node, cam, mc.left(), mc.top());
            boolean visible = atlas.isChronicleVisible(e);
            boolean clm = atlas.isChronicleClaimed(e.id());
            boolean ready = atlas.isChronicleReady(e.id());
            boolean comp = atlas.isChronicleCompleted(e.id());
            boolean unlk = atlas.isChronicleUnlocked(e.id());
            boolean hov = hoveredEntry != null && e.id().equals(hoveredEntry.id());
            boolean sel = e.id().equals(focusId);
            boolean dimmed = hasSearch && !matchesSearch(e, atlas, es);

            NodeStatus st = !visible ? NodeStatus.UNKNOWN_SECRET
                : clm ? NodeStatus.CLAIMED
                : ready ? NodeStatus.READY_REWARD
                : comp ? NodeStatus.COMPLETED
                : unlk ? (atlas.chronicleStageIndex(e.id()) > 0 || atlas.chronicleStageProgress(e.id()) > 0
                    ? NodeStatus.IN_PROGRESS : NodeStatus.AVAILABLE)
                : NodeStatus.LOCKED;

            String shortLabel = visible ? e.text(es).title() : "???";
            drawOctagonalMedallion(ctx, font, sr, st, sel, hov, e.isFinale(), e.isExpedition(), false, dimmed,
                shortLabel, (c, ax, ay, asz) -> drawChronicleMedallionArt(c, e, visible, ax, ay, asz, host), reducedMotion);
        }

        // 3. Optional floating Search overlay OR locked-region banner at top of map
        if (showMapSearch) {
            Rect sb = overlaySearchRect(mc);
            plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : HEADER_LINE, 0xEE153542);
            String txt = searchQuery.isEmpty() ? translate("legends_search_hint")
                : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
            ctx.drawText(font, trim(font, txt, sb.width() - 18), sb.left() + 5, sb.top() + 4,
                searchQuery.isEmpty() ? DISPLAY_MUTED : WHITE, false);
            if (!searchQuery.isEmpty()) ctx.drawText(font, "×", sb.right() - 10, sb.top() + 4, AQUA, false);
        } else {
            Entry firstMain = cat.firstMainEntry(reg.id());
            if (firstMain != null && !atlas.isChronicleUnlocked(firstMain.id())) {
                String blockId = atlas.chronicleBlockingRequirement(firstMain);
                Entry blocker = blockId.isEmpty() ? null : cat.entry(blockId);
                String blockTitle = blocker == null ? blockId : blocker.text(es).title();
                Rect banner = new Rect(mc.left() + 6, mc.top() + 5, mc.right() - 6, mc.top() + 21);
                plate(ctx, banner.left(), banner.top(), banner.right(), banner.bottom(), MILESTONE_GOLD, 0xEE183C45);
                String msg = translate("chronicle_region_locked", blockTitle);
                ctx.drawText(font, trim(font, msg, banner.width() - 10), banner.left() + 5, banner.top() + 4, MILESTONE_GOLD_BACKGROUND, false);
            }
        }

        // 4. Floating on-map controls [+][-] bottom-left + [⊞][◎][↺][M] bottom-right + optional Minimap
        drawMapOverlayControls(ctx, font, mc, showMinimap, mouseX, mouseY);
        if (showMinimap) {
            drawMinimap(ctx, mc, plan, cam, id -> atlas.isChronicleClaimed(id) ? COMPLETE
                : atlas.isChronicleReady(id) ? MILESTONE_GOLD
                : atlas.isChronicleUnlocked(id) ? AQUA : DISPLAY_MUTED);
        }
        ctx.disableScissor();

        // --- RIGHT (~28%): Interactive Scrollable Side Inspector Panel ---
        if (sc.width() >= 96 && focusEntry != null) {
            renderSideInspector(ctx, sc, focusEntry, reg, mouseX, mouseY, delta, reducedMotion, host, cat);
        } else if (hoveredEntry != null) {
            boolean vis = atlas.isChronicleVisible(hoveredEntry);
            List<Text> tip = new ArrayList<>();
            tip.add(Text.literal(vis ? hoveredEntry.text(es).title() : "??? · " + translate("chronicle_secret_locked")));
            if (vis) tip.add(Text.literal(hoveredEntry.text(es).nextAction()));
            ctx.drawTooltip(font, tip, mouseX, mouseY);
        }
    }

    private void drawChronicleMedallionArt(DrawContext ctx, Entry e, boolean visible, int x, int y, int sz,
                                           LegendsCodexView.Host host) {
        if (!visible) {
            drawChronicleTex(ctx, "indicators/ind_secret", x + 2, y + 2, Math.max(8, sz - 4));
            return;
        }
        if (e.linkedCodexId() != null && !e.linkedCodexId().isBlank() && (host.icons().hasLive3DModel(e.linkedCodexId()) || host.icons().hasIndividualSpeciesSprite(e.linkedCodexId()))) {
            host.icons().drawSized(ctx, e.linkedCodexId(), x, y, sz, false);
            return;
        }
        drawChronicleTex(ctx, e.icon(), x, y, sz);
    }

    private Entry resolveStableFocus(ChronicleCatalog cat, String regId, ClientAtlasState atlas,
                                     Entry hovered, boolean overInspector) {
        if (hovered != null) return hovered;
        if (overInspector && lastShownMapId != null) {
            Entry kept = cat.entry(lastShownMapId);
            if (kept != null && regId.equals(kept.region())) return kept;
        }
        if (pinnedMapId != null) {
            Entry pinned = cat.entry(pinnedMapId);
            if (pinned != null && regId.equals(pinned.region())) return pinned;
        }
        for (Entry e : cat.entriesForRegion(regId)) if (atlas.isChronicleReady(e.id())) return e;
        for (Entry e : cat.entriesForRegion(regId)) {
            if (atlas.isChronicleUnlocked(e.id()) && !atlas.isChronicleCompleted(e.id())) return e;
        }
        List<Entry> list = cat.entriesForRegion(regId);
        return list.isEmpty() ? null : list.getFirst();
    }

    private void renderSideInspector(DrawContext ctx, Rect sc, Entry e, RegionInfo reg,
                                     int mouseX, int mouseY, float delta, boolean reducedMotion,
                                     LegendsCodexView.Host host, ChronicleCatalog cat) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        boolean vis = atlas.isChronicleVisible(e);
        boolean comp = atlas.isChronicleCompleted(e.id());
        boolean clm = atlas.isChronicleClaimed(e.id());
        boolean ready = atlas.isChronicleReady(e.id());
        boolean unlk = atlas.isChronicleUnlocked(e.id());

        drawInspectorChrome(ctx, sc, e.isFinale() || ready);

        int padX = sc.left() + 7;
        int innerW = sc.width() - 14;
        int y = sc.top() + 7;

        // 1. Large Showcase Art (progressive 128px illustration / linked Pokémon portrait / regional relic)
        int artSz = Math.min(68, Math.max(46, sc.width() - 32));
        int artX = sc.left() + (sc.width() - artSz) / 2;
        long elapsed = Math.max(0L, System.currentTimeMillis() - focusChangedAtMs);
        String scenePath = resolveScenePath(e, atlas);
        if (!vis) {
            plate(ctx, artX - 2, y, artX + artSz + 2, y + artSz + 2, HEADER_LINE, OUTLINE);
            drawChronicleTex(ctx, "indicators/ind_secret", artX + 8, y + 8, artSz - 16);
        } else {
            plate(ctx, artX - 2, y, artX + artSz + 2, y + artSz + 2, e.isFinale() ? MILESTONE_GOLD : HEADER_LINE, OUTLINE);
            boolean hasScene = !scenePath.isEmpty();
            if (hasScene) {
                drawChronicleTex(ctx, scenePath, artX, y + 1, artSz);
            }
            boolean rendered3D = e.linkedCodexId() != null && !e.linkedCodexId().isBlank() && host.icons().has(e.linkedCodexId())
                && host.icons().drawLive3DOverlay(ctx, e.linkedCodexId(), artX, y + 1, artSz, delta, elapsed, reducedMotion);
            if (!rendered3D) {
                boolean hasSpecies = e.linkedCodexId() != null && !e.linkedCodexId().isBlank()
                    && host.icons().hasIndividualSpeciesSprite(e.linkedCodexId());
                if (hasSpecies) {
                    int spSz = Math.max(36, (artSz * 3) / 4);
                    host.icons().draw2DSized(ctx, e.linkedCodexId(), artX + (artSz - spSz) / 2, y + 1 + (artSz - spSz) / 2, spSz, true);
                } else if (hasScene) {
                    int badgeSz = Math.max(18, Math.min(24, artSz / 3));
                    int bx = artX + artSz - badgeSz - 2;
                    int by = y + artSz - badgeSz - 1;
                    plate(ctx, bx - 1, by - 1, bx + badgeSz + 1, by + badgeSz + 1, OUTLINE, HEADER);
                    drawChronicleTex(ctx, e.icon(), bx, by, badgeSz);
                } else {
                    CodexGuide.Pose pose = CodexGuide.portrait(elapsed, reducedMotion);
                    AtlasIcons.drawPixelAligned(ctx, tex(e.icon()), artX, y + 1, artSz, artSz - 8, pose.offsetY());
                }
            }
        }
        y += artSz + 5;

        // 2. Crisp dark Name Banner Pill
        String title = vis ? e.text(es).title() : "???";
        drawNameBanner(ctx, font, padX - 1, y, innerW + 2, title, e.isFinale());
        y += 20;

        // 3. Clear Status Row with icon
        String statusText;
        int statusColor;
        if (!vis) {
            statusText = translate("chronicle_secret_locked");
            statusColor = DISPLAY_MUTED;
        } else if (clm) {
            statusText = "✓ " + translate("claimed");
            statusColor = COMPLETE_BACKGROUND;
        } else if (ready) {
            statusText = "★ " + translate("atlas135_status_ready");
            statusColor = MILESTONE_GOLD_BACKGROUND;
        } else if (!unlk) {
            statusText = translate("mission_locked");
            statusColor = DISPLAY_MUTED;
        } else {
            statusText = translate("in_progress");
            statusColor = AQUA;
        }
        int stX = sc.left() + (sc.width() - font.getWidth(trim(font, statusText, innerW - 12))) / 2;
        if (!unlk || !vis) {
            drawPixelLock(ctx, Math.max(padX, stX - 12), y - 1, DISPLAY_MUTED);
        }
        ctx.drawText(font, trim(font, statusText, innerW - 10), stX, y, statusColor, false);
        y += 13;

        // 4. Scrollable Details Body
        Rect btn = inspectorPrimaryBtn(sc);
        Rect body = new Rect(sc.left() + 4, y, sc.right() - 4, btn.top() - 4);
        int textW = Math.max(20, innerW - 5);
        if (body.height() > 16) {
            ctx.enableScissor(body.left(), body.top(), body.right(), body.bottom());
            int curY = body.top() + 2 - inspectorScroll;
            if (!vis) {
                curY = drawCenteredWrappedClipped(ctx, font, translate("chronicle_secret_hint"), padX, curY, textW, DISPLAY_MUTED, body.top(), body.bottom());
            } else {
                // Category, Main-Path Step Number & Difficulty
                int stepNum = cat.mainStepNumber(e.id());
                String stepTag = stepNum > 0 ? ("#" + stepNum + "/130 · ") : (es ? "Secreto · " : "Secret · ");
                String catLine = stepTag + reg.displayName(es) + " · " + "★".repeat(Math.max(1, Math.min(5, e.difficulty())));
                curY = drawCenteredWrappedClipped(ctx, font, catLine, padX, curY, textW, AQUA, body.top(), body.bottom());
                curY += 2;

                // Stage Progress Bar
                int stages = Math.max(1, e.safeStages().size());
                var trial = atlas.chronicleTrial(e.id());
                boolean retryingOpt = comp && trial != null && trial.optionalRetryMode();
                int done = (comp && !retryingOpt) ? stages : atlas.chronicleStageIndex(e.id());
                if (LegendsCodexView.lineFitsVertically(curY, 5, body.top(), body.bottom())) {
                    ctx.fill(padX, curY, padX + textW, curY + 5, OUTLINE);
                    ctx.fill(padX + 1, curY + 1, padX + 1 + ((textW - 2) * done / stages), curY + 4,
                        clm && !retryingOpt ? COMPLETE_BACKGROUND : ready || retryingOpt ? MILESTONE_GOLD_BACKGROUND : AQUA);
                }
                curY += 8;
                String progTxt = retryingOpt ? translate("chronicle_retry_active")
                    : translate("chronicle_stages_label", done, stages);
                if (LegendsCodexView.lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                    ctx.drawText(font, trim(font, progTxt, textW), padX, curY, retryingOpt ? MILESTONE_GOLD_BACKGROUND : DISPLAY_MUTED, false);
                }
                curY += 11;

                // Blocking requirement if locked
                if (!unlk && !e.safeRequires().isEmpty()) {
                    if (LegendsCodexView.lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        ctx.drawText(font, translate("atlas135_requirement"), padX, curY, MILESTONE_GOLD_BACKGROUND, false);
                    }
                    curY += 10;
                    for (String reqId : e.safeRequires()) {
                        Entry req = cat.entry(reqId);
                        String rName = req == null ? reqId : (atlas.isChronicleVisible(req) ? req.text(es).title() : "???");
                        boolean rDone = atlas.isChronicleCompleted(reqId);
                        curY = drawLeftWrappedClipped(ctx, font, (rDone ? "✓ " : "✖ ") + rName, padX, curY, textW,
                            rDone ? COMPLETE_BACKGROUND : WHITE, body.top(), body.bottom());
                    }
                    curY += 3;
                }

                // Active Stage Objective / Next concrete action
                var txt = e.text(es);
                String guidance;
                if (comp && !retryingOpt) {
                    guidance = txt.epilogue();
                } else {
                    int sIdx = Math.min(done, stages - 1);
                    Stage curSt = e.safeStages().get(sIdx);
                    String lbl = curSt.label(es);
                    int sProg = atlas.chronicleStageProgress(e.id());
                    guidance = (lbl.isBlank() ? txt.nextAction() : lbl) + " (" + sProg + "/" + curSt.safeCount() + ")";
                }
                if (LegendsCodexView.lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                    ctx.drawText(font, translate("chronicle_next_action"), padX, curY, AQUA, false);
                }
                curY += 10;
                curY = drawLeftWrappedClipped(ctx, font, guidance, padX, curY, textW, WHITE, body.top(), body.bottom());
                curY += 3;

                // Finale cosmetic distinction preview
                if (e.isFinale() && e.finale() != null) {
                    boolean hasDist = atlas.hasChronicleDistinction(e.finale().distinctionId());
                    String dLine = translate(hasDist ? "chronicle_distinction_earned" : "chronicle_distinction_locked",
                        e.finale().distinctionName(es));
                    curY = drawLeftWrappedClipped(ctx, font, dLine, padX, curY, textW,
                        hasDist ? MILESTONE_GOLD_BACKGROUND : DISPLAY_MUTED, body.top(), body.bottom());
                    curY += 3;
                }

                // Narrative story
                curY = drawLeftWrappedClipped(ctx, font, txt.story(), padX, curY, textW, DISPLAY_MUTED, body.top(), body.bottom());
                curY += 3;

                // Rewards preview with currency + item icons
                if (e.reward() != null) {
                    if (LegendsCodexView.lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                        ctx.drawText(font, translate("prizes"), padX, curY, MILESTONE_GOLD_BACKGROUND, false);
                    }
                    curY += 10;
                    if (e.reward().cobbleDollars() > 0) {
                        String curStr = translate("reward_currency", host.money().format(e.reward().cobbleDollars()));
                        if (LegendsCodexView.lineFitsVertically(curY, 9, body.top(), body.bottom())) {
                            ctx.drawText(font, trim(font, curStr, textW), padX, curY, MILESTONE_GOLD_BACKGROUND, false);
                        }
                        curY += 10;
                    }
                    int ix = padX;
                    boolean itemVis = LegendsCodexView.lineFitsVertically(curY, 16, body.top(), body.bottom());
                    for (var ri : e.reward().safeItems()) {
                        Identifier iid = Identifier.tryParse(ri.id());
                        Item item = iid == null ? null : Registries.ITEM.getOrEmpty(iid).orElse(null);
                        if (item != null && ix + 18 <= padX + textW) {
                            if (itemVis) ctx.drawItemWithoutEntity(new ItemStack(item, ri.count()), ix, curY);
                            ix += 18;
                        }
                    }
                    if (ix > padX) curY += 18;
                }
            }
            int contentH = (curY + inspectorScroll) - body.top() + 2;
            int maxSc = LegendsCodexView.computeInspectorMaxScroll(contentH, body.height());
            inspectorScroll = Math.max(0, Math.min(maxSc, inspectorScroll));
            ctx.disableScissor();
            LegendsCodexView.drawMiniScrollbar(ctx, body, inspectorScroll, maxSc);
        }

        // 5. Primary CTA Button
        if (ready) {
            drawGoldenActionBtn(ctx, font, btn, null, "★ " + translate("claim"), btn.contains(mouseX, mouseY));
        } else {
            drawTealActionBtn(ctx, font, btn, translate("atlas135_open_dossier"), true, false, mouseX, mouseY);
        }
    }

    // -------------------------------------------------------------------------
    // 2. List Mode (clean virtualized rows with strict secret hiding)
    // -------------------------------------------------------------------------

    private void renderList(DrawContext ctx, Rect mainArea, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();

        Rect sb = listSearchRect(mainArea);
        plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : OUTLINE, HEADER);
        String sTxt = searchQuery.isEmpty() ? translate("legends_search_hint")
            : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        ctx.drawText(font, trim(font, sTxt, sb.width() - 16), sb.left() + 5, sb.top() + 5,
            searchQuery.isEmpty() ? DISPLAY_MUTED : WHITE, false);
        if (!searchQuery.isEmpty()) ctx.drawText(font, "×", sb.right() - 10, sb.top() + 5, AQUA, false);

        Rect vp = new Rect(mainArea.left(), sb.bottom() + 3, mainArea.right(), mainArea.bottom());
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
            boolean hov = vp.contains(mouseX, mouseY) && mouseX >= vp.left() + 4 && mouseX < vp.right() - 4
                && mouseY >= y && mouseY < y + CARD_H;

            int border = ready ? MILESTONE_GOLD : (clm ? COMPLETE : (hov ? AQUA : CARD_EDGE));
            int bg = clm ? COMPLETE_BACKGROUND : (ready ? MILESTONE_GOLD_BACKGROUND : (unlk ? (hov ? CARD_HOVER : CARD) : INACTIVE));
            plate(ctx, vp.left() + 4, y, vp.right() - 4, y + CARD_H, border, bg);

            drawChronicleMedallionArt(ctx, e, vis, vp.left() + 9, y + 6, 28, host);
            int tx = vp.left() + 42;
            int rightLimit = vp.right() - (ready ? 66 : 12);
            String title = vis ? e.text(es).title() : "??? · " + translate("chronicle_secret_locked");
            ctx.drawText(font, trim(font, title, rightLimit - tx), tx, y + 6, CARD_TEXT, false);
            String sub = !vis ? translate("chronicle_secret_hint")
                : clm ? e.text(es).epilogue()
                : e.text(es).nextAction();
            ctx.drawText(font, trim(font, sub, rightLimit - tx), tx, y + 18, CARD_MUTED, false);

            int stages = Math.max(1, e.safeStages().size());
            int doneStages = atlas.isChronicleCompleted(e.id()) ? stages : atlas.chronicleStageIndex(e.id());
            int barW = Math.min(96, Math.max(40, rightLimit - tx));
            ctx.fill(tx, y + 31, tx + barW, y + 35, TRACK);
            ctx.fill(tx, y + 31, tx + (barW * doneStages / stages), y + 35, clm ? COMPLETE : (ready ? MILESTONE_GOLD : CLAIM_BUTTON));

            if (ready) {
                Rect cbtn = new Rect(vp.right() - 62, y + 11, vp.right() - 8, y + 29);
                drawGoldenActionBtn(ctx, font, cbtn, null, translate("claim"), cbtn.contains(mouseX, mouseY));
            }
        }
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // 3. Full Dossier Detail View
    // -------------------------------------------------------------------------

    private void renderDetail(DrawContext ctx, Rect area, int mouseX, int mouseY, float delta,
                              boolean reducedMotion, LegendsCodexView.Host host, ChronicleCatalog cat) {
        Entry e = cat.entry(detailId);
        if (e == null) { detailId = null; return; }
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        boolean vis = atlas.isChronicleVisible(e);
        boolean comp = atlas.isChronicleCompleted(e.id());
        boolean clm = atlas.isChronicleClaimed(e.id());
        boolean ready = atlas.isChronicleReady(e.id());

        detailActionHits.clear();
        Rect back = new Rect(area.left(), area.top(), area.left() + 52, area.top() + 17);
        drawTealActionBtn(ctx, font, back, "‹ " + translate("back"), true, false, mouseX, mouseY);
        boolean isPinned = e.id().equals(atlas.pinnedChronicleId());
        Rect pinBtn = new Rect(area.right() - 74, area.top(), area.right(), area.top() + 17);
        if (vis) {
            drawTealActionBtn(ctx, font, pinBtn, isPinned ? translate("chronicle_unpin") : translate("chronicle_pin"),
                true, isPinned, mouseX, mouseY);
            detailActionHits.add(new ActionHit(pinBtn, e.id(), "pin", ""));
        }
        String heading = vis ? e.text(es).title() : "???";
        ctx.drawText(font, trim(font, heading, Math.max(40, area.width() - 138)), area.left() + 58, area.top() + 5, AQUA, false);

        Rect body = new Rect(area.left(), area.top() + 20, area.right(), area.bottom() - 24);
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, CARD);
        ctx.enableScissor(body.left() + 1, body.top() + 1, body.right() - 1, body.bottom() - 1);

        int y = body.top() + 6 - detailScroll;
        int left = body.left() + 8;
        int right = body.right() - 8;
        int bodyW = Math.max(80, right - left);

        String scenePath = resolveScenePath(e, atlas);
        int artSz = 68;
        plate(ctx, left, y, left + artSz + 4, y + artSz + 4, OUTLINE, HEADER);
        long elapsed = Math.max(0L, System.currentTimeMillis() - detailOpenedAtMs);
        if (!vis) {
            drawChronicleTex(ctx, "indicators/ind_secret", left + 10, y + 10, artSz - 16);
        } else {
            boolean hasScene = !scenePath.isEmpty();
            if (hasScene) {
                drawChronicleTex(ctx, scenePath, left + 2, y + 2, artSz);
            }
            boolean rendered3D = e.linkedCodexId() != null && !e.linkedCodexId().isBlank() && host.icons().has(e.linkedCodexId())
                && host.icons().drawLive3DOverlay(ctx, e.linkedCodexId(), left + 2, y + 2, artSz, delta, elapsed, reducedMotion);
            if (!rendered3D) {
                boolean hasSpecies = e.linkedCodexId() != null && !e.linkedCodexId().isBlank()
                    && host.icons().hasIndividualSpeciesSprite(e.linkedCodexId());
                if (hasSpecies) {
                    int spSz = Math.max(38, (artSz * 3) / 4);
                    host.icons().draw2DSized(ctx, e.linkedCodexId(), left + 2 + (artSz - spSz) / 2, y + 2 + (artSz - spSz) / 2, spSz, true);
                } else if (hasScene) {
                    int badgeSz = 22;
                    int bx = left + 2 + artSz - badgeSz - 2;
                    int by = y + 2 + artSz - badgeSz - 2;
                    plate(ctx, bx - 1, by - 1, bx + badgeSz + 1, by + badgeSz + 1, OUTLINE, HEADER);
                    drawChronicleTex(ctx, e.icon(), bx, by, badgeSz);
                } else {
                    drawChronicleTex(ctx, e.icon(), left + 8, y + 8, artSz - 12);
                }
            }
        }

        int infoX = left + artSz + 10;
        int infoW = Math.max(60, right - infoX);
        if (!vis) {
            ctx.drawText(font, translate("chronicle_secret_locked"), infoX, y + 6, CARD_TEXT, false);
            ctx.drawText(font, trim(font, translate("chronicle_secret_hint"), infoW), infoX, y + 20, CARD_MUTED, false);
        } else {
            var txt = e.text(es);
            int stepNo = cat.mainStepNumber(e.id());
            String stepTag = stepNo > 0 ? ("#" + stepNo + "/130 · ") : "";
            String catBadge = stepTag + (e.isFinale() && e.finale() != null ? e.finale().theme(es) : e.category().toUpperCase(Locale.ROOT))
                + " · " + "★".repeat(Math.max(1, Math.min(5, e.difficulty())));
            ctx.drawText(font, trim(font, catBadge, infoW), infoX, y + 2, GOLD_INK, false);
            int ty = y + 14;
            for (OrderedText line : font.wrapLines(Text.literal(txt.story()), infoW)) {
                ctx.drawText(font, line, infoX, ty, CARD_TEXT, false);
                ty += 10;
            }
            if (!atlas.isChronicleUnlocked(e.id())) {
                String blockId = atlas.chronicleBlockingRequirement(e);
                Entry blocker = blockId.isEmpty() ? null : cat.entry(blockId);
                String bName = blocker == null ? blockId : blocker.text(es).title();
                ty += 3;
                for (OrderedText line : font.wrapLines(Text.literal(translate("chronicle_blocking_req", bName)), infoW)) {
                    ctx.drawText(font, line, infoX, ty, GOLD_INK, false);
                    ty += 10;
                }
            }
            y = Math.max(y + artSz + 10, ty + 6);

            // Finale pre-start briefing: what counts, fail rule, optional trial & cosmetic distinction
            var trial = atlas.chronicleTrial(e.id());
            boolean retryingOpt = comp && trial != null && trial.optionalRetryMode();
            if (e.isFinale() && e.finale() != null) {
                var fin = e.finale();
                ctx.drawText(font, translate("chronicle_finale_rules"), left, y, CLAIM_BUTTON, false);
                y += 11;
                y = drawLeftWrapped(ctx, font, fin.rules(es), left + 4, y, bodyW - 4, CARD_TEXT);
                y = drawLeftWrapped(ctx, font, fin.failRule(es), left + 4, y, bodyW - 4, GOLD_INK);
                y += 3;

                boolean hasDist = atlas.hasChronicleDistinction(fin.distinctionId());
                plate(ctx, left, y, right, y + 28, hasDist ? MILESTONE_GOLD : OUTLINE, HEADER);
                drawChronicleTex(ctx, fin.distinctionIcon(), left + 4, y + 4, 20);
                ctx.drawText(font, trim(font, translate(hasDist ? "chronicle_distinction_earned" : "chronicle_distinction_locked",
                    fin.distinctionName(es)), bodyW - 30), left + 28, y + 4, hasDist ? MILESTONE_GOLD_BACKGROUND : AQUA, false);
                ctx.drawText(font, trim(font, fin.optional(es), bodyW - 30), left + 28, y + 15, WHITE, false);
                y += 32;
            } else {
                ctx.drawText(font, translate("chronicle_clue_label"), left, y, CLAIM_BUTTON, false);
                y += 10;
                y = drawLeftWrapped(ctx, font, txt.clue(), left + 4, y, bodyW - 4, CARD_MUTED);
                y += 4;
            }

            // Human-readable stages list
            int curStage = (comp && !retryingOpt) ? e.safeStages().size() : atlas.chronicleStageIndex(e.id());
            int curProg = atlas.chronicleStageProgress(e.id());
            ctx.drawText(font, translate("chronicle_stages_label", curStage, e.safeStages().size()), left, y, CLAIM_BUTTON, false);
            y += 12;
            for (int i = 0; i < e.safeStages().size(); i++) {
                Stage st = e.safeStages().get(i);
                boolean stDone = i < curStage;
                String mark = stDone ? "✓ " : (i == curStage ? "▶ " : "• ");
                String progStr = stDone ? (st.safeCount() + "/" + st.safeCount())
                    : (i == curStage ? (curProg + "/" + st.safeCount()) : ("0/" + st.safeCount()));
                String lbl = st.label(es);
                String desc = mark + (lbl.isBlank() ? (st.kind() + " (" + st.target() + ")") : lbl) + " [" + progStr + "]";
                y = drawLeftWrapped(ctx, font, desc, left + 4, y, bodyW - 4, stDone ? COMPLETE : CARD_TEXT);
                y += 2;
            }

            // Interactive Finale controls (party lock, Sinnoh move validation, Kalos dual picker, Paldea clues/deduction, optional retry)
            if (e.isFinale() && e.finale() != null && atlas.isChronicleUnlocked(e.id())) {
                y = renderFinaleControls(ctx, font, e, trial, curStage, comp, retryingOpt, left, y, bodyW, body, mouseX, mouseY, es, atlas);
            }

            if (comp && !retryingOpt) {
                y += 4;
                ctx.drawText(font, translate("chronicle_epilogue_label"), left, y, COMPLETE, false);
                y += 11;
                y = drawLeftWrapped(ctx, font, txt.epilogue(), left + 4, y, bodyW - 4, CARD_TEXT);
            }

            y += 6;
            if (e.reward() != null) {
                String rew = translate("chronicle_reward_label", host.money().format(e.reward().cobbleDollars()));
                ctx.drawText(font, trim(font, rew, bodyW), left, y, GOLD_INK, false);
                y += 12;
            }
        }
        int detailContentH = (y + detailScroll) - body.top() + 8;
        int maxDet = Math.max(0, detailContentH - body.height());
        detailScroll = Math.max(0, Math.min(maxDet, detailScroll));
        ctx.disableScissor();

        Rect footer = new Rect(area.left(), area.bottom() - 21, area.right(), area.bottom());
        boolean hasLink = vis && e.linkedCodexId() != null && !e.linkedCodexId().isBlank();
        if (ready) {
            Rect claimBtn = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
            drawGoldenActionBtn(ctx, font, claimBtn, null, "★ " + translate("claim"), claimBtn.contains(mouseX, mouseY));
        } else if (clm) {
            Rect claimedPill = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
            drawTealActionBtn(ctx, font, claimedPill, "✓ " + translate("claimed"), false, false, mouseX, mouseY);
        }
        if (hasLink) {
            Rect linkBtn = new Rect(footer.left() + footer.width() / 2 + 2, footer.top(), footer.right(), footer.bottom());
            drawTealActionBtn(ctx, font, linkBtn, translate("chronicle_open_codex_link"), true, true, mouseX, mouseY);
        }
    }

    private int renderFinaleControls(DrawContext ctx, TextRenderer font, Entry e, ChronicleManager.TrialView trial,
                                     int curStage, boolean comp, boolean retryingOpt, int left, int y, int bodyW,
                                     Rect clip, int mouseX, int mouseY, boolean es, ClientAtlasState atlas) {
        var fin = e.finale();
        String tid = fin.trialId();
        y += 4;
        if (trial != null && trial.feedbackCode() != null && !trial.feedbackCode().isBlank()) {
            String fbKey = "chronicle_fb_" + trial.feedbackCode();
            String fb = translate(fbKey);
            y = drawLeftWrapped(ctx, font, "• " + (fb.equals(fbKey) ? trial.feedbackCode() : fb), left + 4, y, bodyW - 4, GOLD_INK);
            y += 2;
        }
        // Post-completion optional retry button (grants cosmetic distinction ONLY, never double-pays!)
        if (comp && !retryingOpt && !atlas.hasChronicleDistinction(fin.distinctionId())) {
            Rect rBtn = new Rect(left, y, left + Math.min(180, bodyW), y + 18);
            drawGoldenActionBtn(ctx, font, rBtn, null, "↻ " + translate("chronicle_retry_optional"), rBtn.contains(mouseX, mouseY));
            if (rBtn.bottom() > clip.top() && rBtn.top() < clip.bottom()) {
                detailActionHits.add(new ActionHit(rBtn, e.id(), "retry_optional", ""));
            }
            return y + 22;
        }
        if (comp && !retryingOpt) return y;

        // Team / Pair lock button for team-based finales
        boolean needsLock = ("kanto".equals(tid) && curStage == 0)
            || ("hoenn".equals(tid) && curStage == 0)
            || ("unova".equals(tid) && curStage == 0)
            || ("alola".equals(tid) && curStage == 1)
            || ("galar".equals(tid) && curStage == 0)
            || ("paradox".equals(tid) && curStage == 0);
        if (needsLock) {
            Rect lBtn = new Rect(left, y, left + Math.min(168, bodyW), y + 18);
            drawTealActionBtn(ctx, font, lBtn, translate("chronicle_lock_team"), true, true, mouseX, mouseY);
            if (lBtn.bottom() > clip.top() && lBtn.top() < clip.bottom()) {
                detailActionHits.add(new ActionHit(lBtn, e.id(), "lock_team", ""));
            }
            y += 22;
        }

        // Sinnoh Stage 2: Move-type effectiveness validator per recorded habitat
        if ("sinnoh".equals(tid) && curStage == 1 && trial != null && !trial.slotRecords().isEmpty()) {
            for (String slot : List.of("river", "cave", "mountain")) {
                String sp = trial.slotRecords().get(slot);
                if (sp == null) continue;
                String validated = trial.selections().getOrDefault(slot, "");
                List<String> defTypes = trial.recordedTypes().getOrDefault(sp, List.of());
                String rowLabel = slot.toUpperCase(Locale.ROOT) + ": " + shortSpecies(sp) + " (" + String.join("/", defTypes) + ")";
                if (!validated.isEmpty()) {
                    ctx.drawText(font, trim(font, "✓ " + rowLabel + " ← " + validated, bodyW), left + 4, y, COMPLETE, false);
                    y += 12;
                } else {
                    int cursor = sinnohTypeCursor.getOrDefault(slot, 0);
                    String pickedType = com.cobbleverse.challenges.atlas134.TypeChart.ALL_TYPES.get(
                        Math.floorMod(cursor, com.cobbleverse.challenges.atlas134.TypeChart.ALL_TYPES.size()));
                    ctx.drawText(font, trim(font, rowLabel, bodyW), left + 4, y, CARD_TEXT, false);
                    y += 10;
                    Rect cyc = new Rect(left + 4, y, left + 92, y + 16);
                    Rect val = new Rect(left + 96, y, left + 164, y + 16);
                    drawTealActionBtn(ctx, font, cyc, "< " + pickedType + " >", true, false, mouseX, mouseY);
                    drawGoldenActionBtn(ctx, font, val, null, es ? "Validar" : "Validate", val.contains(mouseX, mouseY));
                    if (cyc.bottom() > clip.top() && cyc.top() < clip.bottom()) {
                        detailActionHits.add(new ActionHit(cyc, e.id(), "_cycle_sinnoh_type", slot));
                        detailActionHits.add(new ActionHit(val, e.id(), "pick_move_type", slot + ":" + pickedType));
                    }
                    y += 20;
                }
            }
        }

        // Kalos Stage 2: Dual-type species picker (choose 3 species summing 6 unique types)
        if ("kalos".equals(tid) && curStage == 1 && trial != null && !trial.recordedTypes().isEmpty()) {
            int bx = left + 4;
            for (var en : trial.recordedTypes().entrySet()) {
                String sp = en.getKey();
                boolean sel = trial.selections().containsKey(sp);
                String lbl = (sel ? "★ " : "") + shortSpecies(sp) + " [" + String.join("/", en.getValue()) + "]";
                int bw = Math.min(bodyW - 8, Math.max(76, font.getWidth(lbl) + 12));
                if (bx + bw > left + bodyW) { bx = left + 4; y += 19; }
                Rect btn = new Rect(bx, y, bx + bw, y + 16);
                drawTealActionBtn(ctx, font, btn, trim(font, lbl, bw - 6), true, sel, mouseX, mouseY);
                if (btn.bottom() > clip.top() && btn.top() < clip.bottom()) {
                    detailActionHits.add(new ActionHit(btn, e.id(), "toggle_dual", sp));
                }
                bx += bw + 4;
            }
            y += 21;
        }

        // Paldea Stage 1: Confirm clues; Stage 3: Deduce target among the 4 logged species
        if ("paldea".equals(tid) && curStage == 0) {
            String clues = es
                ? "A: Planta/Bicho (bosque·día) · B: Hielo/Agua (nieve/río·noche) · C: Tierra/Roca (cueva/árido·día) · D: Fuego/Siniestro (montaña/árido·noche)"
                : "A: Grass/Bug (forest·day) · B: Ice/Water (snow/river·night) · C: Ground/Rock (cave/arid·day) · D: Fire/Dark (mountain/arid·night)";
            y = drawLeftWrapped(ctx, font, clues, left + 4, y, bodyW - 4, CARD_MUTED);
            y += 3;
            Rect cBtn = new Rect(left, y, left + Math.min(156, bodyW), y + 18);
            drawTealActionBtn(ctx, font, cBtn, translate("chronicle_confirm_clues"), true, true, mouseX, mouseY);
            if (cBtn.bottom() > clip.top() && cBtn.top() < clip.bottom()) {
                detailActionHits.add(new ActionHit(cBtn, e.id(), "confirm_clues", ""));
            }
            y += 22;
        } else if ("paldea".equals(tid) && curStage == 2 && trial != null && !trial.slotRecords().isEmpty()) {
            String deduced = trial.selections().getOrDefault("deduced", "");
            if (deduced.isEmpty()) {
                String clue5 = es
                    ? "Pista 5: elige la especie registrada con tipo doble prioritario (o pista fría nocturna B)."
                    : "Clue 5: pick the logged species with priority dual-typing (or cold night clue B).";
                if (trial.usedExtraHint() && trial.deductionTargetHint() != null && !trial.deductionTargetHint().isEmpty()) {
                    clue5 += " [" + trial.deductionTargetHint() + "]";
                }
                y = drawLeftWrapped(ctx, font, clue5, left + 4, y, bodyW - 4, GOLD_INK);
                y += 3;
                int bx = left + 4;
                for (var en : trial.slotRecords().entrySet()) {
                    String sp = en.getValue();
                    int bw = Math.min(bodyW - 8, Math.max(70, font.getWidth(shortSpecies(sp)) + 16));
                    if (bx + bw > left + bodyW) { bx = left + 4; y += 19; }
                    Rect dBtn = new Rect(bx, y, bx + bw, y + 16);
                    drawTealActionBtn(ctx, font, dBtn, shortSpecies(sp), true, false, mouseX, mouseY);
                    if (dBtn.bottom() > clip.top() && dBtn.top() < clip.bottom()) {
                        detailActionHits.add(new ActionHit(dBtn, e.id(), "deduce", sp));
                    }
                    bx += bw + 4;
                }
                y += 21;
            }
        }

        // Optional hint button for Sinnoh / Paldea (explicitly notes voiding optional trial)
        if (("sinnoh".equals(tid) || "paldea".equals(tid)) && curStage >= 1 && (trial == null || !trial.usedExtraHint())) {
            Rect hBtn = new Rect(left, y, left + Math.min(200, bodyW), y + 16);
            drawTealActionBtn(ctx, font, hBtn, translate("chronicle_reveal_hint"), true, false, mouseX, mouseY);
            if (hBtn.bottom() > clip.top() && hBtn.top() < clip.bottom()) {
                detailActionHits.add(new ActionHit(hBtn, e.id(), "reveal_hint", ""));
            }
            y += 20;
        }
        return y;
    }

    private static String shortSpecies(String speciesId) {
        if (speciesId == null) return "";
        int idx = speciesId.indexOf(':');
        return idx >= 0 ? speciesId.substring(idx + 1) : speciesId;
    }

    private static String resolveScenePath(Entry e, ClientAtlasState atlas) {
        if ("chr_kanto_frost_feather".equals(e.id())) {
            int st = atlas.isChronicleCompleted(e.id()) ? 3 : Math.min(3, atlas.chronicleStageIndex(e.id()) + 1);
            return "illustrations/scene_kanto_frost_" + st;
        }
        // Only redirect the shared stock placeholder. Honour custom scene paths.
        if ("illustrations/scene_kanto_glacier".equals(e.scene())) {
            return switch (e.id()) {
                case "chr_kanto_thunder_static", "chr_kanto_storm_relay" -> "illustrations/scene_kanto_storm";
                case "chr_kanto_cinder_plume", "chr_kanto_magma_updraft" -> "illustrations/scene_kanto_magma";
                case "chr_kanto_helix_resonance" -> "illustrations/scene_kanto_lab";
                default -> e.scene();
            };
        }
        return e.scene() == null ? "" : e.scene();
    }

    // -------------------------------------------------------------------------
    // 4. Redesigned Visual Collection Archive (Badges, Trophies, Relics, Titles, History)
    // -------------------------------------------------------------------------

    void renderArchive(DrawContext ctx, Rect area, int mouseX, int mouseY, LegendsCodexView.Host host) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null) return;
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        boolean es = host.isSpanish();
        var cd = atlas.chronicles();

        archiveTitleHits.clear();
        plate(ctx, area.left(), area.top(), area.right(), area.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(area.left() + 1, area.top() + 1, area.right() - 1, area.bottom() - 1);

        int x = area.left() + 6;
        int w = area.width() - 12;
        int y = area.top() + 6 - archiveScroll;

        // 1. Visual Collection Hero Bar (454 total = 294 Codex + 160 Chronicles)
        CodexGuide.Totals codexTot = atlas.totals("");
        int totalDone = codexTot.completed() + cd.completed().size();
        int totalAll = 294 + 160;
        int pct = totalAll == 0 ? 0 : (100 * totalDone / totalAll);
        int secretsDone = 0;
        for (Entry e : cat.entries()) if (e.isSecret() && atlas.isChronicleCompleted(e.id())) secretsDone++;

        plate(ctx, x, y, x + w, y + 54, HEADER_LINE, HEADER);
        String heroLine = translate("atlas135_collection_pct", pct, totalDone, totalAll);
        ctx.drawText(font, trim(font, heroLine, w - 12), x + 6, y + 5, AQUA, false);
        ctx.fill(x + 6, y + 16, x + w - 6, y + 22, OUTLINE);
        ctx.fill(x + 7, y + 17, x + 7 + ((w - 14) * totalDone / Math.max(1, totalAll)), y + 21, AQUA);

        // 4 visual stat tiles side-by-side
        int tileW = (w - 18) / 4;
        String[] statLabels = {
            es ? "Códice" : "Codex",
            es ? "Crónicas" : "Chronicles",
            es ? "★ Shiny" : "★ Shiny",
            es ? "Secretos" : "Secrets"
        };
        String[] statVals = {
            codexTot.completed() + "/294",
            cd.completed().size() + "/160",
            codexTot.shinyCompleted() + "/35",
            secretsDone + "/30"
        };
        int[] statColors = {AQUA, WHITE, MILESTONE_GOLD_BACKGROUND, DISPLAY_MUTED};
        for (int i = 0; i < 4; i++) {
            int tx = x + 6 + i * (tileW + 2);
            plate(ctx, tx, y + 26, tx + tileW, y + 49, OUTLINE, TAB_IDLE);
            ctx.drawText(font, trim(font, statLabels[i], tileW - 4), tx + 3, y + 29, DISPLAY_MUTED, false);
            ctx.drawText(font, trim(font, statVals[i], tileW - 4), tx + 3, y + 39, statColors[i], false);
        }
        y += 60;

        // 2. Titles & Master Seal Shelf
        ctx.drawText(font, translate("chronicle_titles_heading"), x, y, AQUA, false);
        y += 12;
        boolean masterUnlocked = cd.titles().contains(ChronicleManager.MASTER_TITLE_ID);
        boolean masterSelected = ChronicleManager.MASTER_TITLE_ID.equals(cd.selectedTitle());
        String masterName = cat.masterTitle() == null ? "Maestro del Atlas" : cat.masterTitle().displayName(es);
        Rect mRect = new Rect(x, y, x + w, y + 24);
        plate(ctx, mRect.left(), mRect.top(), mRect.right(), mRect.bottom(),
            masterSelected ? AQUA : masterUnlocked ? MILESTONE_GOLD : OUTLINE,
            masterUnlocked ? MILESTONE_GOLD_BACKGROUND : HEADER);
        drawChronicleTex(ctx, masterUnlocked ? "trophies/trophy_atlas_master" : "indicators/ind_locked", x + 4, y + 4, 16);
        String mLabel = masterName + (masterSelected ? " ✓" : masterUnlocked ? " ★" : " (160/160)");
        ctx.drawText(font, trim(font, mLabel, w - 28), x + 24, y + 8, masterUnlocked ? GOLD_INK : DISPLAY_MUTED, false);
        if (masterUnlocked) archiveTitleHits.add(new TitleHit(mRect, ChronicleManager.MASTER_TITLE_ID));
        y += 28;

        // 3. Visual 10-Region Gallery (2 columns x 5 rows with miniature regional map, badge & trophy!)
        ctx.drawText(font, translate("chronicle_regions_heading"), x, y, AQUA, false);
        y += 12;
        int cols = w >= 280 ? 2 : 1;
        int cellW = cols == 2 ? (w - 4) / 2 : w;
        int cellH = 44;
        List<RegionInfo> regions = cat.regions();
        for (int i = 0; i < regions.size(); i++) {
            RegionInfo reg = regions.get(i);
            int col = i % cols;
            int row = i / cols;
            int cx = x + col * (cellW + 4);
            int cy = y + row * (cellH + 4);
            boolean hasBadge = cd.badges().contains("badge_" + reg.slug());
            boolean hasTrophy = cd.trophies().contains("trophy_" + reg.slug());
            boolean hasTitle = cd.titles().contains(reg.titleId());
            int rDone = 0;
            for (Entry e : cat.entriesForRegion(reg.id())) if (atlas.isChronicleCompleted(e.id())) rDone++;
            CodexGuide.Totals rt = atlas.totals(reg.id());

            Rect cardRect = new Rect(cx, cy, cx + cellW, cy + cellH);
            plate(ctx, cx, cy, cx + cellW, cy + cellH, hasBadge ? COMPLETE : HEADER_LINE, HEADER);
            // Mini regional map strip on left (36x36)
            Identifier rMap = host.icons().regionalMap(reg.slug());
            plate(ctx, cx + 4, cy + 4, cx + 40, cy + 40, OUTLINE, OUTLINE);
            if (rMap != null) {
                ctx.drawTexture(rMap, cx + 5, cy + 5, 34, 34, 90f, 0f, 270, 270, 480, 270);
            } else {
                drawChronicleTex(ctx, reg.landscapeIcon(), cx + 5, cy + 5, 34);
            }
            // Badge & trophy icons on top-right of card
            drawChronicleTex(ctx, hasBadge ? reg.badgeIcon() : "indicators/ind_locked", cx + cellW - 38, cy + 4, 16);
            drawChronicleTex(ctx, hasTrophy ? reg.trophyIcon() : "indicators/ind_locked", cx + cellW - 20, cy + 4, 16);

            int tx = cx + 44;
            int tw = Math.max(30, cellW - 86);
            ctx.drawText(font, trim(font, reg.displayName(es), tw), tx, cy + 5, WHITE, false);
            String cLine = "C " + rt.completed() + "/" + rt.all() + " · Cr " + rDone + "/16";
            ctx.drawText(font, trim(font, cLine, cellW - 48), tx, cy + 17, AQUA, false);
            // Dual progress bars
            int barW = Math.max(24, cellW - 50);
            ctx.fill(tx, cy + 29, tx + barW, cy + 33, OUTLINE);
            if (rt.all() > 0) ctx.fill(tx, cy + 29, tx + (barW * rt.completed() / rt.all()), cy + 33, AQUA);
            ctx.fill(tx, cy + 35, tx + barW, cy + 39, OUTLINE);
            ctx.fill(tx, cy + 35, tx + (barW * rDone / 16), cy + 39, COMPLETE_BACKGROUND);
            if (hasTitle) archiveTitleHits.add(new TitleHit(cardRect, reg.titleId()));
        }
        y += ((regions.size() + cols - 1) / cols) * (cellH + 4) + 6;

        // 4. Relics Showcase Shelf (all 10 regional relics)
        ctx.drawText(font, es ? "Reliquias Regionales" : "Regional Relics", x, y, AQUA, false);
        y += 12;
        plate(ctx, x, y, x + w, y + 32, OUTLINE, HEADER);
        int slotSpan = Math.max(20, (w - 8) / REGION_RELICS.length);
        for (int i = 0; i < REGION_RELICS.length; i++) {
            int rx = x + 4 + i * slotSpan + (slotSpan - 22) / 2;
            boolean unlocked = i < regions.size() && cd.badges().contains("badge_" + regions.get(i).slug());
            plate(ctx, rx, y + 4, rx + 24, y + 28, unlocked ? MILESTONE_GOLD : OUTLINE, OUTLINE);
            drawChronicleTex(ctx, REGION_RELICS[i], rx + 2, y + 6, 20);
            if (!unlocked) ctx.fill(rx + 2, y + 6, rx + 22, y + 26, 0x88153542);
        }
        y += 38;

        // 4b. 1.4.1 Regional Finale Cosmetic Distinctions Shelf (10 unique 32x32 emblems!)
        ctx.drawText(font, translate("chronicle_distinctions_heading"), x, y, MILESTONE_GOLD_BACKGROUND, false);
        y += 12;
        plate(ctx, x, y, x + w, y + 36, MILESTONE_GOLD, HEADER);
        int distSpan = Math.max(20, (w - 8) / Math.max(1, regions.size()));
        for (int i = 0; i < regions.size(); i++) {
            Entry fin = cat.finaleForRegion(regions.get(i).id());
            if (fin == null || fin.finale() == null) continue;
            int dx = x + 4 + i * distSpan + (distSpan - 24) / 2;
            boolean earned = atlas.hasChronicleDistinction(fin.finale().distinctionId());
            Rect dRect = new Rect(dx, y + 5, dx + 26, y + 31);
            plate(ctx, dRect.left(), dRect.top(), dRect.right(), dRect.bottom(), earned ? MILESTONE_GOLD : OUTLINE, OUTLINE);
            drawChronicleTex(ctx, fin.finale().distinctionIcon(), dx + 3, y + 8, 20);
            if (!earned) ctx.fill(dx + 3, y + 8, dx + 23, y + 28, 0x99153542);
            if (earned && "title".equals(fin.finale().distinctionKind())) {
                archiveTitleHits.add(new TitleHit(dRect, fin.finale().distinctionId()));
            }
        }
        y += 42;

        // 5. Completion History with Dates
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
        int contentH = (y + archiveScroll) - area.top() + 8;
        int maxArc = Math.max(0, contentH - area.height());
        archiveScroll = Math.max(0, Math.min(maxArc, archiveScroll));
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // 5. Input Handling
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button, Rect mainArea, int regionIndex,
                         boolean mapMode, boolean showMapSearch, boolean archiveMode,
                         LegendsCodexView.Host host, Callback cb) {
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return false;
        if (archiveMode) {
            for (TitleHit hit : archiveTitleHits) {
                if (hit.rect.contains(mx, my)) {
                    ClientChallengeState.requestChronicleTitle(hit.titleId);
                    host.playClick();
                    return true;
                }
            }
            return true;
        }
        if (detailId != null) {
            Entry e = cat.entry(detailId);
            Rect back = new Rect(mainArea.left(), mainArea.top(), mainArea.left() + 52, mainArea.top() + 17);
            if (back.contains(mx, my)) { detailId = null; host.playClick(); return true; }
            for (ActionHit hit : detailActionHits) {
                if (hit.rect.contains(mx, my)) {
                    if ("_cycle_sinnoh_type".equals(hit.action)) {
                        sinnohTypeCursor.merge(hit.arg, 1, Integer::sum);
                    } else {
                        ClientChallengeState.requestChronicleAction(hit.chronicleId, hit.action, hit.arg);
                    }
                    host.playClick();
                    return true;
                }
            }
            if (e != null) {
                Rect footer = new Rect(mainArea.left(), mainArea.bottom() - 21, mainArea.right(), mainArea.bottom());
                boolean vis = host.atlas().isChronicleVisible(e);
                boolean hasLink = vis && e.linkedCodexId() != null && !e.linkedCodexId().isBlank();
                if (host.atlas().isChronicleReady(e.id())) {
                    Rect claimBtn = hasLink ? new Rect(footer.left(), footer.top(), footer.left() + footer.width() / 2 - 2, footer.bottom()) : footer;
                    if (claimBtn.contains(mx, my)) {
                        ClientChallengeState.requestChronicleClaim(e.id());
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

        RegionInfo reg = activeRegion(cat, regionIndex);
        RegionPlan plan = planFor(cat, reg.id());
        ViewportState cam = camera.viewport("chr:" + reg.id());

        if (mapMode) {
            Rect mc = mapCanvas(mainArea);
            Rect sc = inspectorPanel(mainArea);

            if (showMapSearch && overlaySearchRect(mc).contains(mx, my)) {
                searchFocused = true;
                if (!searchQuery.isEmpty() && mx >= overlaySearchRect(mc).right() - 14) {
                    searchQuery = "";
                    host.playClick();
                }
                return true;
            }
            searchFocused = false;

            if (sc.width() >= 96 && inspectorPrimaryBtn(sc).contains(mx, my)) {
                Entry focus = resolveStableFocus(cat, reg.id(), host.atlas(), null, true);
                if (focus != null) {
                    if (host.atlas().isChronicleReady(focus.id())) {
                        ClientChallengeState.requestChronicleClaim(focus.id());
                    } else {
                        detailId = focus.id();
                        detailScroll = 0;
                        detailOpenedAtMs = System.currentTimeMillis();
                    }
                    host.playClick();
                    return true;
                }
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
                locateNextActive(reg, plan, mc, host.atlas());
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
            if (mc.contains(mx, my) && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                dragging = true; draggedMoved = false; lastDragX = mx; lastDragY = my;
                return true;
            }
            return false;
        }

        // List mode clicks
        Rect sb = listSearchRect(mainArea);
        searchFocused = sb.contains(mx, my);
        if (searchFocused) {
            if (!searchQuery.isEmpty() && mx >= sb.right() - 14) {
                searchQuery = ""; listScroll = 0; host.playClick();
            }
            return true;
        }
        Rect vp = new Rect(mainArea.left(), sb.bottom() + 3, mainArea.right(), mainArea.bottom());
        if (vp.contains(mx, my)) {
            int idx = ((int) my - vp.top() - 4 + listScroll) / ROW_H;
            if (idx >= 0 && idx < cachedFiltered.size()) {
                Entry e = cachedFiltered.get(idx);
                int y = vp.top() + 4 + idx * ROW_H - listScroll;
                if (host.atlas().isChronicleReady(e.id())) {
                    Rect cbtn = new Rect(vp.right() - 62, y + 11, vp.right() - 8, y + 29);
                    if (cbtn.contains(mx, my)) {
                        ClientChallengeState.requestChronicleClaim(e.id());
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

    boolean mouseDragged(double mx, double my, int button, Rect mainArea, int regionIndex, boolean mapMode) {
        if (!mapMode || !dragging || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
        if (cat == null || cat.regions().isEmpty()) return false;
        RegionInfo reg = activeRegion(cat, regionIndex);
        RegionPlan plan = planFor(cat, reg.id());
        Rect mc = mapCanvas(mainArea);
        double dx = mx - lastDragX, dy = my - lastDragY;
        if (dx * dx + dy * dy > 9.0) draggedMoved = true;
        camera.viewport("chr:" + reg.id()).panBy((float) dx, (float) dy, mc.width(), mc.height(),
            plan.contentWidth(), plan.contentHeight());
        lastDragX = mx; lastDragY = my;
        return true;
    }

    boolean mouseReleased(double mx, double my, int button, Rect mainArea, int regionIndex,
                          boolean mapMode, LegendsCodexView.Host host) {
        if (!dragging || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        dragging = false;
        if (mapMode && !draggedMoved && detailId == null) {
            ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
            if (cat != null && !cat.regions().isEmpty()) {
                RegionInfo reg = activeRegion(cat, regionIndex);
                RegionPlan plan = planFor(cat, reg.id());
                Rect mc = mapCanvas(mainArea);
                ViewportState cam = camera.viewport("chr:" + reg.id());
                if (mc.contains(mx, my)) {
                    for (MapNode n : CodexMapLayout.visibleNodes(plan, cam, mc.width(), mc.height())) {
                        if (CodexMapLayout.toScreen(n, cam, mc.left(), mc.top()).contains(mx, my)) {
                            if (n.id().equals(pinnedMapId)) {
                                detailId = n.id(); detailScroll = 0; detailOpenedAtMs = System.currentTimeMillis();
                            } else {
                                pinnedMapId = n.id();
                                lastShownMapId = n.id();
                                inspectorScroll = 0;
                                focusChangedAtMs = System.currentTimeMillis();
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

    boolean mouseScrolled(double mx, double my, double amount, Rect mainArea, int regionIndex,
                          boolean mapMode, boolean archiveMode) {
        if (archiveMode) {
            archiveScroll = Math.max(0, archiveScroll - (int) Math.round(amount * 26));
            return true;
        }
        if (detailId != null) {
            detailScroll = Math.max(0, detailScroll - (int) Math.round(amount * 22));
            return true;
        }
        if (mapMode) {
            Rect sc = inspectorPanel(mainArea);
            if (sc.width() >= 96 && sc.contains(mx, my)) {
                inspectorScroll = Math.max(0, inspectorScroll - (int) Math.round(amount * 18));
                return true;
            }
            ChronicleCatalog cat = ClientAtlasState.chroniclesCatalog();
            if (cat == null || cat.regions().isEmpty()) return false;
            RegionInfo reg = activeRegion(cat, regionIndex);
            RegionPlan plan = planFor(cat, reg.id());
            Rect mc = mapCanvas(mainArea);
            if (!mc.contains(mx, my)) return false;
            float factor = amount > 0 ? 1.15f : 0.87f;
            camera.viewport("chr:" + reg.id()).zoomAt(factor, mx, my, mc.left(), mc.top(),
                mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
            return true;
        }
        listScroll = Math.max(0, listScroll - (int) Math.round(amount * 28));
        return true;
    }

    boolean keyPressed(int keyCode, Rect mainArea, int regionIndex, boolean mapMode, LegendsCodexView.Host host) {
        if (searchFocused && detailId == null) {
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
            RegionInfo reg = activeRegion(cat, regionIndex);
            RegionPlan plan = planFor(cat, reg.id());
            Rect mc = mapCanvas(mainArea);
            ViewportState cam = camera.viewport("chr:" + reg.id());
            return switch (keyCode) {
                case GLFW.GLFW_KEY_LEFT -> { cam.panBy(44f, 0f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_RIGHT -> { cam.panBy(-44f, 0f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_UP -> { cam.panBy(0f, 44f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_DOWN -> { cam.panBy(0f, -44f, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> { cam.zoomAt(1.2f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> { cam.zoomAt(0.83f, mc.left() + mc.width() * 0.5, mc.top() + mc.height() * 0.5, mc.left(), mc.top(), mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_F -> { cam.fitToViewport(mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight()); yield true; }
                case GLFW.GLFW_KEY_L -> { locateNextActive(reg, plan, mc, host.atlas()); yield true; }
                case GLFW.GLFW_KEY_R -> { cam.reset(); yield true; }
                case GLFW.GLFW_KEY_M -> { showMinimap = !showMinimap; yield true; }
                default -> false;
            };
        }
        return false;
    }

    boolean charTyped(char chr) {
        if (!searchFocused || detailId != null) return false;
        if (Character.isISOControl(chr) || searchQuery.length() >= 48) return true;
        searchQuery += chr;
        listScroll = 0;
        return true;
    }

    private void locateNextActive(RegionInfo reg, RegionPlan plan, Rect mc, ClientAtlasState atlas) {
        MapNode target = null;
        for (MapNode n : plan.nodes()) {
            if (atlas.isChronicleReady(n.id())) { target = n; break; }
            if (target == null && atlas.isChronicleUnlocked(n.id()) && !atlas.isChronicleCompleted(n.id())) target = n;
        }
        if (target == null && !plan.nodes().isEmpty()) target = plan.nodes().getFirst();
        if (target != null) {
            pinnedMapId = target.id();
            lastShownMapId = target.id();
            camera.viewport("chr:" + reg.id()).centerOn(target, mc.width(), mc.height(), plan.contentWidth(), plan.contentHeight());
        }
    }

    private static int drawCenteredWrappedClipped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color, int viewTop, int viewBottom) {
        for (OrderedText line : font.wrapLines(Text.literal(text), Math.max(16, width))) {
            if (LegendsCodexView.lineFitsVertically(y, 9, viewTop, viewBottom)) {
                int lw = font.getWidth(line);
                ctx.drawText(font, line, left + Math.max(0, (width - lw) / 2), y, color, false);
            }
            y += 10;
        }
        return y;
    }

    private static int drawLeftWrapped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color) {
        for (OrderedText line : font.wrapLines(Text.literal(text), Math.max(16, width))) {
            ctx.drawText(font, line, left, y, color, false);
            y += 10;
        }
        return y;
    }

    private static int drawLeftWrappedClipped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color, int viewTop, int viewBottom) {
        for (OrderedText line : font.wrapLines(Text.literal(text), Math.max(16, width))) {
            if (LegendsCodexView.lineFitsVertically(y, 9, viewTop, viewBottom)) {
                ctx.drawText(font, line, left, y, color, false);
            }
            y += 10;
        }
        return y;
    }
}

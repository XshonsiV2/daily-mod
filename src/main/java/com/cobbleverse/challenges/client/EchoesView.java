package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.LivingAtlasRenderer.*;
import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import com.cobbleverse.challenges.echoes140.EchoesCatalog;
import com.cobbleverse.challenges.echoes140.EchoesCatalog.*;
import com.cobbleverse.challenges.echoes140.EchoesManager;
import com.cobbleverse.challenges.echoes140.EchoesManager.CompactSnapshot;
import com.cobbleverse.challenges.echoes140.EchoesManager.JournalEntry;
import com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView;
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

/**
 * Daily Quest 1.4.0 — Echoes of the Atlas integrated workbench inside the Living Atlas.
 * Handles:
 *  - [Ecos] section: Echoes & 10 Regional Mysteries (with live Interactive Glyph Puzzle Solver + Global Story),
 *    15 Multi-Stage Expeditions (field/deep routes, pause/resume, Companion Synergy, Co-op rooms),
 *    Researcher Ranks (8) & Specialties (7), and Companion Bond + Shared Memories.
 *  - [Archivo] expanded sub-views: Personal Adventure Journal (with Favorites), 20-Relic Gallery + 4 Sets,
 *    and Unlockable Atlas Customizations (Classic 1.2.0 always available).
 */
final class EchoesView {
    enum EchoSub { ECHOES_MYSTERIES, EXPEDITIONS, RESEARCHER, COMPANION }
    enum ArchiveSub { OVERVIEW, JOURNAL, RELICS, CUSTOMIZE }

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());
    private static final Map<String, Identifier> TEX_CACHE = new ConcurrentHashMap<>();

    private EchoSub echoSub = EchoSub.ECHOES_MYSTERIES;
    private ArchiveSub archiveSub = ArchiveSub.OVERVIEW;
    private boolean showIntroForce = false;
    private boolean journalFavOnly = false;

    private String selectedItemKey = "mys:mys_kanto_forgotten_project"; // mys:<id> | echo:<id> | story:<idx>
    private String selectedExpId = "exp_meadow_survey";
    private String chosenExpRoute = "field";
    private String selectedRelicId = "rel_kanto_helix";

    // Live interactive puzzle glyph input (up to 3 glyphs)
    private String puzzleInputId = "";
    private final List<String> puzzleInput = new ArrayList<>(3);
    private String puzzleFeedback = "";

    private int leftScroll = 0;
    private int rightScroll = 0;
    private int mainScroll = 0;

    // Click hitboxes populated cleanly during render (zero geometry drift!)
    private final List<ClickHit> clickHits = new ArrayList<>();
    private record ClickHit(Rect rect, Runnable action) {}

    static void clearCaches() {
        TEX_CACHE.clear();
    }

    ArchiveSub archiveSub() { return archiveSub; }

    private static Identifier tex(String relGuiPath) {
        return TEX_CACHE.computeIfAbsent(relGuiPath,
            k -> Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/" + k + ".png"));
    }

    private static void drawTex(DrawContext ctx, String relGuiPath, int x, int y, int size) {
        if (relGuiPath == null || relGuiPath.isBlank() || size <= 0) return;
        AtlasIcons.drawPixelAligned(ctx, tex(relGuiPath), x, y, size, size, 0.0F);
    }

    // -------------------------------------------------------------------------
    // 1. [Ecos] Main Workbench
    // -------------------------------------------------------------------------

    void renderEchoes(DrawContext ctx, Rect mainArea, int mouseX, int mouseY, LegendsCodexView.Host host) {
        EchoesCatalog cat = ClientAtlasState.echoesCatalog();
        if (cat == null) return;
        CompactSnapshot snap = host.atlas().echoes();
        TextRenderer font = host.font();
        boolean es = host.isSpanish();
        clickHits.clear();

        // Sub-navigation strip (4 compact pills + [?] intro guide button)
        int top = mainArea.top();
        int subH = 16;
        int guideW = 18;
        int pillsW = mainArea.width() - guideW - 4;
        String[] labels = {
            translate("echoes140_sub_echoes"),
            translate("echoes140_sub_expeditions"),
            translate("echoes140_sub_researcher"),
            translate("echoes140_sub_companion")
        };
        EchoSub[] subs = EchoSub.values();
        for (int i = 0; i < 4; i++) {
            int l = mainArea.left() + pillsW * i / 4;
            int r = mainArea.left() + pillsW * (i + 1) / 4 - 2;
            Rect btn = new Rect(l, top, r, top + subH);
            EchoSub target = subs[i];
            drawTealActionBtn(ctx, font, btn, labels[i], true, echoSub == target, mouseX, mouseY);
            clickHits.add(new ClickHit(btn, () -> {
                echoSub = target;
                leftScroll = 0;
                rightScroll = 0;
                mainScroll = 0;
                host.playClick();
            }));
        }
        Rect guideBtn = new Rect(mainArea.right() - guideW, top, mainArea.right(), top + subH);
        drawTealActionBtn(ctx, font, guideBtn, "?", true, showIntroForce || !snap.introDismissed(), mouseX, mouseY);
        clickHits.add(new ClickHit(guideBtn, () -> {
            showIntroForce = !showIntroForce;
            host.playClick();
        }));

        int contentTop = top + subH + 4;

        // Optional brief skippable Field Guide intro banner
        if (showIntroForce || !snap.introDismissed()) {
            String dismissText = translate("echoes140_intro_dismiss");
            int btnW = Math.max(52, font.getWidth(dismissText) + 14);
            int tw = Math.max(60, mainArea.width() - btnW - 18);
            List<OrderedText> lines = font.wrapLines(Text.literal(translate("echoes140_intro_body")), tw);
            IntroBannerLayout bl = computeIntroBanner(mainArea.width(), font.getWidth(dismissText), lines.size());
            Rect intro = new Rect(mainArea.left(), contentTop, mainArea.right(), contentTop + bl.height());
            plate(ctx, intro.left(), intro.top(), intro.right(), intro.bottom(), MILESTONE_GOLD, HEADER);
            int btnH = 18;
            int btnTop = intro.top() + Math.max(4, (bl.height() - btnH) / 2);
            Rect okBtn = new Rect(intro.right() - bl.btnWidth() - 5, btnTop, intro.right() - 5, btnTop + btnH);
            ctx.drawText(font, trim(font, translate("echoes140_intro_title"), bl.textWidth()), intro.left() + 6, intro.top() + 4, MILESTONE_GOLD_BACKGROUND, false);
            for (int i = 0; i < lines.size(); i++) {
                ctx.drawText(font, lines.get(i), intro.left() + 6, intro.top() + 15 + i * 9, DISPLAY_MUTED, false);
            }
            drawGoldenActionBtn(ctx, font, okBtn, null, dismissText, okBtn.contains(mouseX, mouseY));
            clickHits.add(new ClickHit(okBtn, () -> {
                showIntroForce = false;
                ClientChallengeState.requestEchoes("intro:dismiss");
                host.playClick();
            }));
            contentTop = intro.bottom() + 4;
        }

        Rect body = new Rect(mainArea.left(), contentTop, mainArea.right(), mainArea.bottom());
        if (body.height() < 40) return;

        switch (echoSub) {
            case ECHOES_MYSTERIES -> renderEchoesAndMysteries(ctx, body, cat, snap, es, mouseX, mouseY, host);
            case EXPEDITIONS -> renderExpeditions(ctx, body, cat, snap, es, mouseX, mouseY, host);
            case RESEARCHER -> renderResearcher(ctx, body, cat, snap, es, mouseX, mouseY, host);
            case COMPANION -> renderCompanion(ctx, body, cat, snap, es, mouseX, mouseY, host);
        }
    }

    // -------------------------------------------------------------------------
    // 1A. Echoes, 10 Regional Mysteries, Interactive Puzzles & Global Story
    // -------------------------------------------------------------------------

    private void renderEchoesAndMysteries(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                                          boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int leftW = Math.max(120, body.width() * 52 / 100);
        Rect left = new Rect(body.left(), body.top(), body.left() + leftW, body.bottom());
        Rect right = new Rect(left.right() + 4, body.top(), body.right(), body.bottom());

        // LEFT: Scrollable catalog of Mysteries, Discovered Echoes, and Global Story Chapters
        plate(ctx, left.left(), left.top(), left.right(), left.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(left.left() + 1, left.top() + 1, left.right() - 1, left.bottom() - 1);
        int x = left.left() + 4;
        int w = left.width() - 8;
        int y = left.top() + 5 - leftScroll;

        // Group 1: 10 Great Regional Mysteries
        ctx.drawText(font, es ? "◆ 10 Grandes Misterios Regionales" : "◆ 10 Great Regional Mysteries", x + 2, y, AQUA, false);
        y += 12;
        for (MysteryDef m : cat.mysteries()) {
            String key = "mys:" + m.id();
            boolean sel = key.equals(selectedItemKey);
            boolean comp = snap.completedMysteries().contains(m.id());
            boolean clm = snap.claimedMysteries().contains(m.id());
            boolean ready = comp && !clm;
            Rect row = new Rect(x, y, x + w, y + 24);
            if (row.bottom() > left.top() && row.top() < left.bottom()) {
                boolean hov = left.contains(mouseX, mouseY) && row.contains(mouseX, mouseY);
                int border = sel ? AQUA : ready ? MILESTONE_GOLD : clm ? COMPLETE : OUTLINE;
                int bg = sel ? TAB_SELECTED : ready ? MILESTONE_GOLD_BACKGROUND : clm ? COMPLETE_BACKGROUND : hov ? CARD_HOVER : CARD;
                plate(ctx, row.left(), row.top(), row.right(), row.bottom(), border, bg);
                drawTex(ctx, m.icon(), row.left() + 3, row.top() + 3, 18);
                int ink = sel ? WHITE : ready ? GOLD_INK : CARD_TEXT;
                ctx.drawText(font, trim(font, m.title().get(es), w - 44), row.left() + 24, row.top() + 4, ink, false);
                String stStr = clm ? "✓" : ready ? "★" : (snap.solvedPuzzles().contains(m.puzzleId()) ? "✦" : (snap.mysteryStageIndex().getOrDefault(m.id(), 0) + "/" + m.safeStages().size()));
                ctx.drawText(font, stStr, row.right() - font.getWidth(stStr) - 5, row.top() + 8, sel ? AQUA : ready ? GOLD_INK : CARD_MUTED, false);
                clickHits.add(new ClickHit(row, () -> {
                    selectedItemKey = key;
                    rightScroll = 0;
                    puzzleFeedback = "";
                    host.playClick();
                }));
            }
            y += 26;
        }

        // Group 2: Echoes of the Atlas (Discovered + Mystery Counter)
        y += 4;
        String echoHdr = (es ? "✦ Ecos Detectados (" : "✦ Detected Echoes (") + snap.discoveredEchoes().size() + "/" + cat.echoes().size() + ")";
        ctx.drawText(font, echoHdr, x + 2, y, MILESTONE_GOLD_BACKGROUND, false);
        y += 12;
        if (snap.discoveredEchoes().isEmpty()) {
            ctx.drawText(font, trim(font, es ? "Explora biomas, lluvias o escanea para detectar Ecos." : "Explore biomes, rain, or scan wild Pokémon to detect Echoes.", w - 4),
                x + 2, y, DISPLAY_MUTED, false);
            y += 14;
        } else {
            for (EchoDef ec : cat.echoes()) {
                if (!snap.discoveredEchoes().contains(ec.id())) continue;
                String key = "echo:" + ec.id();
                boolean sel = key.equals(selectedItemKey);
                boolean comp = snap.completedEchoes().contains(ec.id());
                boolean clm = snap.claimedEchoes().contains(ec.id());
                boolean ready = comp && !clm;
                Rect row = new Rect(x, y, x + w, y + 24);
                if (row.bottom() > left.top() && row.top() < left.bottom()) {
                    boolean hov = left.contains(mouseX, mouseY) && row.contains(mouseX, mouseY);
                    int border = sel ? AQUA : ready ? MILESTONE_GOLD : clm ? COMPLETE : HEADER_LINE;
                    int bg = sel ? TAB_SELECTED : ready ? MILESTONE_GOLD_BACKGROUND : clm ? COMPLETE_BACKGROUND : hov ? TAB_HOVER : HEADER;
                    plate(ctx, row.left(), row.top(), row.right(), row.bottom(), border, bg);
                    drawTex(ctx, ec.icon(), row.left() + 3, row.top() + 3, 18);
                    ctx.drawText(font, trim(font, ec.title().get(es), w - 44), row.left() + 24, row.top() + 4, ready && !sel ? GOLD_INK : WHITE, false);
                    String rTag = clm ? "✓" : ready ? "★" : ec.rarity().toUpperCase(Locale.ROOT).substring(0, 1);
                    ctx.drawText(font, rTag, row.right() - font.getWidth(rTag) - 5, row.top() + 8, AQUA, false);
                    clickHits.add(new ClickHit(row, () -> {
                        selectedItemKey = key;
                        rightScroll = 0;
                        host.playClick();
                    }));
                }
                y += 26;
            }
        }

        // Group 3: Global Story Chapters ("El Primer Cartógrafo")
        y += 4;
        ctx.drawText(font, trim(font, translate("echoes140_story_heading"), w - 4), x + 2, y, AQUA, false);
        y += 12;
        for (StoryChapterDef ch : cat.storyChapters()) {
            boolean unlocked = snap.completedMysteries().size() >= ch.mysteriesRequired()
                && snap.completedEchoes().size() >= ch.echoesRequired();
            String key = "story:" + ch.chapter();
            boolean sel = key.equals(selectedItemKey);
            Rect row = new Rect(x, y, x + w, y + 20);
            if (row.bottom() > left.top() && row.top() < left.bottom()) {
                plate(ctx, row.left(), row.top(), row.right(), row.bottom(), sel ? AQUA : OUTLINE,
                    sel ? TAB_SELECTED : unlocked ? HEADER : OUTLINE);
                String lbl = unlocked ? ch.title().get(es)
                    : ("🔒 " + ch.title().get(es) + " (" + ch.mysteriesRequired() + "M/" + ch.echoesRequired() + "E)");
                ctx.drawText(font, trim(font, lbl, w - 10), row.left() + 5, row.top() + 6, unlocked ? WHITE : DISPLAY_MUTED, false);
                if (unlocked) {
                    clickHits.add(new ClickHit(row, () -> {
                        selectedItemKey = key;
                        rightScroll = 0;
                        host.playClick();
                    }));
                }
            }
            y += 22;
        }

        int leftContentH = (y + leftScroll) - left.top() + 6;
        leftScroll = Math.max(0, Math.min(Math.max(0, leftContentH - left.height()), leftScroll));
        ctx.disableScissor();

        // RIGHT: Interactive Inspector (Mystery + Live Glyph Puzzle / Echo / Global Story)
        drawInspectorChrome(ctx, right, false);
        if (selectedItemKey.startsWith("mys:")) {
            MysteryDef m = cat.mystery(selectedItemKey.substring(4));
            if (m != null) renderMysteryInspector(ctx, right, cat, snap, m, es, mouseX, mouseY, host);
        } else if (selectedItemKey.startsWith("echo:")) {
            EchoDef e = cat.echo(selectedItemKey.substring(5));
            if (e != null) renderEchoInspector(ctx, right, snap, e, es, mouseX, mouseY, host);
        } else if (selectedItemKey.startsWith("story:")) {
            int chNum = Integer.parseInt(selectedItemKey.substring(6));
            StoryChapterDef ch = cat.storyChapters().stream().filter(c -> c.chapter() == chNum).findFirst().orElse(null);
            if (ch != null) renderStoryInspector(ctx, right, ch, es, host);
        }
    }

    private void renderMysteryInspector(DrawContext ctx, Rect sc, EchoesCatalog cat, CompactSnapshot snap,
                                        MysteryDef m, boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int px = sc.left() + 7;
        int w = sc.width() - 19;
        boolean comp = snap.completedMysteries().contains(m.id());
        boolean clm = snap.claimedMysteries().contains(m.id());
        boolean ready = comp && !clm;
        boolean tracked = m.id().equals(snap.trackedId());

        Rect bottomBtn = new Rect(sc.left() + 6, sc.bottom() - 24, sc.right() - 6, sc.bottom() - 5);
        Rect view = new Rect(sc.left() + 4, sc.top() + 4, sc.right() - 4, bottomBtn.top() - 4);
        ctx.enableScissor(view.left(), view.top(), view.right(), view.bottom());

        int y = view.top() + 2 - rightScroll;
        if (y + 36 > view.top() && y < view.bottom()) {
            drawTex(ctx, m.icon(), sc.left() + (sc.width() - 36) / 2, y, 36);
        }
        y += 39;
        if (y + 18 <= view.bottom() && y >= view.top()) {
            drawNameBanner(ctx, font, px - 1, y, w + 2, m.title().get(es), ready);
        }
        y += 21;

        y = drawWrappedClipped(ctx, font, comp ? m.revelation().get(es) : m.premise().get(es), px, y, w, comp ? COMPLETE_BACKGROUND : DISPLAY_MUTED, view.top(), view.bottom());
        y += 4;

        // Stages checklist
        int sIdx = comp ? m.safeStages().size() : snap.mysteryStageIndex().getOrDefault(m.id(), 0);
        int sProg = snap.mysteryStageProgress().getOrDefault(m.id(), 0);
        for (int i = 0; i < m.safeStages().size(); i++) {
            Stage st = m.safeStages().get(i);
            boolean done = i < sIdx;
            String p = done ? "✓ " : (i == sIdx ? "▶ [" + sProg + "/" + st.safeCount() + "] " : "• ");
            y = drawWrappedClipped(ctx, font, p + st.desc().get(es), px, y, w, done ? COMPLETE_BACKGROUND : WHITE, view.top(), view.bottom());
        }
        y += 4;

        // Interactive Glyph Puzzle Solver right inside the Atlas!
        PuzzleDef puz = cat.puzzle(m.puzzleId());
        if (puz != null) {
            if (!puz.id().equals(puzzleInputId)) {
                puzzleInputId = puz.id();
                puzzleInput.clear();
                puzzleFeedback = "";
            }
            boolean solved = snap.solvedPuzzles().contains(puz.id());
            if (LegendsCodexView.lineFitsVertically(y, 9, view.top(), view.bottom())) {
                ctx.drawText(font, translate("echoes140_puzzle_heading"), px, y, AQUA, false);
            }
            y += 11;
            if (solved) {
                if (LegendsCodexView.lineFitsVertically(y, 9, view.top(), view.bottom())) {
                    ctx.drawText(font, translate("echoes140_puzzle_solved"), px, y, COMPLETE_BACKGROUND, false);
                }
                y += 13;
            } else {
                y = drawWrappedClipped(ctx, font, puz.prompt().get(es), px, y, w, WHITE, view.top(), view.bottom());
                y += 3;
                // Progressive hints revealed so far
                int hintsUsed = snap.puzzleHintsUsed().getOrDefault(puz.id(), 0);
                for (int h = 0; h < Math.min(hintsUsed, puz.safeHints().size()); h++) {
                    y = drawWrappedClipped(ctx, font, puz.safeHints().get(h).get(es), px, y, w, MILESTONE_GOLD_BACKGROUND, view.top(), view.bottom());
                }
                y += 2;
                // 3-slot chosen sequence bar
                int slotW = 22;
                int seqStartX = px + Math.max(0, (w - (slotW * 3 + 8)) / 2);
                if (y >= view.top() && y + 20 <= view.bottom()) {
                    for (int s = 0; s < 3; s++) {
                        int sx = seqStartX + s * (slotW + 4);
                        plate(ctx, sx, y, sx + slotW, y + 20, s < puzzleInput.size() ? AQUA : HEADER_LINE, OUTLINE);
                        if (s < puzzleInput.size()) {
                            drawTex(ctx, "echoes140/glyphs/" + puzzleInput.get(s), sx + 3, y + 2, 16);
                        } else {
                            ctx.drawText(font, Integer.toString(s + 1), sx + 8, y + 6, DISPLAY_MUTED, false);
                        }
                    }
                }
                y += 24;

                // Clickable Glyph option buttons
                List<String> opts = puz.safeOptions();
                int optW = Math.min(26, (w - (opts.size() - 1) * 3) / Math.max(1, opts.size()));
                int optStartX = px + Math.max(0, (w - (opts.size() * optW + (opts.size() - 1) * 3)) / 2);
                if (y >= view.top() && y + 22 <= view.bottom()) {
                    for (int o = 0; o < opts.size(); o++) {
                        String g = opts.get(o);
                        Rect gb = new Rect(optStartX + o * (optW + 3), y, optStartX + o * (optW + 3) + optW, y + 22);
                        boolean hov = view.contains(mouseX, mouseY) && gb.contains(mouseX, mouseY);
                        plate(ctx, gb.left(), gb.top(), gb.right(), gb.bottom(), hov ? AQUA : HEADER_LINE, hov ? TAB_HOVER : TAB_IDLE);
                        drawTex(ctx, "echoes140/glyphs/" + g, gb.left() + (gb.width() - 16) / 2, gb.top() + 3, 16);
                        if (view.contains(mouseX, mouseY)) {
                            clickHits.add(new ClickHit(gb, () -> {
                                if (puzzleInput.size() < 3) {
                                    puzzleInput.add(g);
                                    puzzleFeedback = "";
                                    host.playClick();
                                }
                            }));
                        }
                    }
                }
                y += 25;

                // [Hint] [Clear] [Verify] buttons
                int bw = (w - 6) / 3;
                if (y >= view.top() && y + 16 <= view.bottom()) {
                    Rect hintB = new Rect(px, y, px + bw, y + 16);
                    Rect clrB = new Rect(px + bw + 3, y, px + bw * 2 + 3, y + 16);
                    Rect subB = new Rect(px + bw * 2 + 6, y, px + w, y + 16);
                    drawTealActionBtn(ctx, font, hintB, translate("echoes140_puzzle_hint"), hintsUsed < puz.safeHints().size(), false, mouseX, mouseY);
                    drawTealActionBtn(ctx, font, clrB, translate("echoes140_puzzle_clear"), !puzzleInput.isEmpty(), false, mouseX, mouseY);
                    drawGoldenActionBtn(ctx, font, subB, null, translate("echoes140_puzzle_submit"), subB.contains(mouseX, mouseY));
                    if (view.contains(mouseX, mouseY)) {
                        if (hintsUsed < puz.safeHints().size()) {
                            clickHits.add(new ClickHit(hintB, () -> { ClientChallengeState.requestEchoes("puz:hint:" + puz.id()); host.playClick(); }));
                        }
                        clickHits.add(new ClickHit(clrB, () -> { puzzleInput.clear(); puzzleFeedback = ""; host.playClick(); }));
                        clickHits.add(new ClickHit(subB, () -> {
                            if (puzzleInput.size() == 3) {
                                boolean localMatch = puzzleInput.equals(puz.safeSolution());
                                ClientChallengeState.requestEchoes("puz:solve:" + puz.id() + ":" + String.join(",", puzzleInput));
                                puzzleFeedback = localMatch ? translate("echoes140_puzzle_solved")
                                    : (es ? "Secuencia incorrecta — revisa las pistas." : "Wrong sequence — check the hints.");
                                if (!localMatch) puzzleInput.clear();
                                host.playClick();
                            }
                        }));
                    }
                }
                y += 20;
                if (!puzzleFeedback.isEmpty()) {
                    y = drawWrappedClipped(ctx, font, puzzleFeedback, px, y, w, MILESTONE_GOLD_BACKGROUND, view.top(), view.bottom());
                }
            }
        }

        int contentH = (y + rightScroll) - view.top() + 2;
        int maxSc = LegendsCodexView.computeInspectorMaxScroll(contentH, view.height());
        rightScroll = Math.max(0, Math.min(maxSc, rightScroll));
        ctx.disableScissor();
        LegendsCodexView.drawMiniScrollbar(ctx, view, rightScroll, maxSc);

        if (ready) {
            drawGoldenActionBtn(ctx, font, bottomBtn, null, "★ " + translate("claim"), bottomBtn.contains(mouseX, mouseY));
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("mys:claim:" + m.id()); host.playClick(); }));
        } else if (clm) {
            drawTealActionBtn(ctx, font, bottomBtn, "✓ " + translate("claimed"), false, false, mouseX, mouseY);
        } else {
            drawTealActionBtn(ctx, font, bottomBtn, translate(tracked ? "echoes140_untrack_btn" : "echoes140_track_btn"), true, tracked, mouseX, mouseY);
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("track:" + m.id()); host.playClick(); }));
        }
    }

    private void renderEchoInspector(DrawContext ctx, Rect sc, CompactSnapshot snap, EchoDef e,
                                     boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int px = sc.left() + 7;
        int w = sc.width() - 19;
        boolean comp = snap.completedEchoes().contains(e.id());
        boolean clm = snap.claimedEchoes().contains(e.id());
        boolean ready = comp && !clm;
        boolean tracked = e.id().equals(snap.trackedId());

        Rect bottomBtn = new Rect(sc.left() + 6, sc.bottom() - 24, sc.right() - 6, sc.bottom() - 5);
        Rect view = new Rect(sc.left() + 4, sc.top() + 4, sc.right() - 4, bottomBtn.top() - 4);
        ctx.enableScissor(view.left(), view.top(), view.right(), view.bottom());

        int y = view.top() + 4 - rightScroll;
        if (y + 36 > view.top() && y < view.bottom()) {
            drawTex(ctx, e.icon(), sc.left() + (sc.width() - 36) / 2, y, 36);
        }
        y += 40;
        if (y + 18 <= view.bottom() && y >= view.top()) {
            drawNameBanner(ctx, font, px - 1, y, w + 2, e.title().get(es), "mythic".equals(e.rarity()) || "anomaly".equals(e.rarity()));
        }
        y += 22;
        if (LegendsCodexView.lineFitsVertically(y, 9, view.top(), view.bottom())) {
            ctx.drawText(font, e.rarity().toUpperCase(Locale.ROOT), px, y, AQUA, false);
        }
        y += 12;
        y = drawWrappedClipped(ctx, font, e.discoveryText().get(es), px, y, w, WHITE, view.top(), view.bottom());
        y += 4;
        y = drawWrappedClipped(ctx, font, e.lore().get(es), px, y, w, DISPLAY_MUTED, view.top(), view.bottom());
        y += 5;

        int sIdx = comp ? e.safeStages().size() : snap.echoStageIndex().getOrDefault(e.id(), 0);
        int sProg = snap.echoStageProgress().getOrDefault(e.id(), 0);
        for (int i = 0; i < e.safeStages().size(); i++) {
            Stage st = e.safeStages().get(i);
            boolean done = i < sIdx;
            String p = done ? "✓ " : "▶ [" + sProg + "/" + st.safeCount() + "] ";
            y = drawWrappedClipped(ctx, font, p + st.desc().get(es), px, y, w, done ? COMPLETE_BACKGROUND : AQUA, view.top(), view.bottom());
        }
        int contentH = (y + rightScroll) - view.top() + 2;
        int maxSc = LegendsCodexView.computeInspectorMaxScroll(contentH, view.height());
        rightScroll = Math.max(0, Math.min(maxSc, rightScroll));
        ctx.disableScissor();
        LegendsCodexView.drawMiniScrollbar(ctx, view, rightScroll, maxSc);

        if (ready) {
            drawGoldenActionBtn(ctx, font, bottomBtn, null, "★ " + translate("claim"), bottomBtn.contains(mouseX, mouseY));
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("echo:claim:" + e.id()); host.playClick(); }));
        } else if (clm) {
            drawTealActionBtn(ctx, font, bottomBtn, "✓ " + translate("claimed"), false, false, mouseX, mouseY);
        } else {
            drawTealActionBtn(ctx, font, bottomBtn, translate(tracked ? "echoes140_untrack_btn" : "echoes140_track_btn"), true, tracked, mouseX, mouseY);
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("track:" + e.id()); host.playClick(); }));
        }
    }

    private void renderStoryInspector(DrawContext ctx, Rect sc, StoryChapterDef ch, boolean es, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int px = sc.left() + 8;
        int w = sc.width() - 16;
        int y = sc.top() + 10;
        drawTex(ctx, "echoes140/echoes/echo_atlas_heart", sc.left() + (sc.width() - 36) / 2, y, 36);
        y += 42;
        drawNameBanner(ctx, font, px - 1, y, w + 2, ch.title().get(es), true);
        y += 24;
        y = drawWrapped(ctx, font, ch.excerpt().get(es), px, y, w, WHITE);
        y += 8;
        y = drawWrapped(ctx, font, ch.secretNote().get(es), px, y, w, AQUA);
    }

    // -------------------------------------------------------------------------
    // 1B. 15 Multi-Stage Expeditions (Route Choice, Pause/Resume, Companion Synergy, Co-op)
    // -------------------------------------------------------------------------

    private void renderExpeditions(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                                   boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int leftW = Math.max(120, body.width() * 52 / 100);
        Rect left = new Rect(body.left(), body.top(), body.left() + leftW, body.bottom());
        Rect right = new Rect(left.right() + 4, body.top(), body.right(), body.bottom());

        plate(ctx, left.left(), left.top(), left.right(), left.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(left.left() + 1, left.top() + 1, left.right() - 1, left.bottom() - 1);
        int x = left.left() + 4;
        int w = left.width() - 8;
        int y = left.top() + 5 - leftScroll;

        for (ExpeditionDef ex : cat.expeditions()) {
            boolean sel = ex.id().equals(selectedExpId);
            boolean active = ex.id().equals(snap.activeExpeditionId());
            boolean comp = snap.completedExpeditions().contains(ex.id());
            boolean clm = snap.claimedExpeditions().contains(ex.id());
            boolean ready = comp && !clm;
            boolean locked = snap.currentRank() < ex.minRank();
            boolean syn = hasClientSynergy(snap, ex);

            Rect row = new Rect(x, y, x + w, y + 28);
            if (row.bottom() > left.top() && row.top() < left.bottom()) {
                boolean hov = left.contains(mouseX, mouseY) && row.contains(mouseX, mouseY);
                int border = sel ? AQUA : ready ? MILESTONE_GOLD : active ? AQUA : clm ? COMPLETE : OUTLINE;
                int bg = sel ? TAB_SELECTED : ready ? MILESTONE_GOLD_BACKGROUND : clm ? COMPLETE_BACKGROUND : locked ? INACTIVE : hov ? CARD_HOVER : CARD;
                plate(ctx, row.left(), row.top(), row.right(), row.bottom(), border, bg);
                drawTex(ctx, ex.icon(), row.left() + 4, row.top() + 4, 20);
                int ink = sel ? WHITE : ready ? GOLD_INK : CARD_TEXT;
                ctx.drawText(font, trim(font, ex.title().get(es), w - 58), row.left() + 28, row.top() + 4, ink, false);
                String meta = "★".repeat(ex.difficulty()) + (locked ? " · R" + ex.minRank() : (syn ? " · ✦" : ""));
                ctx.drawText(font, meta, row.left() + 28, row.top() + 15, sel ? AQUA : CARD_MUTED, false);
                String badge = clm ? "✓" : ready ? "★" : active ? translate("echoes140_active_badge") : locked ? "🔒" : "";
                if (!badge.isEmpty()) {
                    ctx.drawText(font, badge, row.right() - font.getWidth(badge) - 4, row.top() + 9, sel || active ? AQUA : GOLD_INK, false);
                }
                clickHits.add(new ClickHit(row, () -> {
                    selectedExpId = ex.id();
                    rightScroll = 0;
                    host.playClick();
                }));
            }
            y += 30;
        }
        int leftContentH = (y + leftScroll) - left.top() + 6;
        leftScroll = Math.max(0, Math.min(Math.max(0, leftContentH - left.height()), leftScroll));
        ctx.disableScissor();

        // RIGHT: Expedition Briefing, Route Picker, Stages, Co-op & CTA
        ExpeditionDef ex = cat.expedition(selectedExpId);
        if (ex == null && !cat.expeditions().isEmpty()) ex = cat.expeditions().getFirst();
        if (ex == null) return;

        boolean active = ex.id().equals(snap.activeExpeditionId());
        boolean comp = snap.completedExpeditions().contains(ex.id());
        boolean clm = snap.claimedExpeditions().contains(ex.id());
        boolean ready = comp && !clm;
        boolean locked = snap.currentRank() < ex.minRank();
        boolean syn = hasClientSynergy(snap, ex);

        drawInspectorChrome(ctx, right, ready);
        int px = right.left() + 7;
        int rw = right.width() - 14;
        Rect bottomBtn = new Rect(right.left() + 6, right.bottom() - 24, right.right() - 6, right.bottom() - 5);
        Rect coopBtn = new Rect(right.left() + 6, bottomBtn.top() - 19, right.right() - 6, bottomBtn.top() - 3);
        Rect view = new Rect(right.left() + 4, right.top() + 4, right.right() - 4, coopBtn.top() - 3);

        ctx.enableScissor(view.left(), view.top(), view.right(), view.bottom());
        int ry = view.top() + 2 - rightScroll;
        drawNameBanner(ctx, font, px - 1, ry, rw + 2, ex.title().get(es), ready);
        ry += 20;
        if (syn) {
            ctx.drawText(font, trim(font, translate("echoes140_synergy_badge"), rw), px, ry, MILESTONE_GOLD_BACKGROUND, false);
            ry += 11;
        }
        ry = drawWrapped(ctx, font, comp ? ex.epilogue().get(es) : ex.briefing().get(es), px, ry, rw, DISPLAY_MUTED);
        ry += 4;

        // Route selection pills [Field Route] [Deep Route]
        int half = (rw - 4) / 2;
        Rect rField = new Rect(px, ry, px + half, ry + 15);
        Rect rDeep = new Rect(px + half + 4, ry, px + rw, ry + 15);
        drawTealActionBtn(ctx, font, rField, translate("echoes140_route_field"), true, "field".equals(chosenExpRoute), mouseX, mouseY);
        drawTealActionBtn(ctx, font, rDeep, translate("echoes140_route_deep"), true, "deep".equals(chosenExpRoute), mouseX, mouseY);
        if (view.contains(mouseX, mouseY)) {
            clickHits.add(new ClickHit(rField, () -> { chosenExpRoute = "field"; host.playClick(); }));
            clickHits.add(new ClickHit(rDeep, () -> { chosenExpRoute = "deep"; host.playClick(); }));
        }
        ry += 19;

        List<Stage> stages = ex.stagesFor(active ? snap.activeExpeditionRoute() : chosenExpRoute);
        int sIdx = comp ? stages.size() : snap.expeditionStageIndex().getOrDefault(ex.id(), 0);
        int sProg = snap.expeditionStageProgress().getOrDefault(ex.id(), 0);
        for (int i = 0; i < stages.size(); i++) {
            Stage st = stages.get(i);
            boolean done = i < sIdx;
            String pre = done ? "✓ " : (i == sIdx ? "▶ [" + sProg + "/" + st.safeCount() + "] " : "• ");
            ry = drawWrapped(ctx, font, pre + st.desc().get(es), px, ry, rw, done ? COMPLETE_BACKGROUND : WHITE);
        }
        ry += 3;
        if (ex.reward() != null) {
            String rwTxt = translate("reward_currency", host.money().format(ex.reward().cobbleDollars())) + " · +" + ex.reward().researchXp() + " XP";
            ctx.drawText(font, trim(font, rwTxt, rw), px, ry, MILESTONE_GOLD_BACKGROUND, false);
            ry += 12;
        }
        int rContent = (ry + rightScroll) - view.top() + 8;
        rightScroll = Math.max(0, Math.min(Math.max(0, rContent - view.height()), rightScroll));
        ctx.disableScissor();

        // Optional Co-op Expedition bar
        final ExpeditionDef curExp = ex;
        if (!snap.coopCode().isBlank()) {
            String cLabel = "Coop " + snap.coopCode() + " (" + snap.coopMembers() + "/4) · " + translate("echoes140_coop_leave");
            drawTealActionBtn(ctx, font, coopBtn, cLabel, true, true, mouseX, mouseY);
            clickHits.add(new ClickHit(coopBtn, () -> { ClientChallengeState.requestEchoes("coop:leave"); host.playClick(); }));
        } else {
            drawTealActionBtn(ctx, font, coopBtn, translate("echoes140_coop_create"), !locked, false, mouseX, mouseY);
            if (!locked) {
                clickHits.add(new ClickHit(coopBtn, () -> { ClientChallengeState.requestEchoes("coop:create:" + curExp.id()); host.playClick(); }));
            }
        }

        // Primary CTA button (Start / Resume / Pause / Claim)
        if (ready) {
            drawGoldenActionBtn(ctx, font, bottomBtn, null, "★ " + translate("claim"), bottomBtn.contains(mouseX, mouseY));
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("exp:claim:" + curExp.id()); host.playClick(); }));
        } else if (clm) {
            drawTealActionBtn(ctx, font, bottomBtn, "✓ " + translate("claimed"), false, false, mouseX, mouseY);
        } else if (locked) {
            drawTealActionBtn(ctx, font, bottomBtn, (es ? "Requiere Rango " : "Requires Rank ") + ex.minRank(), false, false, mouseX, mouseY);
        } else if (active) {
            drawTealActionBtn(ctx, font, bottomBtn, translate("echoes140_pause_exp"), true, true, mouseX, mouseY);
            clickHits.add(new ClickHit(bottomBtn, () -> { ClientChallengeState.requestEchoes("exp:pause"); host.playClick(); }));
        } else {
            boolean hasProg = sIdx > 0 || sProg > 0;
            drawGoldenActionBtn(ctx, font, bottomBtn, null, translate(hasProg ? "echoes140_resume_exp" : "echoes140_start_exp"),
                bottomBtn.contains(mouseX, mouseY));
            clickHits.add(new ClickHit(bottomBtn, () -> {
                ClientChallengeState.requestEchoes("exp:start:" + curExp.id() + ":" + chosenExpRoute);
                host.playClick();
            }));
        }
    }

    private static boolean hasClientSynergy(CompactSnapshot snap, ExpeditionDef exp) {
        if (snap.companionUuid().isBlank()) return false;
        if (snap.companionFriendship() >= 180) return true;
        for (String t : snap.companionTypes()) {
            if (exp.safeAffinityTypes().contains(t.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // 1C. Researcher Ranks (8) & Field Specialties (7)
    // -------------------------------------------------------------------------

    private void renderResearcher(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                                  boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(body.left() + 1, body.top() + 1, body.right() - 1, body.bottom() - 1);

        int x = body.left() + 6;
        int w = body.width() - 12;
        int y = body.top() + 6 - mainScroll;

        RankDef curRank = cat.rankForXp(snap.researchXp());
        RankDef nextRank = cat.nextRank(curRank.rank());

        // Hero Rank Card
        plate(ctx, x, y, x + w, y + 48, MILESTONE_GOLD, HEADER);
        drawTex(ctx, curRank.icon(), x + 6, y + 8, 32);
        String rTitle = "R" + curRank.rank() + " · " + curRank.name().get(es);
        ctx.drawText(font, trim(font, rTitle, w - 48), x + 44, y + 6, MILESTONE_GOLD_BACKGROUND, false);
        ctx.drawText(font, trim(font, curRank.perk().get(es), w - 48), x + 44, y + 17, DISPLAY_MUTED, false);

        int barX = x + 44;
        int barW = Math.max(40, w - 52);
        ctx.fill(barX, y + 29, barX + barW, y + 35, OUTLINE);
        float pct = nextRank == null ? 1f
            : (float) (snap.researchXp() - curRank.xpRequired()) / Math.max(1, nextRank.xpRequired() - curRank.xpRequired());
        ctx.fill(barX + 1, y + 30, barX + 1 + Math.round((barW - 2) * Math.max(0f, Math.min(1f, pct))), y + 34, AQUA);
        String xpStr = nextRank == null ? (snap.researchXp() + " XP (MAX)")
            : (snap.researchXp() + " / " + nextRank.xpRequired() + " XP · "
                + (es ? "Biomas: " : "Biomes: ") + snap.uniqueBiomes()
                + " · " + (es ? "Escaneos: " : "Scans: ") + snap.uniqueScanned());
        ctx.drawText(font, trim(font, xpStr, barW), barX, y + 37, WHITE, false);
        y += 54;

        // 8 Rank Badges & Claimable Rewards strip
        ctx.drawText(font, translate("echoes140_rank_heading"), x, y, AQUA, false);
        y += 12;
        int rw = (w - 14) / 4;
        for (int i = 0; i < cat.ranks().size(); i++) {
            RankDef r = cat.ranks().get(i);
            int rx = x + (i % 4) * (rw + 4);
            int ry = y + (i / 4) * 28;
            boolean reached = snap.currentRank() >= r.rank();
            boolean claimed = r.rank() == 1 || snap.claimedRanks().contains(r.rank());
            boolean canClaim = reached && !claimed;
            Rect tile = new Rect(rx, ry, rx + rw, ry + 25);
            plate(ctx, tile.left(), tile.top(), tile.right(), tile.bottom(),
                canClaim ? MILESTONE_GOLD : reached ? COMPLETE : OUTLINE,
                canClaim ? MILESTONE_GOLD_BACKGROUND : reached ? HEADER : OUTLINE);
            drawTex(ctx, r.icon(), tile.left() + 3, tile.top() + 4, 16);
            String rl = "R" + r.rank() + (canClaim ? " ★" : claimed ? " ✓" : "");
            ctx.drawText(font, trim(font, rl, tile.width() - 22), tile.left() + 21, tile.top() + 8,
                canClaim ? GOLD_INK : reached ? WHITE : DISPLAY_MUTED, false);
            if (canClaim && body.contains(mouseX, mouseY)) {
                clickHits.add(new ClickHit(tile, () -> { ClientChallengeState.requestEchoes("rank:claim:" + r.rank()); host.playClick(); }));
            }
        }
        y += ((cat.ranks().size() + 3) / 4) * 28 + 8;

        // 7 Field Specialties Grid
        ctx.drawText(font, translate("echoes140_spec_heading"), x, y, AQUA, false);
        y += 12;
        int cols = w >= 260 ? 2 : 1;
        int cw = cols == 2 ? (w - 4) / 2 : w;
        for (int i = 0; i < cat.specialties().size(); i++) {
            SpecialtyDef sp = cat.specialties().get(i);
            int sx = x + (i % cols) * (cw + 4);
            int sy = y + (i / cols) * 36;
            int sxp = snap.specialtyXp().getOrDefault(sp.id(), 0);
            int slvl = 1 + sxp / 100;
            plate(ctx, sx, sy, sx + cw, sy + 33, HEADER_LINE, HEADER);
            drawTex(ctx, sp.icon(), sx + 4, sy + 5, 22);
            ctx.drawText(font, trim(font, sp.name().get(es) + " · Nv." + slvl, cw - 32), sx + 30, sy + 4, WHITE, false);
            ctx.drawText(font, trim(font, sp.desc().get(es), cw - 32), sx + 30, sy + 14, DISPLAY_MUTED, false);
            ctx.fill(sx + 30, sy + 25, sx + cw - 6, sy + 29, OUTLINE);
            ctx.fill(sx + 31, sy + 26, sx + 31 + ((cw - 38) * (sxp % 100) / 100), sy + 28, AQUA);
        }
        y += ((cat.specialties().size() + cols - 1) / cols) * 36 + 8;

        int contentH = (y + mainScroll) - body.top() + 6;
        mainScroll = Math.max(0, Math.min(Math.max(0, contentH - body.height()), mainScroll));
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // 1D. Companion Bond & Shared Memories (Read-Only Cobblemon Party)
    // -------------------------------------------------------------------------

    private void renderCompanion(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                                 boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(body.left() + 1, body.top() + 1, body.right() - 1, body.bottom() - 1);

        int x = body.left() + 6;
        int w = body.width() - 12;
        int y = body.top() + 6 - mainScroll;

        // Active Companion Banner
        plate(ctx, x, y, x + w, y + 48, snap.companionShiny() ? MILESTONE_GOLD : AQUA, HEADER);
        if (snap.companionUuid().isBlank()) {
            y = drawWrapped(ctx, font, translate("echoes140_comp_empty"), x + 8, y + 10, w - 16, DISPLAY_MUTED);
            y += 18;
        } else {
            String cname = (snap.companionShiny() ? "★ " : "") + snap.companionName() + "  Nv." + snap.companionLevel();
            ctx.drawText(font, trim(font, cname, w - 16), x + 8, y + 6, snap.companionShiny() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);
            String details = String.join("/", snap.companionTypes()) + " · " + snap.companionNature()
                + " · " + (es ? "Amistad " : "Friendship ") + snap.companionFriendship() + "/255";
            ctx.drawText(font, trim(font, details, w - 16), x + 8, y + 18, AQUA, false);
            String adv = (es ? "Aventuras juntos: " : "Shared Adventures: ") + snap.companionAdventures()
                + (snap.companionFriendship() >= 180 ? (es ? " · ✦ Afinidad Total" : " · ✦ Full Affinity") : "");
            ctx.drawText(font, trim(font, adv, w - 16), x + 8, y + 31, DISPLAY_MUTED, false);
            y += 54;
        }

        // Live Party Picker (slots 0..5, strictly read-only)
        ctx.drawText(font, translate("echoes140_comp_heading"), x, y, AQUA, false);
        y += 12;
        List<PartySlotView> party = snap.partySlots();
        if (party.isEmpty()) {
            ctx.drawText(font, es ? "Tu equipo Pokémon está vacío actualmente." : "Your Pokémon party is currently empty.", x + 4, y, DISPLAY_MUTED, false);
            y += 16;
        } else {
            int cols = w >= 260 ? 2 : 1;
            int cw = cols == 2 ? (w - 4) / 2 : w;
            for (int i = 0; i < party.size(); i++) {
                PartySlotView p = party.get(i);
                final int slotIdx = i;
                int px = x + (i % cols) * (cw + 4);
                int py = y + (i / cols) * 30;
                boolean isSel = p.uuid().equals(snap.companionUuid());
                Rect card = new Rect(px, py, px + cw, py + 27);
                boolean hov = body.contains(mouseX, mouseY) && card.contains(mouseX, mouseY);
                plate(ctx, card.left(), card.top(), card.right(), card.bottom(),
                    isSel ? MILESTONE_GOLD : hov ? AQUA : OUTLINE,
                    isSel ? TAB_SELECTED : hov ? CARD_HOVER : CARD);
                String t = (p.shiny() ? "★ " : "") + p.displayName() + " Nv." + p.level();
                ctx.drawText(font, trim(font, t, cw - 12), px + 6, py + 4, isSel ? WHITE : CARD_TEXT, false);
                ctx.drawText(font, trim(font, String.join("/", p.types()) + " · ♥" + p.friendship(), cw - 12),
                    px + 6, py + 15, isSel ? AQUA : CARD_MUTED, false);
                if (body.contains(mouseX, mouseY)) {
                    clickHits.add(new ClickHit(card, () -> { ClientChallengeState.requestEchoes("comp:" + slotIdx); host.playClick(); }));
                }
            }
            y += ((party.size() + cols - 1) / cols) * 30 + 8;
        }

        // Shared Memories Timeline
        ctx.drawText(font, translate("echoes140_comp_memories"), x, y, AQUA, false);
        y += 12;
        var mems = snap.activeCompanionMemories();
        if (mems.isEmpty()) {
            ctx.drawText(font, es ? "Completa expediciones o descubre Ecos con tu compañero para guardar recuerdos."
                : "Complete expeditions or uncover Echoes with your companion to record memories.", x + 4, y, DISPLAY_MUTED, false);
            y += 14;
        } else {
            for (var m : mems) {
                String d = DATE_FMT.format(Instant.ofEpochMilli(m.timestampMs()));
                String txt = d + " · " + (es ? m.titleEs() : m.titleEn());
                ctx.drawText(font, trim(font, txt, w - 8), x + 4, y, WHITE, false);
                y += 11;
            }
        }

        int contentH = (y + mainScroll) - body.top() + 8;
        mainScroll = Math.max(0, Math.min(Math.max(0, contentH - body.height()), mainScroll));
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // 2. Expanded [Archivo] — Overview | Personal Journal | Relics | Customize
    // -------------------------------------------------------------------------

    void renderExpandedArchive(DrawContext ctx, Rect mainArea, int mouseX, int mouseY,
                               ChroniclesView chroniclesView, LegendsCodexView.Host host) {
        EchoesCatalog cat = ClientAtlasState.echoesCatalog();
        CompactSnapshot snap = host.atlas().echoes();
        TextRenderer font = host.font();
        boolean es = host.isSpanish();
        clickHits.clear();

        int top = mainArea.top();
        int subH = 16;
        String[] labels = {
            translate("echoes140_arch_overview"),
            translate("echoes140_arch_journal"),
            translate("echoes140_arch_relics"),
            translate("echoes140_arch_customize")
        };
        ArchiveSub[] subs = ArchiveSub.values();
        for (int i = 0; i < 4; i++) {
            int l = mainArea.left() + mainArea.width() * i / 4;
            int r = mainArea.left() + mainArea.width() * (i + 1) / 4 - (i < 3 ? 2 : 0);
            Rect btn = new Rect(l, top, r, top + subH);
            ArchiveSub target = subs[i];
            drawTealActionBtn(ctx, font, btn, labels[i], true, archiveSub == target, mouseX, mouseY);
            clickHits.add(new ClickHit(btn, () -> {
                archiveSub = target;
                mainScroll = 0;
                leftScroll = 0;
                rightScroll = 0;
                host.playClick();
            }));
        }

        Rect body = new Rect(mainArea.left(), top + subH + 4, mainArea.right(), mainArea.bottom());
        if (archiveSub == ArchiveSub.OVERVIEW) {
            chroniclesView.renderArchive(ctx, body, mouseX, mouseY, host);
            return;
        }
        if (cat == null) return;
        switch (archiveSub) {
            case JOURNAL -> renderJournal(ctx, body, snap, es, mouseX, mouseY, host);
            case RELICS -> renderRelics(ctx, body, cat, snap, es, mouseX, mouseY, host);
            case CUSTOMIZE -> renderCustomize(ctx, body, cat, snap, es, mouseX, mouseY, host);
            default -> {}
        }
    }

    private void renderJournal(DrawContext ctx, Rect body, CompactSnapshot snap, boolean es,
                               int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, DISPLAY);

        Rect favBtn = new Rect(body.right() - 86, body.top() + 4, body.right() - 6, body.top() + 18);
        drawTealActionBtn(ctx, font, favBtn, "★ " + translate("echoes140_journal_favs"), true, journalFavOnly, mouseX, mouseY);
        clickHits.add(new ClickHit(favBtn, () -> { journalFavOnly = !journalFavOnly; mainScroll = 0; host.playClick(); }));

        String stats = (es ? "Recuerdos: " : "Memories: ") + snap.journal().size()
            + " · ★ " + snap.favoriteJournalIds().size()
            + " · " + (es ? "Reliquias: " : "Relics: ") + snap.relics().size() + "/20";
        ctx.drawText(font, trim(font, stats, favBtn.left() - body.left() - 10), body.left() + 6, body.top() + 7, AQUA, false);

        Rect vp = new Rect(body.left() + 4, body.top() + 22, body.right() - 4, body.bottom() - 4);
        ctx.enableScissor(vp.left(), vp.top(), vp.right(), vp.bottom());
        int y = vp.top() + 2 - mainScroll;

        List<JournalEntry> items = snap.journal().stream()
            .filter(j -> !journalFavOnly || snap.favoriteJournalIds().contains(j.id()))
            .toList();

        if (items.isEmpty()) {
            ctx.drawText(font, trim(font, translate("echoes140_journal_empty"), vp.width() - 10), vp.left() + 4, y + 6, DISPLAY_MUTED, false);
        } else {
            for (JournalEntry j : items) {
                boolean fav = snap.favoriteJournalIds().contains(j.id());
                Rect card = new Rect(vp.left(), y, vp.right(), y + 32);
                if (card.bottom() > vp.top() && card.top() < vp.bottom()) {
                    plate(ctx, card.left(), card.top(), card.right(), card.bottom(), fav ? MILESTONE_GOLD : HEADER_LINE, HEADER);
                    drawTex(ctx, j.icon(), card.left() + 4, card.top() + 6, 20);
                    String date = DATE_FMT.format(Instant.ofEpochMilli(j.timestampMs()));
                    ctx.drawText(font, trim(font, (es ? j.titleEs() : j.titleEn()), card.width() - 52), card.left() + 28, card.top() + 4,
                        fav ? MILESTONE_GOLD_BACKGROUND : WHITE, false);
                    ctx.drawText(font, trim(font, date + " · " + (es ? j.detailEs() : j.detailEn()), card.width() - 52),
                        card.left() + 28, card.top() + 17, DISPLAY_MUTED, false);
                    Rect starBtn = new Rect(card.right() - 20, card.top() + 6, card.right() - 4, card.top() + 24);
                    drawTealActionBtn(ctx, font, starBtn, fav ? "★" : "☆", true, fav, mouseX, mouseY);
                    if (vp.contains(mouseX, mouseY)) {
                        clickHits.add(new ClickHit(starBtn, () -> { ClientChallengeState.requestEchoes("fav:" + j.id()); host.playClick(); }));
                    }
                }
                y += 35;
            }
        }
        int contentH = (y + mainScroll) - vp.top() + 6;
        mainScroll = Math.max(0, Math.min(Math.max(0, contentH - vp.height()), mainScroll));
        ctx.disableScissor();
    }

    private void renderRelics(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                              boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        int leftW = Math.max(130, body.width() * 58 / 100);
        Rect left = new Rect(body.left(), body.top(), body.left() + leftW, body.bottom());
        Rect right = new Rect(left.right() + 4, body.top(), body.right(), body.bottom());

        plate(ctx, left.left(), left.top(), left.right(), left.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(left.left() + 1, left.top() + 1, left.right() - 1, left.bottom() - 1);
        int x = left.left() + 5;
        int w = left.width() - 10;
        int y = left.top() + 5 - leftScroll;

        int cols = Math.max(3, w / 38);
        int cell = Math.min(40, (w - (cols - 1) * 3) / cols);
        for (int i = 0; i < cat.relics().size(); i++) {
            RelicDef r = cat.relics().get(i);
            int rx = x + (i % cols) * (cell + 3);
            int ry = y + (i / cols) * (cell + 3);
            boolean owned = snap.relics().contains(r.id());
            boolean sel = r.id().equals(selectedRelicId);
            Rect box = new Rect(rx, ry, rx + cell, ry + cell);
            if (box.bottom() > left.top() && box.top() < left.bottom()) {
                int rim = sel ? AQUA : owned ? ("mythic".equals(r.rarity()) ? MILESTONE_GOLD_BACKGROUND : MILESTONE_GOLD) : OUTLINE;
                plate(ctx, box.left(), box.top(), box.right(), box.bottom(), rim, owned ? HEADER : OUTLINE);
                drawTex(ctx, r.icon(), box.left() + 4, box.top() + 4, cell - 8);
                if (!owned) ctx.fill(box.left() + 2, box.top() + 2, box.right() - 2, box.bottom() - 2, 0x99153542);
                if (left.contains(mouseX, mouseY)) {
                    clickHits.add(new ClickHit(box, () -> { selectedRelicId = r.id(); host.playClick(); }));
                }
            }
        }
        y += ((cat.relics().size() + cols - 1) / cols) * (cell + 3) + 8;

        // 4 Relic Sets
        ctx.drawText(font, translate("echoes140_relic_sets"), x, y, AQUA, false);
        y += 12;
        for (RelicSetDef set : cat.relicSets()) {
            long have = set.safeRelicIds().stream().filter(snap.relics()::contains).count();
            boolean full = have == set.safeRelicIds().size();
            boolean clm = snap.claimedRelicSets().contains(set.id());
            Rect row = new Rect(x, y, x + w, y + 26);
            if (row.bottom() > left.top() && row.top() < left.bottom()) {
                plate(ctx, row.left(), row.top(), row.right(), row.bottom(), full && !clm ? MILESTONE_GOLD : OUTLINE, HEADER);
                ctx.drawText(font, trim(font, set.name().get(es) + " (" + have + "/" + set.safeRelicIds().size() + ")", w - 58),
                    row.left() + 5, row.top() + 4, WHITE, false);
                ctx.drawText(font, trim(font, set.bonusDesc().get(es), w - 58), row.left() + 5, row.top() + 14, DISPLAY_MUTED, false);
                if (full && !clm) {
                    Rect cBtn = new Rect(row.right() - 52, row.top() + 5, row.right() - 4, row.bottom() - 5);
                    drawGoldenActionBtn(ctx, font, cBtn, null, translate("claim"), cBtn.contains(mouseX, mouseY));
                    if (left.contains(mouseX, mouseY)) {
                        clickHits.add(new ClickHit(cBtn, () -> { ClientChallengeState.requestEchoes("set:claim:" + set.id()); host.playClick(); }));
                    }
                } else if (clm) {
                    ctx.drawText(font, "✓", row.right() - 12, row.top() + 9, COMPLETE_BACKGROUND, false);
                }
            }
            y += 28;
        }
        int lContent = (y + leftScroll) - left.top() + 6;
        leftScroll = Math.max(0, Math.min(Math.max(0, lContent - left.height()), leftScroll));
        ctx.disableScissor();

        // RIGHT: Relic Lore Inspector
        RelicDef sel = cat.relic(selectedRelicId);
        if (sel == null && !cat.relics().isEmpty()) sel = cat.relics().getFirst();
        if (sel != null) {
            boolean owned = snap.relics().contains(sel.id());
            drawInspectorChrome(ctx, right, owned && "mythic".equals(sel.rarity()));
            int px = right.left() + 7;
            int rw = right.width() - 14;
            int ry = right.top() + 8;
            drawTex(ctx, sel.icon(), right.left() + (right.width() - 48) / 2, ry, 48);
            if (!owned) ctx.fill(right.left() + (right.width() - 48) / 2, ry, right.left() + (right.width() + 48) / 2, ry + 48, 0x88153542);
            ry += 52;
            drawNameBanner(ctx, font, px - 1, ry, rw + 2, owned ? sel.name().get(es) : "???", "mythic".equals(sel.rarity()));
            ry += 22;
            ctx.drawText(font, sel.rarity().toUpperCase(Locale.ROOT), px, ry, MILESTONE_GOLD_BACKGROUND, false);
            ry += 12;
            ry = drawWrapped(ctx, font, sel.provenance().get(es), px, ry, rw, AQUA);
            ry += 4;
            if (owned) {
                drawWrapped(ctx, font, sel.lore().get(es), px, ry, rw, WHITE);
            } else {
                drawWrapped(ctx, font, es ? "Completa la investigación o Eco correspondiente para añadir esta reliquia a tu vitrina."
                    : "Complete the linked investigation or Echo to add this relic to your showcase.", px, ry, rw, DISPLAY_MUTED);
            }
        }
    }

    private void renderCustomize(DrawContext ctx, Rect body, EchoesCatalog cat, CompactSnapshot snap,
                                 boolean es, int mouseX, int mouseY, LegendsCodexView.Host host) {
        TextRenderer font = host.font();
        plate(ctx, body.left(), body.top(), body.right(), body.bottom(), OUTLINE, DISPLAY);
        ctx.enableScissor(body.left() + 1, body.top() + 1, body.right() - 1, body.bottom() - 1);
        int x = body.left() + 6;
        int w = body.width() - 12;
        int y = body.top() + 6 - mainScroll;

        ctx.drawText(font, trim(font, translate("echoes140_cos_classic_note"), w), x, y, AQUA, false);
        y += 14;

        for (CustomizationDef c : cat.customizations()) {
            boolean unlocked = c.defaultUnlocked() || snap.unlockedCustomizations().contains(c.id());
            boolean equipped = c.id().equals(snap.selectedFrame()) || c.id().equals(snap.selectedBackdrop())
                || c.id().equals(snap.selectedEffect()) || c.id().equals(snap.selectedSeal());
            Rect row = new Rect(x, y, x + w, y + 28);
            if (row.bottom() > body.top() && row.top() < body.bottom()) {
                plate(ctx, row.left(), row.top(), row.right(), row.bottom(),
                    equipped ? AQUA : unlocked ? HEADER_LINE : OUTLINE,
                    equipped ? TAB_SELECTED : unlocked ? HEADER : OUTLINE);
                drawTex(ctx, c.icon(), row.left() + 4, row.top() + 4, 20);
                ctx.drawText(font, trim(font, c.name().get(es), w - 88), row.left() + 28, row.top() + 4, unlocked ? WHITE : DISPLAY_MUTED, false);
                ctx.drawText(font, trim(font, c.unlockHint().get(es), w - 88), row.left() + 28, row.top() + 15, DISPLAY_MUTED, false);
                Rect btn = new Rect(row.right() - 56, row.top() + 5, row.right() - 4, row.bottom() - 5);
                String lbl = equipped ? (es ? "Activo" : "Active") : unlocked ? (es ? "Usar" : "Equip") : "🔒";
                drawTealActionBtn(ctx, font, btn, lbl, unlocked && !equipped, equipped, mouseX, mouseY);
                if (unlocked && !equipped && body.contains(mouseX, mouseY)) {
                    clickHits.add(new ClickHit(btn, () -> { ClientChallengeState.requestEchoes("cos:" + c.id()); host.playClick(); }));
                }
            }
            y += 31;
        }
        int contentH = (y + mainScroll) - body.top() + 6;
        mainScroll = Math.max(0, Math.min(Math.max(0, contentH - body.height()), mainScroll));
        ctx.disableScissor();
    }

    // -------------------------------------------------------------------------
    // 3. Input Handling
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        for (int i = clickHits.size() - 1; i >= 0; i--) {
            ClickHit h = clickHits.get(i);
            if (h.rect.contains(mx, my)) {
                h.action.run();
                return true;
            }
        }
        return false;
    }

    boolean mouseScrolled(double mx, double my, double amount, Rect mainArea, boolean archiveMode) {
        int delta = -(int) Math.round(amount * 24);
        boolean split = (!archiveMode && (echoSub == EchoSub.ECHOES_MYSTERIES || echoSub == EchoSub.EXPEDITIONS))
            || (archiveMode && archiveSub == ArchiveSub.RELICS);
        if (split) {
            int splitX = mainArea.left() + mainArea.width() * 54 / 100;
            if (mx >= splitX) rightScroll = Math.max(0, rightScroll + delta);
            else leftScroll = Math.max(0, leftScroll + delta);
        } else {
            mainScroll = Math.max(0, mainScroll + delta);
        }
        return true;
    }

    record IntroBannerLayout(int height, int btnWidth, int textWidth) {}

    static IntroBannerLayout computeIntroBanner(int areaWidth, int btnTextWidth, int wrappedLines) {
        int btnW = Math.max(52, btnTextWidth + 14);
        int tw = Math.max(60, areaWidth - btnW - 18);
        int lines = Math.max(1, wrappedLines);
        int h = 15 + lines * 9 + 6;
        return new IntroBannerLayout(h, btnW, tw);
    }

    private static int drawWrapped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color) {
        for (OrderedText line : font.wrapLines(Text.literal(text == null ? "" : text), Math.max(20, width))) {
            ctx.drawText(font, line, left, y, color, false);
            y += 10;
        }
        return y;
    }

    private static int drawWrappedClipped(DrawContext ctx, TextRenderer font, String text, int left, int y, int width, int color, int viewTop, int viewBottom) {
        for (OrderedText line : font.wrapLines(Text.literal(text == null ? "" : text), Math.max(20, width))) {
            if (LegendsCodexView.lineFitsVertically(y, 9, viewTop, viewBottom)) {
                ctx.drawText(font, line, left, y, color, false);
            }
            y += 10;
        }
        return y;
    }
}

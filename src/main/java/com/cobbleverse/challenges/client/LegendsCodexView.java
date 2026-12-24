package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.AtlasCatalog;
import com.cobbleverse.challenges.AtlasCatalog.Chapter;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasRules.Task;
import com.cobbleverse.challenges.client.ChallengeScreen.Rect;
import java.text.NumberFormat;
import java.util.*;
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
 * Integrated Legendary Codex browser displayed inside Main -> Specials.
 * Uses strictly the Daily Quest 1.2.0 palette (QuestTheme), supports region/chapter
 * filtering, live search, shiny filter, clickable prerequisite navigation, and real
 * server-verified claim / campaign-link actions.
 */
final class LegendsCodexView {
    private static final int ROW_HEIGHT = 46;
    private static final int CARD_HEIGHT = 42;
    private static final int LINE_HEIGHT = 11;

    private final Deque<String> detailStack = new ArrayDeque<>();
    private int chapterFilter = -1; // -1 = All regions, 0..9 = specific chapter
    private String searchQuery = "";
    private boolean searchFocused;
    private boolean shinyOnly;
    private boolean activeOnly;
    private int listScroll;
    private int detailScroll;
    private List<Row> filteredRows = List.of();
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
        searchFocused = false;
        detailScroll = 0;
        builtDetailId = null;
    }

    boolean inDetail() {
        return !detailStack.isEmpty();
    }

    boolean isSearchFocused() {
        return searchFocused && !inDetail();
    }

    void refresh(Host host) {
        AtlasCatalog catalog = ClientAtlasState.catalog();
        ClientAtlasState atlas = host.atlas();
        if (catalog == null) {
            filteredRows = List.of();
            return;
        }
        List<Chapter> chapters = catalog.chapters();
        String targetChapter = chapterFilter >= 0 && chapterFilter < chapters.size()
            ? chapters.get(chapterFilter).id() : null;
        String query = searchQuery.trim().toLowerCase(Locale.ROOT);
        boolean es = host.isSpanish();

        List<Row> result = new ArrayList<>();
        for (Row q : catalog.quests()) {
            if (targetChapter != null && !q.chapter().equals(targetChapter)) continue;
            if (shinyOnly && !q.shiny()) continue;
            if (activeOnly && !atlas.isEnabled(q.id())) continue;
            if (!query.isEmpty() && !matchesQuery(q, query, es)) continue;
            result.add(q);
        }
        filteredRows = List.copyOf(result);
        builtDetailId = null;
    }

    private static boolean matchesQuery(Row row, String query, boolean es) {
        if (row.id().toLowerCase(Locale.ROOT).contains(query)) return true;
        if (row.chapter().toLowerCase(Locale.ROOT).contains(query)) return true;
        if (ClientAtlasState.localizedTitle(row, es).toLowerCase(Locale.ROOT).contains(query)) return true;
        if (ClientAtlasState.localizedObjective(row, es).toLowerCase(Locale.ROOT).contains(query)) return true;
        if (ClientAtlasState.localizedHint(row, es).toLowerCase(Locale.ROOT).contains(query)) return true;
        // Also match the other language & task targets so English species names always find Spanish entries.
        if (ClientAtlasState.localizedTitle(row, !es).toLowerCase(Locale.ROOT).contains(query)) return true;
        for (Task t : row.tasks()) {
            if (t.target().toLowerCase(Locale.ROOT).contains(query)) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Geometry helpers (responsive at 720p, 1080p, scales 2/3/4)
    // -------------------------------------------------------------------------

    private Rect backButton(Rect area) {
        return new Rect(area.left(), area.top(), area.left() + 52, area.top() + 18);
    }

    private Rect prevChapterButton(Rect area) {
        return new Rect(area.left() + 56, area.top(), area.left() + 72, area.top() + 18);
    }

    private Rect nextChapterButton(Rect area) {
        return new Rect(area.right() - 16, area.top(), area.right(), area.top() + 18);
    }

    private Rect chapterLabelRect(Rect area) {
        return new Rect(area.left() + 74, area.top(), area.right() - 18, area.top() + 18);
    }

    private Rect shinyToggle(Rect area) {
        int w = Math.min(68, Math.max(48, area.width() / 5));
        int activeW = activeToggleWidth(area);
        int right = area.right() - activeW - 3;
        return new Rect(right - w, area.top() + 21, right, area.top() + 38);
    }

    private int activeToggleWidth(Rect area) {
        return Math.min(54, Math.max(38, area.width() / 6));
    }

    private Rect activeToggle(Rect area) {
        int w = activeToggleWidth(area);
        return new Rect(area.right() - w, area.top() + 21, area.right(), area.top() + 38);
    }

    private Rect searchBox(Rect area) {
        int right = shinyToggle(area).left() - 3;
        return new Rect(area.left(), area.top() + 21, Math.max(area.left() + 40, right), area.top() + 38);
    }

    private boolean showCharterBanner(Host host) {
        ClientAtlasState atlas = host.atlas();
        return atlas.isAvailable() && !atlas.charterAccepted() && atlas.isEnabled(ClientAtlasState.CHARTER_GATE_ID);
    }

    private Rect charterBanner(Rect area) {
        return new Rect(area.left(), area.top() + 41, area.right(), area.top() + 61);
    }

    private Rect charterButton(Rect area) {
        Rect b = charterBanner(area);
        int w = Math.min(82, Math.max(56, b.width() / 4));
        return new Rect(b.right() - w - 3, b.top() + 2, b.right() - 3, b.bottom() - 2);
    }

    Rect listViewport(Rect area, Host host) {
        if (inDetail()) {
            return new Rect(area.left(), area.top() + 21, area.right(), area.bottom() - 23);
        }
        int top = area.top() + (showCharterBanner(host) ? 64 : 42);
        return new Rect(area.left(), top, area.right(), area.bottom());
    }

    private Rect detailActionButton(Rect area) {
        return new Rect(area.left(), area.bottom() - 20, area.right(), area.bottom());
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
        int total = filteredRows.isEmpty() ? 0 : filteredRows.size() * ROW_HEIGHT - (ROW_HEIGHT - CARD_HEIGHT);
        return Math.max(0, total - vp.height());
    }

    int scroll() {
        return inDetail() ? detailScroll : listScroll;
    }

    void setScroll(int value, Rect area, Host host) {
        int clamped = Math.min(maxScroll(area, host), Math.max(0, value));
        if (inDetail()) detailScroll = clamped;
        else listScroll = clamped;
    }

    // -------------------------------------------------------------------------
    // Rendering
    // -------------------------------------------------------------------------

    void render(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, float delta, Host host) {
        if (inDetail()) {
            renderDetail(ctx, area, scrollbarTrack, mouseX, mouseY, delta, host);
            return;
        }
        renderBrowser(ctx, area, scrollbarTrack, mouseX, mouseY, host);
    }

    private void renderBrowser(DrawContext ctx, Rect area, Rect scrollbarTrack, int mouseX, int mouseY, Host host) {
        TextRenderer font = host.font();
        ClientAtlasState atlas = host.atlas();
        AtlasCatalog catalog = ClientAtlasState.catalog();
        boolean es = host.isSpanish();

        // Row 1: Back + Chapter selector
        drawButton(ctx, font, backButton(area), "‹ " + translate("back"), true, false, mouseX, mouseY);
        drawButton(ctx, font, prevChapterButton(area), "‹", true, false, mouseX, mouseY);
        drawButton(ctx, font, nextChapterButton(area), "›", true, false, mouseX, mouseY);

        Rect chRect = chapterLabelRect(area);
        plate(ctx, chRect.left(), chRect.top(), chRect.right(), chRect.bottom(), OUTLINE, HEADER);
        String chTitle = translate("legends_all_chapters");
        if (catalog != null && chapterFilter >= 0 && chapterFilter < catalog.chapters().size()) {
            chTitle = ClientAtlasState.localizedChapter(catalog.chapters().get(chapterFilter), es);
        }
        String chDisplay = trim(font, chTitle, chRect.width() - 8);
        ctx.drawText(font, chDisplay, chRect.left() + (chRect.width() - font.getWidth(chDisplay)) / 2, chRect.top() + 5, AQUA, false);

        // Row 2: Search input + Shiny toggle + Active toggle
        Rect sb = searchBox(area);
        plate(ctx, sb.left(), sb.top(), sb.right(), sb.bottom(), searchFocused ? AQUA : OUTLINE, OUTLINE);
        ctx.fill(sb.left() + 1, sb.top() + 1, sb.right() - 1, sb.bottom() - 1, HEADER);
        boolean emptySearch = searchQuery.isEmpty();
        String shownSearch = emptySearch ? translate("legends_search_hint") : searchQuery + (searchFocused && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "");
        ctx.drawText(font, trim(font, shownSearch, sb.width() - (emptySearch ? 8 : 18)), sb.left() + 5, sb.top() + 5,
            emptySearch ? DISPLAY_MUTED : WHITE, false);
        if (!emptySearch) {
            ctx.drawText(font, "×", sb.right() - 10, sb.top() + 5, AQUA, false);
        }

        Rect shBtn = shinyToggle(area);
        int shFill = shinyOnly ? MILESTONE_GOLD_BACKGROUND : shBtn.contains(mouseX, mouseY) ? CLAIM_HOVER : HEADER;
        plate(ctx, shBtn.left(), shBtn.top(), shBtn.right(), shBtn.bottom(), shinyOnly ? MILESTONE_GOLD : OUTLINE, shFill);
        String shLabel = trim(font, translate("legends_shiny_only"), shBtn.width() - 6);
        ctx.drawText(font, shLabel, shBtn.left() + (shBtn.width() - font.getWidth(shLabel)) / 2, shBtn.top() + 5,
            shinyOnly ? GOLD_INK : WHITE, false);

        Rect actBtn = activeToggle(area);
        drawButton(ctx, font, actBtn, translate("legends_available_only"), true, activeOnly, mouseX, mouseY);

        // Optional Charter Acceptance Banner
        if (showCharterBanner(host)) {
            Rect banner = charterBanner(area);
            plate(ctx, banner.left(), banner.top(), banner.right(), banner.bottom(), MILESTONE_GOLD, MILESTONE_GOLD_BACKGROUND);
            Rect btn = charterButton(area);
            String prompt = trim(font, translate("legends_accept_prompt"), btn.left() - banner.left() - 8);
            ctx.drawText(font, prompt, banner.left() + 5, banner.top() + 6, GOLD_INK, false);
            int btnFill = btn.contains(mouseX, mouseY) ? CLAIM_HOVER : CLAIM_BUTTON;
            plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, btnFill);
            String acceptText = trim(font, translate("legends_accept_button"), btn.width() - 6);
            ctx.drawText(font, acceptText, btn.left() + (btn.width() - font.getWidth(acceptText)) / 2, btn.top() + 4, WHITE, false);
        }

        // Scrollable list of Legendary Codex cards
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
        boolean enabled = atlas.isEnabled(row.id());
        boolean completed = atlas.isCompleted(row.id());
        boolean claimed = atlas.isClaimed(row.id());
        boolean pending = atlas.isPending(row.id());
        boolean unlocked = atlas.isUnlocked(row);
        boolean ready = atlas.isReady(row);
        boolean linked = !row.node().separatePayout();

        int bg = !enabled ? NEUTRAL
            : ready ? MILESTONE_GOLD_BACKGROUND
            : claimed ? COMPLETE_BACKGROUND
            : !unlocked ? NEUTRAL : CARD;
        int accent = !enabled ? CARD_EDGE : row.shiny() ? Tier.ELITE.accent : Tier.HARD.accent;
        plate(ctx, vp.left(), y, vp.right(), y + CARD_HEIGHT, row.shiny() && enabled ? MILESTONE_GOLD : OUTLINE,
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
            row.shiny() && enabled ? GOLD_INK : CARD_TEXT, false);

        String subtitle = !enabled ? atlas.localizedReason(row.id())
            : ClientAtlasState.localizedObjective(row, es);
        ctx.drawText(font, trim(font, subtitle, textWidth), textLeft, y + 18, CARD_MUTED, false);

        // Reward / campaign hint line
        String meta = "";
        if (linked) {
            meta = translate("legends_linked_campaign");
        } else if (row.reward() != null) {
            List<String> parts = new ArrayList<>();
            if (row.reward().cobbleDollars() > 0) {
                parts.add(translate("reward_currency", host.money().format(row.reward().cobbleDollars())));
            }
            if (!row.reward().items().isEmpty()) {
                parts.add(row.reward().items().size() + " item" + (row.reward().items().size() > 1 ? "s" : ""));
            }
            if (!row.reward().draws().isEmpty()) {
                parts.add("+" + row.reward().draws().size() + " roll" + (row.reward().draws().size() > 1 ? "s" : ""));
            }
            meta = String.join(" · ", parts);
        }
        ctx.drawText(font, trim(font, meta, textWidth), textLeft, y + 29, linked ? TAB_SELECTED : CARD_MUTED, false);

        // Top-right badge (Shiny / Campaign / Generation)
        String badgeText = row.shiny() ? "SHINY" : linked ? "ATLAS" : "";
        if (!badgeText.isEmpty()) {
            int bw = font.getWidth(badgeText) + 6;
            int bx = vp.right() - 6 - bw;
            stepFill(ctx, bx, y + 5, vp.right() - 6, y + 16, row.shiny() ? Tier.ELITE.badge : Tier.NORMAL.badge);
            ctx.drawText(font, badgeText, bx + 3, y + 7, row.shiny() ? Tier.ELITE.ink : Tier.NORMAL.ink, false);
        }

        // Action / status pill
        String statusKey = !enabled ? "legends_unavailable"
            : pending ? "payout_pending"
            : linked ? "legends_go_campaign"
            : claimed ? "claimed"
            : ready ? "claim"
            : !unlocked ? "mission_locked"
            : completed ? "claimed" : "in_progress";
        String statusLabel = trim(font, translate(statusKey), btn.width() - 6);
        boolean actionActive = ready || (linked && enabled);
        int fill = pending ? MILESTONE_GOLD_BACKGROUND
            : ready ? (hovered && btn.contains(mouseX, mouseY) ? CLAIM_HOVER : CLAIM_BUTTON)
            : (linked && enabled) ? (hovered && btn.contains(mouseX, mouseY) ? TAB_HOVER : TAB_SELECTED)
            : claimed ? COMPLETE_BACKGROUND : INACTIVE;
        int ink = pending ? GOLD_INK : actionActive ? WHITE : claimed ? COMPLETE : CARD_MUTED;
        if (actionActive) {
            plate(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), OUTLINE, fill);
        } else {
            stepFill(ctx, btn.left(), btn.top(), btn.right(), btn.bottom(), fill);
        }
        ctx.drawText(font, statusLabel, btn.left() + (btn.width() - font.getWidth(statusLabel)) / 2, btn.top() + 3, ink, false);
    }

    // -------------------------------------------------------------------------
    // Detail View (with portrait, clickable prerequisites, server hints & claim)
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
        String headerTitle = (row.shiny() ? "★ " : "") + ClientAtlasState.localizedTitle(row, es);
        ctx.drawText(font, trim(font, headerTitle, area.right() - back.right() - 8), back.right() + 6, back.top() + 5,
            row.shiny() ? MILESTONE_GOLD_BACKGROUND : WHITE, false);

        Rect vp = listViewport(area, host);
        plate(ctx, vp.left(), vp.top(), vp.right(), vp.bottom(), row.shiny() ? MILESTONE_GOLD : OUTLINE, CARD);
        ensureDetail(host, vp.width());

        int scroll = scroll();
        ctx.enableScissor(vp.left() + 1, vp.top() + 1, vp.right() - 1, vp.bottom() - 1);

        // Specimen portrait at top-left of detail content (scrolls naturally with content)
        int portraitY = vp.top() + 7 - scroll;
        if (portraitY + 46 > vp.top() && portraitY < vp.bottom()) {
            host.icons().drawPortrait(ctx, row.id(), vp.left() + 8, portraitY, 44, delta);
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

        // Footer button (Claim / Open in Campaign / Status)
        Rect actionRect = detailActionButton(area);
        boolean enabled = atlas.isEnabled(row.id());
        boolean ready = atlas.isReady(row);
        boolean claimed = atlas.isClaimed(row.id());
        boolean pending = atlas.isPending(row.id());
        boolean linked = row.reward() != null && !row.node().separatePayout();
        if (row.reward() == null) {
            // Gate detail view
            boolean gateDone = atlas.isCompleted(row.id());
            drawButton(ctx, font, actionRect, translate(gateDone ? "claimed" : enabled ? "in_progress" : "legends_unavailable"),
                false, gateDone, mouseX, mouseY);
        } else if (linked) {
            drawButton(ctx, font, actionRect, translate("legends_go_campaign"), true, true, mouseX, mouseY);
        } else {
            String key = !enabled ? "legends_unavailable"
                : pending ? "payout_pending"
                : claimed ? "claimed"
                : ready ? "claim"
                : !atlas.isUnlocked(row) ? "mission_locked" : "in_progress";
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

        // Top metadata beside the 44x44 portrait (x = 58)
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

        int fullX = 9;
        int fullWidth = Math.max(40, width - 18);
        int y = Math.max(58, sideY + 4);

        if (atlas.isPending(row.id())) {
            y = addWrapped(lines, font, Text.translatable("message.cobbleverse_challenges.mission_reward_pending"),
                fullX, y, fullWidth, GOLD_INK, null);
            y += 3;
        }
        if (!atlas.isEnabled(row.id())) {
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_heading")).formatted(Formatting.BOLD),
                fullX, y, fullWidth, GOLD_INK, null);
            y = addWrapped(lines, font, Text.literal(translate("legends_unavailable_detail", atlas.localizedReason(row.id()))),
                fullX, y, fullWidth, GOLD_INK, null);
            y += 3;
        }

        // Objectives section
        y = addWrapped(lines, font, Text.literal(translate("goals")).formatted(Formatting.BOLD), fullX, y, fullWidth, TAB_SELECTED, null);
        y = addWrapped(lines, font, Text.literal(ClientAtlasState.localizedObjective(row, es)), fullX, y, fullWidth, CARD_TEXT, null);
        for (Task task : row.tasks()) {
            boolean done = atlas.isTaskDone(task.sourceTask());
            String target = atlas.effectiveTarget(row, task);
            String desc = formatTaskLine(task, target, done);
            y = addWrapped(lines, font, Text.literal(desc), fullX, y, fullWidth, done ? COMPLETE : CARD_MUTED, null);
        }

        // Field notes / hint
        String hint = ClientAtlasState.localizedHint(row, es);
        if (!hint.isBlank()) {
            y += 3;
            y = addWrapped(lines, font, Text.literal(translate("legends_server_notes")).formatted(Formatting.BOLD),
                fullX, y, fullWidth, TAB_SELECTED, null);
            y = addWrapped(lines, font, Text.literal(hint), fullX, y, fullWidth, CARD_MUTED, null);
        }

        // Navigable prerequisites
        if (!row.requires().isEmpty()) {
            y += 3;
            String reqHeading = "any".equals(row.mode()) ? translate("legends_any_requirement") : translate("requirements");
            y = addWrapped(lines, font, Text.literal(reqHeading).formatted(Formatting.BOLD), fullX, y, fullWidth, GOLD_INK, null);
            y = addWrapped(lines, font, Text.literal(translate("legends_click_req")), fullX, y, fullWidth, CARD_MUTED, null);
            for (String reqId : row.requires()) {
                Row parent = catalog.row(reqId);
                boolean done = atlas.isCompleted(reqId);
                String label = parent == null ? reqId : ClientAtlasState.localizedTitle(parent, es);
                String prefix = (done ? "✓ " : "• ") + "› ";
                y = addWrapped(lines, font, Text.literal(prefix + label), fullX, y, fullWidth, done ? COMPLETE : GOLD_INK,
                    parent == null ? null : reqId);
            }
        }

        // Rewards section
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
                for (var st : row.reward().items()) {
                    Identifier itemId = Identifier.tryParse(st.item());
                    Item item = itemId == null ? null : Registries.ITEM.getOrEmpty(itemId).orElse(null);
                    prizes.add(st.count() + " × " + (item == null ? st.item() : item.getName().getString()));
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
    // Input handling
    // -------------------------------------------------------------------------

    boolean mouseClicked(double mx, double my, int button, Rect area, Host host) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (inDetail()) {
                popDetail(host);
            } else {
                host.closeCodex();
            }
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;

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

        // Browser mode clicks
        searchFocused = searchBox(area).contains(mx, my);
        if (searchFocused && !searchQuery.isEmpty() && mx >= searchBox(area).right() - 14) {
            searchQuery = "";
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (backButton(area).contains(mx, my)) {
            host.closeCodex();
            return true;
        }
        AtlasCatalog catalog = ClientAtlasState.catalog();
        int chapterCount = catalog == null ? 0 : catalog.chapters().size();
        if (prevChapterButton(area).contains(mx, my) && chapterCount > 0) {
            chapterFilter = chapterFilter <= -1 ? chapterCount - 1 : chapterFilter - 1;
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (nextChapterButton(area).contains(mx, my) && chapterCount > 0) {
            chapterFilter = chapterFilter >= chapterCount - 1 ? -1 : chapterFilter + 1;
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
        if (activeToggle(area).contains(mx, my)) {
            activeOnly = !activeOnly;
            listScroll = 0;
            refresh(host);
            host.playClick();
            return true;
        }
        if (showCharterBanner(host) && charterButton(area).contains(mx, my)) {
            ClientChallengeState.requestAtlasAccept();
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
                        if (!row.node().separatePayout() && host.atlas().isEnabled(row.id())) {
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

    boolean keyPressed(int keyCode, Rect area, Host host) {
        if (searchFocused && !inDetail()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchFocused = false;
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
                if (!searchQuery.isEmpty()) {
                    searchQuery = searchQuery.substring(0, searchQuery.length() - 1);
                    listScroll = 0;
                    refresh(host);
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER) {
                searchFocused = false;
                return true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (inDetail()) popDetail(host);
            else host.closeCodex();
            return true;
        }
        return false;
    }

    boolean charTyped(char chr, Host host) {
        if (!searchFocused || inDetail()) return false;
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
        host.playClick();
    }

    private void popDetail(Host host) {
        if (!detailStack.isEmpty()) detailStack.pop();
        detailScroll = 0;
        builtDetailId = null;
        host.playClick();
    }

    // -------------------------------------------------------------------------
    // Shared Daily Quest 1.2.0 drawing primitives
    // -------------------------------------------------------------------------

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

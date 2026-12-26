package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.translate;
import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobbleverse.challenges.client.ClientChallengeState.Mission;
import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import com.cobbleverse.challenges.echoes140.EchoesCatalog;
import com.cobbleverse.challenges.echoes140.EchoesCatalog.EchoDef;
import com.cobbleverse.challenges.echoes140.EchoesCatalog.ExpeditionDef;
import com.cobbleverse.challenges.echoes140.EchoesCatalog.MysteryDef;
import com.cobbleverse.challenges.echoes140.EchoesCatalog.Stage;
import com.cobbleverse.challenges.echoes140.EchoesManager;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Language;

/**
 * Configurable, discreet Adventure Tracker HUD (1.2.0 pinned missions + 1.4.0 Echoes/Expeditions).
 * Supports toggling visibility and choosing screen corner (Top-Right default avoids Cobblemon's
 * left-side party bar and Minecraft's bottom hotbar).
 */
final class QuestHud {
    enum Corner { TOP_RIGHT, TOP_LEFT, BOTTOM_RIGHT, BOTTOM_LEFT }

    private static final Identifier PIN = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/pin.png");
    private static final Identifier FINISHED = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/finished.png");

    private static Mission pinned;
    private static String pinnedTab;
    private static Tracker tracker;
    private static boolean hudVisible = true;
    private static Corner corner = Corner.TOP_RIGHT;
    private static Path configPath;

    private QuestHud() {}

    static void register() {
        loadConfig(QuestHudConfig.defaultPath());
        HudRenderCallback.EVENT.register((context, tickCounter) -> draw(context, MinecraftClient.getInstance()));
    }

    static void loadConfig(Path path) {
        configPath = path;
        QuestHudConfig.Settings settings = QuestHudConfig.load(path);
        hudVisible = settings.hudVisible();
        corner = settings.hudPosition();
    }

    static void setHudPlacement(boolean visible, Corner position) {
        hudVisible = visible;
        corner = position == null ? Corner.TOP_RIGHT : position;
        saveConfig();
    }

    private static void saveConfig() {
        if (configPath != null) {
            QuestHudConfig.save(configPath, new QuestHudConfig.Settings(hudVisible, corner));
        }
    }

    static void clear() {
        pinned = null;
        pinnedTab = null;
        tracker = null;
    }

    static boolean isHudVisible() { return hudVisible; }
    static Corner corner() { return corner; }

    /** Cycles HUD visibility & corner cleanly from the Atlas HUD button: TR -> TL -> BR -> BL -> OFF -> TR. */
    static void cycleHudPlacement() {
        if (!hudVisible) {
            hudVisible = true;
            corner = Corner.TOP_RIGHT;
            saveConfig();
            return;
        }
        Corner[] vals = Corner.values();
        int next = corner.ordinal() + 1;
        if (next >= vals.length) {
            hudVisible = false;
        } else {
            corner = vals[next];
        }
        saveConfig();
    }

    static String hudShortLabel() {
        if (!hudVisible) return "HUD: OFF";
        return switch (corner) {
            case TOP_RIGHT -> "HUD: ↗";
            case TOP_LEFT -> "HUD: ↖";
            case BOTTOM_RIGHT -> "HUD: ↘";
            case BOTTOM_LEFT -> "HUD: ↙";
        };
    }

    static boolean pinned(Mission mission) {
        return pinned != null && pinned.details().id().equals(mission.details().id());
    }

    static void toggle(String tab, Mission mission) {
        if (mission.locked() || mission.finished()) return;
        boolean remove = pinned(mission);
        pinned = remove ? null : mission;
        pinnedTab = remove ? null : tab;
        tracker = null;
    }

    static void update(Snapshot previous, Snapshot next) {
        if (pinned != null) {
            if (!previous.cycle(pinnedTab).equals(next.cycle(pinnedTab))) {
                clear();
            } else {
                List<Mission> list = switch (pinnedTab) {
                    case "main" -> next.main();
                    case "weekly" -> next.weekly();
                    default -> next.daily();
                };
                pinned = list.stream().filter(QuestHud::pinned).filter(m -> !m.claimed() && !m.locked())
                    .findFirst().orElse(null);
                tracker = null;
            }
        }
    }

    // Ignore assignments during initial sync and at rollover. Only alert on real transitions.
    static String notice(Snapshot previous, Snapshot next) {
        String message = completedChapter(previous.main(), next.main());
        if (message == null) message = changed(previous.main(), next.main());
        if (message == null && previous.dailyCycle().equals(next.dailyCycle())) {
            message = changed(previous.daily(), next.daily());
        }
        if (message == null && previous.weeklyCycle().equals(next.weeklyCycle())) {
            message = changed(previous.weekly(), next.weekly());
        }
        return message;
    }

    private static String completedChapter(List<Mission> previous, List<Mission> current) {
        for (int i = 0; i < Math.min(previous.size(), current.size()); i++) {
            Mission before = previous.get(i), after = current.get(i);
            if (before.finished() || !after.ready() || !before.details().id().equals(after.details().id())) continue;
            var details = after.details();
            if (current.stream().noneMatch(m -> m.details().chapter().equals(details.chapter()) && !m.finished())) {
                return "★ " + translate("chapter_complete") + " · "
                    + QuestText.localize("chapter." + details.chapter() + ".title", details.chapterTitle());
            }
        }
        return null;
    }

    private static String changed(List<Mission> old, List<Mission> current) {
        String completed = null;
        String unlocked = null;
        for (int i = 0; i < Math.min(old.size(), current.size()); i++) {
            Mission before = old.get(i);
            Mission after = current.get(i);
            if (!after.details().id().equals(before.details().id())) continue;
            if (!before.finished() && after.ready()) completed = QuestText.title(after.details());
            if (before.locked() && !after.locked() && !after.finished()) unlocked = QuestText.title(after.details());
        }
        if (unlocked != null) return translate(completed == null ? "unlocked_notice" : "next_notice", unlocked);
        return completed == null ? null : translate("complete_notice", completed);
    }

    private static void draw(DrawContext context, MinecraftClient client) {
        if (!hudVisible || client.options.hudHidden || client.player == null || client.currentScreen != null) return;
        int sw = context.getScaledWindowWidth();
        int sh = context.getScaledWindowHeight();
        int width = Math.min(196, sw / 2 - 12);
        if (width < 92) return;

        if (pinned != null) {
            drawPinnedMission(context, client, sw, sh, width);
            return;
        }
        // Fallback 1: Pinned 1.3.0 Master Circuit line (or active finale)
        if (drawCircuitTracker(context, client, sw, sh, width)) {
            return;
        }
        // Fallback 2: Pinned 1.4.1 Regional Chronicle (shows stage, progress, next action)
        if (drawChronicleTracker(context, client, sw, sh, width)) {
            return;
        }
        // Fallback 3: track active 1.4.0 Expedition or pinned Echo/Mystery seamlessly
        drawEchoesTracker(context, client, sw, sh, width);
    }

    private static boolean drawCircuitTracker(DrawContext context, MinecraftClient client, int sw, int sh, int width) {
        var circuit = ClientChallengeState.snapshot().circuit();
        if (circuit == null || !circuit.enabled() || circuit.tiles() == null || circuit.tiles().size() < 9) {
            return false;
        }
        int lineIdx = circuit.pinnedLine();
        if (lineIdx < 0 || lineIdx >= com.cobbleverse.challenges.MasterCircuit.LINES.length) {
            return false;
        }
        int[] cells = com.cobbleverse.challenges.MasterCircuit.LINES[lineIdx];
        var font = client.textRenderer;
        int doneInLine = 0;
        for (int cell : cells) {
            if (circuit.tiles().get(cell).completed()) doneInLine++;
        }
        boolean lineComplete = doneInLine >= 3;
        boolean hasActiveFinale = !circuit.weekWon() && circuit.activeFinale() != null && !circuit.activeFinale().isEmpty();

        String title = MasterCircuitView.lineName(lineIdx);
        String counter = circuit.weekWon() ? "★ 3/3" : (doneInLine + "/3");
        int accent = circuit.allNineComplete() ? MILESTONE_GOLD_BACKGROUND : (lineComplete ? COMPLETE : AQUA);
        Identifier iconTex = circuit.allNineComplete() ? MasterCircuitView.TEX_TILE_GOLD
            : lineComplete ? MasterCircuitView.TEX_TILE_DONE : MasterCircuitView.TEX_TILE_PINNED;

        int rowCount = 3 + (hasActiveFinale ? 1 : 0);
        int height = 26 + 10 * rowCount;
        int ox = originX(sw, width);
        int oy = originY(sh, height);
        int right = ox + width - 6;

        context.fill(ox, oy, ox + width, oy + height, SHADOW);
        context.fill(ox, oy, ox + 2, oy + height, accent);
        if (MasterCircuitView.hasTexture(iconTex)) {
            context.drawTexture(iconTex, ox + 5, oy + 3, 14, 14, 0f, 0f, 16, 16, 16, 16);
        } else {
            context.drawTexture(lineComplete ? FINISHED : PIN, ox + 5, oy + 2, 0, 0, 16, 16, 16, 16);
        }
        String trimTitle = font.trimToWidth(title, Math.max(12, width - 34 - font.getWidth(counter)));
        context.drawText(font, trimTitle, ox + 22, oy + 6, WHITE, false);
        context.drawText(font, counter, right - font.getWidth(counter), oy + 6, accent, false);

        int top = oy + 19;
        for (int cell : cells) {
            var tile = circuit.tiles().get(cell);
            String mark = tile.completed() ? "✓ " : "○ ";
            String cnt = tile.progress() + "/" + tile.target();
            int cntW = font.getWidth(cnt);
            String lbl = font.trimToWidth(mark + MasterCircuitView.tileShortLabel(tile), Math.max(20, width - 18 - cntW));
            context.drawText(font, lbl, ox + 7, top, tile.completed() ? COMPLETE_BACKGROUND : DISPLAY_MUTED, false);
            context.drawText(font, cnt, right - cntW, top, tile.completed() ? COMPLETE_BACKGROUND : AQUA, false);
            top += 10;
        }
        if (hasActiveFinale) {
            String fName = translate("circuit_finale_" + circuit.activeFinale() + "_title");
            String fLine = font.trimToWidth("★ " + fName, width - 14);
            context.drawText(font, fLine, ox + 7, top, MILESTONE_GOLD_BACKGROUND, false);
            top += 10;
        }

        context.fill(ox + 7, top + 1, right, top + 3, DISPLAY);
        int fill = (right - (ox + 7)) * doneInLine / 3;
        if (fill > 0) context.fill(ox + 7, top + 1, ox + 7 + fill, top + 3, accent);
        return true;
    }

    private static boolean drawChronicleTracker(DrawContext context, MinecraftClient client, int sw, int sh, int width) {
        ClientAtlasState atlas = ClientChallengeState.snapshot().atlas();
        var cat = ClientAtlasState.chroniclesCatalog();
        if (atlas == null || cat == null) return false;
        String pinId = atlas.pinnedChronicleId();
        if (pinId == null || pinId.isBlank()) return false;
        var entry = cat.entry(pinId);
        if (entry == null || !atlas.isChronicleVisible(entry)) return false;

        String langCode = client.getLanguageManager().getLanguage();
        boolean spanish = langCode != null && langCode.toLowerCase(Locale.ROOT).startsWith("es");
        boolean ready = atlas.isChronicleReady(entry.id());
        boolean comp = atlas.isChronicleCompleted(entry.id());
        var trial = atlas.chronicleTrial(entry.id());
        boolean retrying = comp && trial != null && trial.optionalRetryMode();
        if (atlas.isChronicleClaimed(entry.id()) && !retrying) return false;

        String title = entry.text(spanish).title();
        String objective;
        String counter;
        float ratio;
        int accent = AQUA;
        if (ready && !retrying) {
            objective = translate("pin_ready");
            counter = "★";
            ratio = 1f;
            accent = MILESTONE_GOLD_BACKGROUND;
        } else {
            int idx = Math.min(atlas.chronicleStageIndex(entry.id()), Math.max(0, entry.safeStages().size() - 1));
            var st = entry.safeStages().get(idx);
            int prog = atlas.chronicleStageProgress(entry.id());
            String lbl = st.label(spanish);
            objective = lbl.isBlank() ? entry.text(spanish).nextAction() : lbl;
            counter = (idx + 1) + "/" + entry.safeStages().size() + " · " + prog + "/" + st.safeCount();
            ratio = (float) prog / Math.max(1, st.safeCount());
            if (retrying) accent = MILESTONE_GOLD_BACKGROUND;
        }

        Identifier iconTex = Identifier.of("cobbleverse_challenges", "textures/gui/chronicles/" + entry.icon() + ".png");
        var font = client.textRenderer;
        List<OrderedText> lines = font.wrapLines(Text.literal(objective), width - 16);
        int shownLines = Math.min(3, lines.size());
        int height = 26 + 10 * shownLines;
        int ox = originX(sw, width);
        int oy = originY(sh, height);
        int right = ox + width - 6;

        context.fill(ox, oy, ox + width, oy + height, SHADOW);
        context.fill(ox, oy, ox + 2, oy + height, accent);
        context.drawTexture(iconTex, ox + 5, oy + 3, 14, 14, 0f, 0f, 16, 16, 16, 16);
        String trimTitle = font.trimToWidth(title, Math.max(12, width - 34 - font.getWidth(counter)));
        context.drawText(font, trimTitle, ox + 22, oy + 6, WHITE, false);
        context.drawText(font, counter, right - font.getWidth(counter), oy + 6, accent, false);
        int top = oy + 19;
        for (int i = 0; i < shownLines; i++) {
            context.drawText(font, lines.get(i), ox + 7, top, DISPLAY_MUTED, false);
            top += 10;
        }
        context.fill(ox + 7, top + 1, right, top + 3, DISPLAY);
        int fill = Math.round((right - (ox + 7)) * Math.max(0f, Math.min(1f, ratio)));
        if (fill > 0) context.fill(ox + 7, top + 1, ox + 7 + fill, top + 3, accent);
        return true;
    }

    private static int originX(int sw, int width) {
        return (corner == Corner.TOP_RIGHT || corner == Corner.BOTTOM_RIGHT) ? (sw - width - 8) : 8;
    }

    private static int originY(int sh, int height) {
        return (corner == Corner.BOTTOM_LEFT || corner == Corner.BOTTOM_RIGHT) ? Math.max(8, sh - height - 38) : 8;
    }

    private static void drawPinnedMission(DrawContext context, MinecraftClient client, int sw, int sh, int width) {
        if (tracker == null || tracker.width != width || tracker.language != Language.getInstance()) {
            tracker = prepare(client, width);
        }
        var font = client.textRenderer;
        int height = 26 + 10 * tracker.lines.size();
        int ox = originX(sw, width);
        int oy = originY(sh, height);
        context.fill(ox, oy, ox + width, oy + height, SHADOW);
        context.fill(ox, oy, ox + 2, oy + height, AQUA);
        context.drawTexture(pinned.ready() ? FINISHED : PIN, ox + 5, oy + 2, 0, 0, 16, 16, 16, 16);
        context.drawText(font, tracker.title, ox + 24, oy + 6, WHITE, false);
        int right = ox + width - 6;
        context.drawText(font, tracker.counter, right - font.getWidth(tracker.counter), oy + 6, AQUA, false);
        int top = oy + 19;
        for (var line : tracker.lines) {
            context.drawText(font, line, ox + 7, top, DISPLAY_MUTED, false);
            top += 10;
        }
        context.fill(ox + 7, top + 1, right, top + 3, DISPLAY);
        int fill = (int) ((long) (right - (ox + 7)) * pinned.progress() / Math.max(1, pinned.details().amount()));
        if (fill > 0) context.fill(ox + 7, top + 1, ox + 7 + fill, top + 3, AQUA);
    }

    private static void drawEchoesTracker(DrawContext context, MinecraftClient client, int sw, int sh, int width) {
        EchoesCatalog cat = ClientAtlasState.echoesCatalog();
        EchoesManager.CompactSnapshot es = ClientChallengeState.snapshot().atlas().echoes();
        if (cat == null || es == null) return;
        String targetId = (es.trackedId() != null && !es.trackedId().isBlank()) ? es.trackedId() : es.activeExpeditionId();
        if (targetId == null || targetId.isBlank()) return;

        String langCode = client.getLanguageManager().getLanguage();
        boolean spanish = langCode != null && langCode.toLowerCase(Locale.ROOT).startsWith("es");

        String title = "";
        String objective = "";
        String counter = "";
        float ratio = 0f;
        int accent = AQUA;
        Identifier iconTex = PIN;

        ExpeditionDef exp = cat.expedition(targetId);
        if (exp != null && !es.claimedExpeditions().contains(exp.id())) {
            title = exp.title().get(spanish);
            List<Stage> stages = exp.stagesFor(es.activeExpeditionRoute());
            int sIdx = es.expeditionStageIndex().getOrDefault(exp.id(), 0);
            boolean done = es.completedExpeditions().contains(exp.id()) || sIdx >= stages.size();
            iconTex = Identifier.of("cobbleverse_challenges", "textures/gui/" + exp.icon() + ".png");
            if (done) {
                objective = translate("pin_ready");
                counter = stages.size() + "/" + stages.size();
                ratio = 1f;
                accent = MILESTONE_GOLD_BACKGROUND;
            } else {
                Stage st = stages.get(sIdx);
                int prog = es.expeditionStageProgress().getOrDefault(exp.id(), 0);
                objective = st.desc().get(spanish);
                counter = prog + "/" + st.safeCount();
                ratio = (float) prog / Math.max(1, st.safeCount());
            }
        } else {
            EchoDef echo = cat.echo(targetId);
            if (echo != null && es.discoveredEchoes().contains(echo.id()) && !es.claimedEchoes().contains(echo.id())) {
                title = echo.title().get(spanish);
                int sIdx = es.echoStageIndex().getOrDefault(echo.id(), 0);
                boolean done = es.completedEchoes().contains(echo.id()) || sIdx >= echo.safeStages().size();
                iconTex = Identifier.of("cobbleverse_challenges", "textures/gui/" + echo.icon() + ".png");
                if (done) {
                    objective = translate("pin_ready");
                    counter = "★";
                    ratio = 1f;
                    accent = MILESTONE_GOLD_BACKGROUND;
                } else {
                    Stage st = echo.safeStages().get(sIdx);
                    int prog = es.echoStageProgress().getOrDefault(echo.id(), 0);
                    objective = st.desc().get(spanish);
                    counter = prog + "/" + st.safeCount();
                    ratio = (float) prog / Math.max(1, st.safeCount());
                }
            } else {
                MysteryDef mys = cat.mystery(targetId);
                if (mys != null && !es.claimedMysteries().contains(mys.id())) {
                    title = mys.title().get(spanish);
                    int sIdx = es.mysteryStageIndex().getOrDefault(mys.id(), 0);
                    iconTex = Identifier.of("cobbleverse_challenges", "textures/gui/" + mys.icon() + ".png");
                    if (es.completedMysteries().contains(mys.id())) {
                        objective = translate("pin_ready");
                        counter = "★";
                        ratio = 1f;
                        accent = MILESTONE_GOLD_BACKGROUND;
                    } else if (sIdx < mys.safeStages().size()) {
                        Stage st = mys.safeStages().get(sIdx);
                        int prog = es.mysteryStageProgress().getOrDefault(mys.id(), 0);
                        objective = st.desc().get(spanish);
                        counter = prog + "/" + st.safeCount();
                        ratio = (float) prog / Math.max(1, st.safeCount());
                    } else {
                        objective = translate("echoes140_puzzle_heading");
                        counter = "?";
                        ratio = 0.8f;
                        accent = MILESTONE_GOLD_BACKGROUND;
                    }
                }
            }
        }
        if (title.isEmpty()) return;

        var font = client.textRenderer;
        List<OrderedText> lines = font.wrapLines(Text.literal(objective), width - 16);
        int shownLines = Math.min(3, lines.size());
        int height = 26 + 10 * shownLines;
        int ox = originX(sw, width);
        int oy = originY(sh, height);
        int right = ox + width - 6;

        context.fill(ox, oy, ox + width, oy + height, SHADOW);
        context.fill(ox, oy, ox + 2, oy + height, accent);
        context.drawTexture(iconTex, ox + 5, oy + 3, 14, 14, 0f, 0f, 16, 16, 16, 16);
        String trimTitle = font.trimToWidth(title, Math.max(12, width - 34 - font.getWidth(counter)));
        context.drawText(font, trimTitle, ox + 22, oy + 6, WHITE, false);
        context.drawText(font, counter, right - font.getWidth(counter), oy + 6, accent, false);
        int top = oy + 19;
        for (int i = 0; i < shownLines; i++) {
            context.drawText(font, lines.get(i), ox + 7, top, DISPLAY_MUTED, false);
            top += 10;
        }
        context.fill(ox + 7, top + 1, right, top + 3, DISPLAY);
        int fill = Math.round((right - (ox + 7)) * Math.max(0f, Math.min(1f, ratio)));
        if (fill > 0) context.fill(ox + 7, top + 1, ox + 7 + fill, top + 3, accent);
    }

    private static Tracker prepare(MinecraftClient client, int width) {
        var font = client.textRenderer;
        var details = pinned.details();
        String goal = QuestText.description(details, false);
        String counter = pinned.progress() + "/" + details.amount();
        if (pinned.ready()) {
            goal = translate("pin_ready");
        } else {
            for (int index = 0; index < pinned.stages().size(); index++) {
                var stage = pinned.stages().get(index);
                if (stage.complete()) continue;
                String objective = QuestText.stage(details, index);
                if (!objective.isEmpty()) {
                    goal = objective;
                    counter = stage.counter();
                }
                break;
            }
        }
        String title = font.trimToWidth(QuestText.title(details), Math.max(0, width - 35 - font.getWidth(counter)));
        List<OrderedText> lines = font.wrapLines(Text.literal(goal), width - 15);
        return new Tracker(Language.getInstance(), width, title, counter, lines.subList(0, Math.min(4, lines.size())));
    }

    private record Tracker(Language language, int width, String title, String counter, List<OrderedText> lines) {}
}

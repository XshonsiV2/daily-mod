package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;
import static com.cobbleverse.challenges.client.QuestText.translate;

import com.cobbleverse.challenges.client.ClientChallengeState.Mission;
import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Language;

/** Session-local tracker. Pins never transfer to the next rotation, world or server. */
final class QuestHud {
    private static final Identifier PIN = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/pin.png");
    private static final Identifier FINISHED = Identifier.of("cobbleverse_challenges", "textures/gui/chapters/finished.png");
    private static Mission pinned;
    private static String pinnedTab;
    private static Tracker tracker;

    private QuestHud() {}

    static void register() {
        HudRenderCallback.EVENT.register((context, tickCounter) -> draw(context, MinecraftClient.getInstance()));
    }

    static void clear() {
        pinned = null;
        pinnedTab = null;
        tracker = null;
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
        if (pinned == null || client.options.hudHidden || client.player == null || client.currentScreen != null) return;
        int width = Math.min(196, context.getScaledWindowWidth() / 2 - 10);
        if (width < 90) return;
        if (tracker == null || tracker.width != width || tracker.language != Language.getInstance()) {
            tracker = prepare(client, width);
        }
        var font = client.textRenderer;
        int height = 26 + 10 * tracker.lines.size();
        context.fill(7, 8, 7 + width, 8 + height, SHADOW);
        context.fill(7, 8, 9, 8 + height, AQUA);
        context.drawTexture(pinned.ready() ? FINISHED : PIN, 12, 10, 0, 0, 16, 16, 16, 16);
        context.drawText(font, tracker.title, 31, 14, WHITE, false);
        int right = 1 + width;
        context.drawText(font, tracker.counter, right - font.getWidth(tracker.counter), 14, AQUA, false);
        int top = 27;
        for (var line : tracker.lines) {
            context.drawText(font, line, 14, top, DISPLAY_MUTED, false);
            top += 10;
        }
        context.fill(14, top + 1, right, top + 3, DISPLAY);
        int fill = (int) ((long) (right - 14) * pinned.progress() / Math.max(1, pinned.details().amount()));
        if (fill > 0) context.fill(14, top + 1, 14 + fill, top + 3, AQUA);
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

package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestText.localize;
import static com.cobbleverse.challenges.client.QuestText.translate;

import com.cobbleverse.challenges.client.ClientChallengeState.Mission;
import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;

/** Pre-wrapped, scrollable mission detail. The navigation and actions remain fixed outside this viewport. */
final class QuestPage {
    private static final int TEXT = 0xFF183C45;
    private static final int SUBTLE = 0xFF345862;
    private static final int TEAL = 0xFF155E61;
    private static final int GOLD = 0xFF874D0B;
    private static final int GREEN = 0xFF186143;
    private static final int LINE_HEIGHT = 11;
    private final TextRenderer font;
    private final int width;
    private final Mission mission;
    private final List<Line> lines = new ArrayList<>();
    private int y = 6;

    QuestPage(TextRenderer font, int width, Mission mission, Snapshot snapshot, NumberFormat money) {
        this.font = font;
        this.width = width - 18;
        this.mission = mission;
        var details = mission.details();
        String key = "challenge." + details.id();
        if (mission.locked()) {
            heading("requirements", GOLD);
            for (String required : details.requires()) {
                Mission previous = snapshot.main().stream().filter(m -> m.details().id().equals(required)).findFirst().orElse(null);
                boolean done = previous != null && previous.finished();
                String label = previous == null ? required : QuestText.title(previous.details());
                if (previous != null && !previous.details().chapter().equals(details.chapter())) {
                    var chapter = previous.details();
                    label = localize("chapter." + chapter.chapter() + ".title", chapter.chapterTitle()) + " · " + label;
                }
                paragraph((done ? "✓ " : "• ") + label, done ? GREEN : GOLD);
            }
        } else if (!details.story().isBlank()) {
            paragraph(localize(key + ".story", details.story()), SUBTLE);
        }

        heading("goals", TEAL);
        List<String> labels = new ArrayList<>();
        for (int index = 0; index < mission.stages().size(); index++) labels.add(QuestText.stage(details, index));
        if (labels.isEmpty() || labels.contains("")) {
            String count = labels.isEmpty() ? mission.progress() + "/" + details.amount() + "  " : "";
            paragraph(count + QuestText.description(details, false), TEXT);
        }
        for (int index = 0; index < labels.size(); index++) {
            var stage = mission.stages().get(index);
            String label = labels.get(index);
            if (label.isEmpty()) label = translate("goal_number", index + 1);
            paragraph((stage.complete() ? "✓ " : "• ") + stage.counter() + "  " + label, stage.complete() ? GREEN : TEXT);
        }
        if (!mission.locked() && !mission.finished()) {
            String radar = QuestText.radar(details);
            if (!radar.isEmpty()) {
                Registries.ITEM.getOrEmpty(Identifier.of("lumymon", radar)).ifPresent(item -> {
                    heading("field_hint", TEAL);
                    paragraph(Text.translatable(key + ".hint", item.getName()).getString(), SUBTLE);
                });
            }
        }
        if (mission.finished() && !details.ending().isBlank()) {
            heading("outcome", GREEN);
            paragraph(localize(key + ".ending", details.ending()), GREEN);
        }

        heading("prizes", GOLD);
        List<String> amounts = new ArrayList<>();
        if (details.dollars() > 0) amounts.add(translate("reward_currency", money.format(details.dollars())));
        if (details.trainerXp() > 0) amounts.add(translate("xp_reward", money.format(details.trainerXp())));
        for (var reward : details.rewards()) {
            Identifier id = Identifier.tryParse(reward.itemId());
            Item item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
            amounts.add(reward.count() + " × " + (item == null ? reward.itemId() : item.getName().getString()));
        }
        paragraph(amounts.isEmpty() ? translate("none") : String.join("  ·  ", amounts), TEXT);
    }

    Mission mission() { return mission; }
    int height() { return y + 4; }

    private void heading(String key, int color) {
        if (!lines.isEmpty()) y += 3;
        add(Text.literal(translate(key)).formatted(Formatting.BOLD), color);
    }

    private void paragraph(String text, int color) {
        add(Text.literal(text), color);
    }

    private void add(Text text, int color) {
        for (OrderedText line : font.wrapLines(text, Math.max(1, width))) {
            lines.add(new Line(line, y, color));
            y += LINE_HEIGHT;
        }
        y += 1;
    }

    void draw(DrawContext context, int left, int top, int bottom, int scroll) {
        for (Line line : lines) {
            int screenY = top + line.y - scroll;
            if (screenY >= bottom) break;
            if (screenY + LINE_HEIGHT > top) context.drawText(font, line.text, left + 9, screenY, line.color, false);
        }
    }

    private record Line(OrderedText text, int y, int color) {}
}

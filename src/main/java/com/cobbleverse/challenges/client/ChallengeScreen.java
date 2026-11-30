package com.cobbleverse.challenges.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

public final class ChallengeScreen extends Screen {
    private static final int PANEL_WIDTH = 560;
    private static final int ROW_HEIGHT = 64;
    private static final int CONTENT_TOP = 112;
    private static final int CONTENT_BOTTOM_MARGIN = 18;

    private Tab tab = Tab.DAILY;
    private int scrollOffset;

    public ChallengeScreen() {
        super(Text.translatable("screen.cobbleverse_challenges.title"));
    }

    private ChallengeScreen(Tab tab, int scrollOffset) {
        this();
        this.tab = tab;
        this.scrollOffset = scrollOffset;
    }

    @Override
    protected void init() {
        clampScroll();
    }

    public void refresh() {
        if (client != null) {
            client.setScreen(new ChallengeScreen(tab, scrollOffset));
        }
    }

    private void changeTab(Tab next) {
        if (client != null) {
            client.setScreen(new ChallengeScreen(next, 0));
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xFF090D24);

        int panelWidth = Math.min(PANEL_WIDTH, width - 20);
        int panelHeight = height - 20;
        int panelX = (width - panelWidth) / 2;
        int panelY = 10;
        int panelRight = panelX + panelWidth;
        int panelBottom = panelY + panelHeight;

        drawPixelBorder(context, panelX - 2, panelY - 2, panelRight + 2, panelBottom + 2);
        context.fill(panelX, panelY, panelRight, panelBottom, 0xFF151A3A);
        context.fill(panelX, panelY, panelRight, panelY + 3, 0xFFE8323D);
        context.fill(panelX + 3, panelY + 3, panelRight - 3, panelY + 6, 0xFF30375F);

        drawHeader(context, panelX, panelY, panelWidth);
        renderTabs(context, mouseX, mouseY, panelX, panelY, panelWidth);
        renderCycleInfo(context, panelX, panelY, panelWidth);
        renderMissions(context, mouseX, mouseY, panelX, panelY, panelWidth, panelBottom);
    }

    private void drawPixelBorder(DrawContext context, int left, int top, int right, int bottom) {
        context.fill(left, top, right, top + 4, 0xFFB51F32);
        context.fill(left, bottom - 4, right, bottom, 0xFFB51F32);
        context.fill(left, top, left + 4, bottom, 0xFFB51F32);
        context.fill(right - 4, top, right, bottom, 0xFFB51F32);
        context.fill(left + 8, top - 2, left + 20, top + 2, 0xFFFF4B58);
        context.fill(right - 20, top - 2, right - 8, top + 2, 0xFFFF4B58);
        context.fill(left + 8, bottom - 2, left + 20, bottom + 2, 0xFFFF4B58);
        context.fill(right - 20, bottom - 2, right - 8, bottom + 2, 0xFFFF4B58);
    }

    private void drawHeader(DrawContext context, int panelX, int panelY, int panelWidth) {
        drawPokeball(context, panelX + panelWidth / 2 - 126, panelY + 10);
        context.drawCenteredTextWithShadow(textRenderer, translate("screen.cobbleverse_challenges.brand"), width / 2 + 16, panelY + 13, 0xFFFFFFFF);
        context.fill(panelX + panelWidth / 2 - 82, panelY + 28, panelX + panelWidth / 2 + 82, panelY + 29, 0xFFE8323D);
        context.drawCenteredTextWithShadow(textRenderer, translate("screen.cobbleverse_challenges.subtitle"), width / 2, panelY + 31, 0xFFFFD6DC);
    }

    private void drawPokeball(DrawContext context, int x, int y) {
        context.fill(x + 3, y, x + 13, y + 3, 0xFFFFFFFF);
        context.fill(x, y + 3, x + 16, y + 13, 0xFFE8323D);
        context.fill(x + 3, y + 13, x + 13, y + 16, 0xFFF4F4F4);
        context.fill(x, y + 7, x + 16, y + 10, 0xFF171A32);
        context.fill(x + 5, y + 5, x + 11, y + 11, 0xFFF4F4F4);
        context.fill(x + 7, y + 7, x + 9, y + 9, 0xFF171A32);
    }

    private void renderTabs(DrawContext context, int mouseX, int mouseY, int panelX, int panelY, int panelWidth) {
        int gap = 6;
        int tabWidth = Math.min(150, (panelWidth - 32 - gap * 2) / 3);
        int totalWidth = tabWidth * 3 + gap * 2;
        int x = panelX + (panelWidth - totalWidth) / 2;
        int y = panelY + 50;

        for (int index = 0; index < Tab.values().length; index++) {
            Tab current = Tab.values()[index];
            int left = x + index * (tabWidth + gap);
            boolean selected = current == tab;
            boolean hovered = mouseX >= left && mouseX <= left + tabWidth && mouseY >= y && mouseY <= y + 24;
            int border = selected ? 0xFFFF4B58 : 0xFF737A9D;
            int fill = selected ? 0xFFB51F32 : (hovered ? 0xFF3B426D : 0xFF252B50);
            context.fill(left, y, left + tabWidth, y + 24, border);
            context.fill(left + 2, y + 2, left + tabWidth - 2, y + 22, fill);
            context.drawCenteredTextWithShadow(textRenderer, translate(current.translationKey), left + tabWidth / 2, y + 8, selected ? 0xFFFFFFFF : 0xFFC6CADF);
        }
    }

    private void renderCycleInfo(DrawContext context, int panelX, int panelY, int panelWidth) {
        JsonObject snapshot = ClientChallengeState.snapshot();
        String resetKey = tab == Tab.WEEKLY ? "weeklyReset" : "dailyReset";
        long resetAt = snapshot.has(resetKey) ? snapshot.get(resetKey).getAsLong() : 0L;
        String remaining = resetAt <= 0L ? "--:--:--" : countdown(resetAt);
        String cycleLabel = translate(tab.cycleTranslationKey);
        context.drawCenteredTextWithShadow(textRenderer, cycleLabel, width / 2, panelY + 79, 0xFFFFD6DC);
        if (tab != Tab.HISTORY) {
            context.drawCenteredTextWithShadow(textRenderer, translate("screen.cobbleverse_challenges.reset_in", remaining), width / 2, panelY + 96, 0xFFC6CADF);
        }
        context.fill(panelX + 12, panelY + 108, panelX + panelWidth - 12, panelY + 110, 0xFF737A9D);
    }

    private void renderMissions(DrawContext context, int mouseX, int mouseY, int panelX, int panelY, int panelWidth, int panelBottom) {
        List<JsonObject> missions = missionList(ClientChallengeState.snapshot());
        clampScroll(missions.size(), panelBottom);
        int contentTop = panelY + CONTENT_TOP;
        int contentBottom = panelBottom - CONTENT_BOTTOM_MARGIN;
        int visibleHeight = Math.max(ROW_HEIGHT, contentBottom - contentTop);

        context.enableScissor(panelX + 8, contentTop, panelX + panelWidth - 8, contentBottom);
        int visibleIndex = 0;
        for (int index = scrollOffset; index < missions.size(); index++) {
            int rowY = contentTop + visibleIndex * ROW_HEIGHT;
            if (rowY >= contentBottom) break;
            renderMission(context, mouseX, mouseY, panelX, panelWidth, rowY, missions.get(index));
            visibleIndex++;
        }
        context.disableScissor();

        if (missions.isEmpty()) {
            String message = translate(tab == Tab.HISTORY
                ? "screen.cobbleverse_challenges.empty_history"
                : "screen.cobbleverse_challenges.empty_missions");
            context.drawCenteredTextWithShadow(textRenderer, message, width / 2, contentTop + 20, 0xFFC6CADF);
        }
        int maxScroll = maxScroll(missions.size(), visibleHeight);
        if (maxScroll > 0) {
            String range = (scrollOffset + 1) + "-" + Math.min(missions.size(), scrollOffset + visibleRows(visibleHeight))
                + " / " + missions.size() + "  |  " + translate("screen.cobbleverse_challenges.wheel_hint");
            context.drawCenteredTextWithShadow(textRenderer, range, width / 2, contentBottom + 3, 0xFF8D93B5);
        }
    }

    private void renderMission(DrawContext context, int mouseX, int mouseY, int panelX, int panelWidth, int rowY, JsonObject mission) {
        int cardX = panelX + 12;
        int cardWidth = panelWidth - 24;
        int cardBottom = rowY + ROW_HEIGHT - 4;
        boolean hovered = mouseX >= cardX && mouseX <= cardX + cardWidth && mouseY >= rowY && mouseY <= cardBottom;
        String difficultyValue = getString(mission, "difficulty");
        int difficulty = difficultyColor(difficultyValue);

        context.fill(cardX - 1, rowY - 1, cardX + cardWidth + 1, cardBottom + 1, 0xFF737A9D);
        context.fill(cardX, rowY, cardX + cardWidth, cardBottom, hovered ? 0xFF30375F : 0xFF252B50);
        context.fill(cardX, rowY, cardX + 4, cardBottom, difficulty);

        int textX = cardX + 12;
        int buttonWidth = 94;
        int buttonX = cardX + cardWidth - buttonWidth - 8;
        int textWidth = buttonX - textX - 8;
        String title = localizedMissionText(mission, "title");
        context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(title, textWidth - 38), textX, rowY + 6, 0xFFFFFFFF);

        int current = Math.max(0, getInt(mission, "progress"));
        int amount = Math.max(0, getInt(mission, "amount"));
        String progress = difficultyName(difficultyValue) + "  " + Math.min(amount, current) + "/" + amount;
        context.drawTextWithShadow(textRenderer, progress, textX + textWidth - textRenderer.getWidth(progress), rowY + 6, difficulty);

        List<?> descriptionLines = textRenderer.wrapLines(Text.literal(localizedMissionText(mission, "description")), textWidth);
        if (!descriptionLines.isEmpty()) {
            context.drawTextWithShadow(textRenderer, (net.minecraft.text.OrderedText) descriptionLines.get(0), textX, rowY + 19, 0xFFC6CADF);
        }
        context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(rewardText(mission), textWidth), textX, rowY + 36, 0xFFFFD166);

        int barX = textX;
        int barY = rowY + 50;
        int barWidth = textWidth;
        context.fill(barX, barY, barX + barWidth, barY + 6, 0xFF10142C);
        context.fill(barX + 1, barY + 1, barX + barWidth - 1, barY + 5, 0xFF565E82);
        if (amount > 0 && current > 0) {
            int filled = Math.max(2, (barWidth - 2) * Math.min(amount, current) / amount);
            context.fill(barX + 1, barY + 1, barX + 1 + filled, barY + 5, difficulty);
        }

        int buttonHeight = 22;
        int buttonY = rowY + 18;
        boolean claimed = getBoolean(mission, "claimed");
        boolean ready = amount > 0 && current >= amount;
        boolean buttonHover = mouseX >= buttonX && mouseX <= buttonX + buttonWidth && mouseY >= buttonY && mouseY <= buttonY + buttonHeight;
        int buttonBorder = claimed ? 0xFF737A9D : (ready ? 0xFFFFD166 : 0xFF737A9D);
        int buttonFill = claimed ? 0xFF30375F : (ready ? (buttonHover ? 0xFFFF5B65 : 0xFFB51F32) : 0xFF343A62);
        context.fill(buttonX, buttonY, buttonX + buttonWidth, buttonY + buttonHeight, buttonBorder);
        context.fill(buttonX + 2, buttonY + 2, buttonX + buttonWidth - 2, buttonY + buttonHeight - 2, buttonFill);
        String buttonText = translate(claimed
            ? "screen.cobbleverse_challenges.claimed"
            : ready ? "screen.cobbleverse_challenges.claim" : "screen.cobbleverse_challenges.in_progress");
        context.drawCenteredTextWithShadow(textRenderer, buttonText, buttonX + buttonWidth / 2, buttonY + 7, claimed ? 0xFFC6CADF : 0xFFFFFFFF);
    }

    private List<JsonObject> missionList(JsonObject snapshot) {
        String key = tab == Tab.DAILY ? "daily" : tab == Tab.WEEKLY ? "weekly" : "history";
        JsonArray array = snapshot.has(key) && snapshot.get(key).isJsonArray() ? snapshot.getAsJsonArray(key) : new JsonArray();
        List<JsonObject> result = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject mission = element.getAsJsonObject();
            if (tab == Tab.HISTORY && !getBoolean(mission, "claimed")) continue;
            result.add(mission);
        }
        return result;
    }

    private void clampScroll() {
        clampScroll(missionList(ClientChallengeState.snapshot()).size(), height - 20);
    }

    private void clampScroll(int count, int panelBottom) {
        int availableHeight = Math.max(ROW_HEIGHT, panelBottom - 10 - CONTENT_TOP - CONTENT_BOTTOM_MARGIN);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll(count, availableHeight)));
    }

    private int maxScroll(int count, int availableHeight) {
        return Math.max(0, count - visibleRows(availableHeight));
    }

    private int visibleRows(int availableHeight) {
        return Math.max(1, availableHeight / ROW_HEIGHT);
    }

    private static int getInt(JsonObject object, String key) {
        try {
            return object.has(key) ? object.get(key).getAsInt() : 0;
        } catch (RuntimeException exception) {
            return 0;
        }
    }

    private static String getString(JsonObject object, String key) {
        return getString(object, key, "");
    }

    private static String getString(JsonObject object, String key, String fallback) {
        try {
            return object.has(key) ? object.get(key).getAsString() : fallback;
        } catch (RuntimeException exception) {
            return fallback;
        }
    }

    private static String localizedMissionText(JsonObject mission, String field) {
        String key = "challenge." + getString(mission, "id") + "." + field;
        String localized = translate(key);
        return localized.equals(key) ? getString(mission, field) : localized;
    }

    private static String translate(String key) {
        return Text.translatable(key).getString();
    }

    private static String translate(String key, Object... args) {
        return Text.translatable(key, args).getString();
    }

    private static boolean getBoolean(JsonObject object, String key) {
        try {
            return object.has(key) && object.get(key).getAsBoolean();
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static int difficultyColor(String difficulty) {
        return switch (difficulty.toLowerCase()) {
            case "easy" -> 0xFF55C878;
            case "normal" -> 0xFF64A7FF;
            case "hard" -> 0xFFFFA64D;
            case "elite" -> 0xFFFF4B58;
            default -> 0xFF9AA2C4;
        };
    }

    private static String difficultyName(String difficulty) {
        return switch (difficulty.toLowerCase()) {
            case "easy" -> translate("screen.cobbleverse_challenges.difficulty.easy");
            case "normal" -> translate("screen.cobbleverse_challenges.difficulty.normal");
            case "hard" -> translate("screen.cobbleverse_challenges.difficulty.hard");
            case "elite" -> translate("screen.cobbleverse_challenges.difficulty.elite");
            default -> difficulty;
        };
    }

    private static String rewardText(JsonObject mission) {
        int cobbleDollars = getInt(mission, "cobbleDollars");
        int candy = getInt(mission, "rareCandy");
        StringBuilder reward = new StringBuilder(translate("screen.cobbleverse_challenges.rewards"));
        boolean hasReward = false;
        if (cobbleDollars > 0) {
            reward.append(" $").append(cobbleDollars).append(" CobbleDollars");
            hasReward = true;
        }
        if (candy > 0) {
            if (hasReward) reward.append("  |  ");
            reward.append(candy).append(" ").append(translate(candy == 1
                ? "screen.cobbleverse_challenges.item.rare_candy"
                : "screen.cobbleverse_challenges.item.rare_candies"));
            hasReward = true;
        }
        if (mission.has("items") && mission.get("items").isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : mission.getAsJsonObject("items").entrySet()) {
                int count;
                try {
                    count = entry.getValue().getAsInt();
                } catch (RuntimeException exception) {
                    continue;
                }
                if (count <= 0) continue;
                if (hasReward) reward.append("  |  ");
                reward.append(count).append(" ").append(itemName(entry.getKey()));
                hasReward = true;
            }
        }
        return hasReward ? reward.toString() : translate("screen.cobbleverse_challenges.reward_on_completion");
    }

    private static String itemName(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        String key = "screen.cobbleverse_challenges.item." + path;
        String translated = translate(key);
        return translated.equals(key) ? path.replace('_', ' ') : translated;
    }

    private static String countdown(long resetAt) {
        Duration duration = Duration.between(Instant.now(), Instant.ofEpochMilli(resetAt));
        long seconds = Math.max(0L, duration.getSeconds());
        long days = seconds / 86400L;
        long hours = seconds % 86400L / 3600L;
        long minutes = seconds % 3600L / 60L;
        long rest = seconds % 60L;
        return days > 0L
            ? String.format("%d d %02d:%02d:%02d", days, hours, minutes, rest)
            : String.format("%02d:%02d:%02d", hours, minutes, rest);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int panelWidth = Math.min(PANEL_WIDTH, width - 20);
        int panelX = (width - panelWidth) / 2;
        int panelY = 10;
        int tabWidth = Math.min(150, (panelWidth - 32 - 12) / 3);
        int totalWidth = tabWidth * 3 + 12;
        int tabsX = panelX + (panelWidth - totalWidth) / 2;
        int tabsY = panelY + 50;
        if (mouseY >= tabsY && mouseY <= tabsY + 24) {
            for (int index = 0; index < Tab.values().length; index++) {
                int left = tabsX + index * (tabWidth + 6);
                if (mouseX >= left && mouseX <= left + tabWidth) {
                    changeTab(Tab.values()[index]);
                    return true;
                }
            }
        }

        if (tab != Tab.HISTORY) {
            int panelBottom = height - 10;
            int contentTop = panelY + CONTENT_TOP;
            int contentBottom = panelBottom - CONTENT_BOTTOM_MARGIN;
            if (mouseY >= contentTop && mouseY < contentBottom) {
                int rowIndex = (int) (mouseY - contentTop) / ROW_HEIGHT + scrollOffset;
                List<JsonObject> missions = missionList(ClientChallengeState.snapshot());
                if (rowIndex >= 0 && rowIndex < missions.size()) {
                    JsonObject mission = missions.get(rowIndex);
                    int cardX = panelX + 12;
                    int cardWidth = panelWidth - 24;
                    int buttonWidth = 94;
                    int buttonX = cardX + cardWidth - buttonWidth - 8;
                    int buttonY = contentTop + (rowIndex - scrollOffset) * ROW_HEIGHT + 18;
                    if (mouseX >= buttonX && mouseX <= buttonX + buttonWidth
                        && mouseY >= buttonY && mouseY <= buttonY + 22
                        && getInt(mission, "progress") >= getInt(mission, "amount")
                        && !getBoolean(mission, "claimed")) {
                        ClientChallengeState.requestClaim(getString(mission, "id"));
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int panelY = 10;
        int panelBottom = height - 10;
        int contentTop = panelY + CONTENT_TOP;
        int contentBottom = panelBottom - CONTENT_BOTTOM_MARGIN;
        int panelX = (width - Math.min(PANEL_WIDTH, width - 20)) / 2;
        if (mouseX < panelX || mouseX > panelX + Math.min(PANEL_WIDTH, width - 20)
            || mouseY < contentTop || mouseY > contentBottom) {
            return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
        }
        scrollOffset = Math.max(0, Math.min(
            maxScroll(missionList(ClientChallengeState.snapshot()).size(), contentBottom - contentTop),
            scrollOffset - (int) Math.signum(verticalAmount) * 2));
        return true;
    }

    private enum Tab {
        DAILY("screen.cobbleverse_challenges.daily", "screen.cobbleverse_challenges.cycle_daily"),
        WEEKLY("screen.cobbleverse_challenges.weekly", "screen.cobbleverse_challenges.cycle_weekly"),
        HISTORY("screen.cobbleverse_challenges.history", "screen.cobbleverse_challenges.cycle_history");

        private final String translationKey;
        private final String cycleTranslationKey;

        Tab(String translationKey, String cycleTranslationKey) {
            this.translationKey = translationKey;
            this.cycleTranslationKey = cycleTranslationKey;
        }
    }
}

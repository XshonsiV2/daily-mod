package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestScreenTextures.ICON_SIZE;

import com.cobbleverse.challenges.client.ClientChallengeState.Details;
import com.cobbleverse.challenges.client.ClientChallengeState.Mission;
import com.cobbleverse.challenges.client.ClientChallengeState.Reward;
import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.Language;
import org.lwjgl.glfw.GLFW;

public final class ChallengeScreen extends Screen {
    private static final String UI = "screen.cobbleverse_challenges.";
    private static final Identifier POKEDEX_CLICK = Identifier.of("cobblemon", "item.pokedex.click");
    private static final String CYCLE_SEPARATOR = " • ";
    private static final Pattern CYCLE_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private static final int ROW_HEIGHT = 56;
    private static final int CARD_HEIGHT = 52;
    private static final int BUTTON_TOP = 35;
    private static final int BUTTON_HEIGHT = 14;
    private static final int ICON_TEXT_GAP = 4;

    private static final int OUTLINE = 0xFF153542;
    private static final int DISPLAY = 0xFF2F6877;
    private static final int HEADER = 0xFF204B5B;
    private static final int TAB_IDLE = 0xFF2A5666;
    private static final int TAB_HOVER = 0xFF396B7B;
    private static final int TAB_SELECTED = 0xFF17667B;
    private static final int WHITE = 0xFFECFCFC;
    private static final int AQUA = 0xFF89F0EB;
    private static final int DISPLAY_MUTED = 0xFFBFE7E5;
    private static final int CARD = 0xFFD0EAE5;
    private static final int CARD_HOVER = 0xFFE3F6EF;
    private static final int CARD_EDGE = 0xFF376674;
    private static final int CARD_TEXT = 0xFF183C45;
    private static final int CARD_MUTED = 0xFF345862;
    private static final int TRACK = 0xFF9DBEBF;
    private static final int CLAIM_BUTTON = 0xFF256978;
    private static final int CLAIM_HOVER = 0xFF215768;
    private static final int COMPLETE = 0xFF207054;
    private static final int COMPLETE_BACKGROUND = 0xFFADE2CC;

    private static final Tab[] TABS = Tab.values();

    private final EnumMap<Tab, TabRows> rowsByTab = new EnumMap<>(Tab.class);
    private final int[] scrollPositions = new int[TABS.length];
    private Snapshot snapshot = ClientChallengeState.snapshot();
    private Tab tab = Tab.DAILY;
    private List<CardRow> rows = List.of();
    private Layout layout;
    private Language language;
    private QuestScreenTextures textures;
    private NumberFormat moneyFormat;
    private OrderedText journalTitle = OrderedText.EMPTY;
    private int titleScale;
    private int timerWidth;
    private String resetLabel = "";
    private String resetTime = "";
    private int resetLabelWidth;
    private int resetTimeWidth;
    private long displayedSecond = Long.MIN_VALUE;
    private long displayedReset = Long.MIN_VALUE;
    private final String[] tabLabels = new String[TABS.length];
    private final int[] tabLabelWidths = new int[TABS.length];
    private final boolean[] tabHasIcons = new boolean[TABS.length];
    private String emptyMessage;
    private int emptyMessageWidth;
    private int thumbDragOffset = -1;

    public ChallengeScreen() {
        super(Text.translatable(UI + "title"));
    }

    @Override
    protected void init() {
        layout = Layout.create(width, height);
        thumbDragOffset = -1;
        prepareLanguage();
    }

    void update(Snapshot next) {
        snapshot = next;
        if (layout != null) {
            refreshRows();
            updateCountdown();
        }
    }

    @Override
    public void tick() {
        updateCountdown();
    }

    private void switchTab(Tab next) {
        if (tab == next) return;
        tab = next;
        thumbDragOffset = -1;
        refreshRows();
        updateCountdown();
        playClick();
    }

    private void prepareLanguage() {
        language = Language.getInstance();
        textures = new QuestScreenTextures(client.getResourceManager());
        Locale locale = Locale.forLanguageTag(client.getLanguageManager().getLanguage().replace('_', '-'));
        moneyFormat = NumberFormat.getIntegerInstance(locale);
        String localizedReset = translate("reset_label");
        int clockWidth = textRenderer.getWidth("8 d 88:88:88");
        timerWidth = Math.min(layout.header.width() / 3, Math.max(clockWidth, textRenderer.getWidth(localizedReset)));
        resetLabel = trim(localizedReset, timerWidth);
        resetLabelWidth = textRenderer.getWidth(resetLabel);
        Text title = Text.translatable(UI + "journal").formatted(Formatting.BOLD);
        int titleWidth = Math.max(1, layout.header.width() - 50 - timerWidth);
        titleScale = textRenderer.getWidth(title) * 2 <= titleWidth ? 2 : 1;
        journalTitle = firstLine(title, titleWidth / titleScale);
        displayedSecond = Long.MIN_VALUE;
        updateCountdown();
        for (Tab view : TABS) {
            int index = view.ordinal();
            int availableWidth = layout.tabs[index].width() - 6;
            String label = translate(view.key);
            tabHasIcons[index] = textRenderer.getWidth(label) + ICON_SIZE + ICON_TEXT_GAP <= availableWidth;
            tabLabels[index] = trim(label, availableWidth);
            tabLabelWidths[index] = textRenderer.getWidth(tabLabels[index]);
        }
        rowsByTab.clear();
        refreshRows();
    }

    private void refreshRows() {
        List<Mission> missions = switch (tab) {
            case DAILY -> snapshot.daily();
            case WEEKLY -> snapshot.weekly();
            case HISTORY -> snapshot.history();
        };
        TabRows cached = rowsByTab.get(tab);
        if (cached != null && cached.missions.equals(missions)) {
            rows = cached.cards;
        } else {
            List<CardRow> previous = cached == null ? List.of() : cached.cards;
            rows = prepareRows(missions, previous);
            rowsByTab.put(tab, new TabRows(missions, rows));
        }
        emptyMessage = trim(translate(tab == Tab.HISTORY ? "empty_history" : "empty_missions"), layout.list.width() - 12);
        emptyMessageWidth = textRenderer.getWidth(emptyMessage);
        setScroll(scroll());
    }

    private List<CardRow> prepareRows(List<Mission> missions, List<CardRow> previous) {
        List<CardRow> prepared = new ArrayList<>(missions.size());
        for (int index = 0; index < missions.size(); index++) {
            Mission mission = missions.get(index);
            CardRow old = index < previous.size() ? previous.get(index) : null;
            if (old != null && mission.equals(old.mission)) {
                prepared.add(old);
                continue;
            }
            CardContent content = old != null && mission.details().equals(old.mission.details())
                ? old.content : prepareCard(mission.details());
            String progress = trim(mission.progress() + "/" + mission.details().amount(), layout.progressWidth());
            String status = translate(mission.claimed() ? "claimed" : mission.ready() ? "claim" : "in_progress");
            status = trim(status, layout.buttonWidth - 6);
            prepared.add(new CardRow(mission, content, progress, textRenderer.getWidth(progress),
                status, textRenderer.getWidth(status)));
        }
        return List.copyOf(prepared);
    }

    private CardContent prepareCard(Details details) {
        String prefix = "challenge." + details.id();
        String title = Text.translatableWithFallback(prefix + ".title", details.title()).getString();
        String objective = Text.translatableWithFallback(prefix + ".description", details.description()).getString();
        String caption = tab == Tab.HISTORY ? historyCaption(details.description()) : "";
        boolean hasCaption = !caption.isEmpty();
        if (hasCaption && objective.equals(details.description())) objective = "";

        Text boldTitle = Text.literal(title).formatted(Formatting.BOLD);
        List<OrderedText> titleLines = textRenderer.wrapLines(boldTitle, layout.textWidth());
        List<OrderedText> descriptionLines = textRenderer.wrapLines(Text.literal(objective), layout.textWidth());
        List<OrderedText> captionLines = hasCaption
            ? textRenderer.wrapLines(Text.literal(caption), layout.textWidth()) : List.of();
        OrderedText description = hasCaption ? line(captionLines, 0) : line(descriptionLines, 0);
        OrderedText descriptionLine2 = line(descriptionLines, hasCaption ? 0 : 1);
        List<OrderedText> descriptionTip = new ArrayList<>();
        if (hasCaption || titleLines.size() > 1 || descriptionLines.size() > 2) {
            int tooltipWidth = Math.min(280, Math.max(40, width - 30));
            descriptionTip.addAll(textRenderer.wrapLines(boldTitle, tooltipWidth));
            if (hasCaption) descriptionTip.addAll(textRenderer.wrapLines(Text.literal(caption), tooltipWidth));
            if (!objective.isEmpty()) descriptionTip.addAll(textRenderer.wrapLines(Text.literal(objective), tooltipWidth));
        }
        String difficulty = details.difficulty().toLowerCase(Locale.ROOT);
        String difficultyLabel = Text.translatableWithFallback(UI + "difficulty." + difficulty, details.difficulty()).getString();
        difficultyLabel = trim(difficultyLabel, layout.buttonWidth - 10);
        String dollars = details.dollars() > 0 ? Text.translatable(UI + "reward_currency", moneyFormat.format(details.dollars())).getString() : "";
        dollars = trim(dollars, layout.buttonWidth);
        int dollarsWidth = textRenderer.getWidth(dollars);
        List<ItemStack> icons = new ArrayList<>(2);
        List<OrderedText> awardTip = new ArrayList<>();
        if (details.dollars() > 0) {
            awardTip.add(Text.literal(moneyFormat.format(details.dollars()) + " CobbleDollars")
                .formatted(Formatting.GOLD).asOrderedText());
        }
        int iconSpace = layout.buttonWidth - dollarsWidth - (dollarsWidth > 0 ? 3 : 0);
        for (Reward reward : details.rewards()) {
            Identifier id = Identifier.tryParse(reward.itemId());
            Item item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
            String name = item == null ? reward.itemId() : item.getName().getString();
            awardTip.add(Text.literal(reward.count() + " × " + name).asOrderedText());
            if (item != null && icons.size() < 2 && (icons.size() + 1) * 17 <= iconSpace) {
                icons.add(item.getDefaultStack());
            }
        }
        if (tab != Tab.HISTORY && dollars.isEmpty() && icons.isEmpty() && !awardTip.isEmpty()) {
            dollars = trim(translate("rewards"), layout.buttonWidth);
            dollarsWidth = textRenderer.getWidth(dollars);
        }
        return new CardContent(line(titleLines, 0), description, descriptionLine2,
            difficultyLabel, textRenderer.getWidth(difficultyLabel), tier(difficulty), actionIcon(details.action()),
            dollars, dollarsWidth, List.copyOf(icons), List.copyOf(descriptionTip), List.copyOf(awardTip));
    }

    private static String historyCaption(String description) {
        int split = description.indexOf(CYCLE_SEPARATOR);
        if (split < 0) return "";
        String date = description.substring(split + CYCLE_SEPARATOR.length());
        if (!CYCLE_DATE.matcher(date).matches()) return "";
        String key = switch (description.substring(0, split).toLowerCase(Locale.ROOT)) {
            case "daily", "diarias" -> "daily";
            case "weekly", "semanales" -> "weekly";
            default -> null;
        };
        return key == null ? description : translate(key) + CYCLE_SEPARATOR + date;
    }

    private void updateCountdown() {
        if (tab == Tab.HISTORY || layout == null) return;
        long reset = tab == Tab.DAILY ? snapshot.dailyReset() : snapshot.weeklyReset();
        long now = System.currentTimeMillis() / 1000;
        if (reset == displayedReset && now == displayedSecond) return;
        displayedReset = reset;
        displayedSecond = now;
        if (reset <= 0) {
            resetTime = "--:--:--";
        } else {
            long remaining = Math.max(0, reset / 1000 - now);
            long days = remaining / 86400;
            String clock = twoDigits(remaining / 3600 % 24) + ":" + twoDigits(remaining / 60 % 60) + ":" + twoDigits(remaining % 60);
            resetTime = days == 0 ? clock : days + " d " + clock;
        }
        resetTime = trim(resetTime, timerWidth);
        resetTimeWidth = textRenderer.getWidth(resetTime);
    }

    private static String twoDigits(long value) {
        return value < 10 ? "0" + value : Long.toString(value);
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xAE10242E);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        if (language != Language.getInstance()) prepareLanguage();
        Rect shell = layout.shell;
        stepFill(context, shell.left + 2, shell.top + 3, shell.right + 2, shell.bottom + 3, 0xD0142027);
        context.fill(shell.left + 5, shell.top + 5, shell.right - 5, shell.bottom - 5, DISPLAY);
        if (!textures.drawFrame(context, shell.left, shell.top, shell.right, shell.bottom)) {
            plate(context, shell.left, shell.top, shell.right, shell.bottom, OUTLINE, 0xFFB3433F);
            context.fill(shell.left + 13, shell.top + 14, shell.right - 13, shell.bottom - 12, DISPLAY);
        }
        drawHeader(context);
        drawTabs(context, mouseX, mouseY);
        drawCards(context, mouseX, mouseY);
    }

    private void drawHeader(DrawContext context) {
        Rect header = layout.header;
        plate(context, header.left, header.top, header.right, header.bottom, OUTLINE, HEADER);
        context.fill(header.left + 2, header.bottom - 2, header.right - 2, header.bottom - 1, 0xFF589EAA);
        int centerY = (header.top + header.bottom) / 2;
        plate(context, header.left + 5, centerY - 11, header.left + 27, centerY + 11, 0xFF559CAB, OUTLINE);
        textures.drawIcon(context, Icon.JOURNAL, header.left + 8, centerY - 8, true);
        var matrices = context.getMatrices();
        matrices.push();
        matrices.translate(header.left + 33, centerY - 4 * titleScale, 0);
        matrices.scale(titleScale, titleScale, 1);
        context.drawText(textRenderer, journalTitle, 0, 0, WHITE, false);
        matrices.pop();

        if (tab != Tab.HISTORY) {
            int right = header.right - 11;
            stepFill(context, right - timerWidth - 5, centerY - 11, right + 5, centerY + 11, OUTLINE);
            context.drawText(textRenderer, resetLabel, right - resetLabelWidth, centerY - 9, DISPLAY_MUTED, false);
            context.drawText(textRenderer, resetTime, right - resetTimeWidth, centerY + 1, AQUA, false);
        }
    }

    private void drawTabs(DrawContext context, int mouseX, int mouseY) {
        for (Tab view : TABS) {
            int index = view.ordinal();
            Rect button = layout.tabs[index];
            boolean current = view == tab;
            int fill = current ? TAB_SELECTED : button.contains(mouseX, mouseY) ? TAB_HOVER : TAB_IDLE;
            plate(context, button.left, button.top, button.right, button.bottom, OUTLINE, fill);
            if (current) {
                context.fill(button.left + 3, button.bottom - 2, button.right - 3, button.bottom - 1, AQUA);
            }
            int labelWidth = tabLabelWidths[index];
            int iconsWidth = tabHasIcons[index] ? ICON_SIZE + ICON_TEXT_GAP : 0;
            int left = button.left + (button.width() - labelWidth - iconsWidth) / 2;
            int centerY = (button.top + button.bottom) / 2;
            if (tabHasIcons[index]) textures.drawIcon(context, view.icon, left, centerY - ICON_SIZE / 2, current);
            context.drawText(textRenderer, tabLabels[index], left + iconsWidth, centerY - 4,
                current ? WHITE : DISPLAY_MUTED, false);
        }
    }

    private void drawCards(DrawContext context, int mouseX, int mouseY) {
        Rect viewport = layout.list;
        if (viewport.width() <= 0 || viewport.height() <= 0) return;
        if (rows.isEmpty()) {
            int x = viewport.left + (viewport.width() - emptyMessageWidth) / 2;
            int y = viewport.top + Math.min(22, Math.max(0, (viewport.height() - 9) / 2));
            plate(context, viewport.left, viewport.top, viewport.right, Math.min(viewport.bottom, y + 18), OUTLINE, HEADER);
            context.drawText(textRenderer, emptyMessage, x, y, DISPLAY_MUTED, false);
            return;
        }
        int scroll = scroll();
        int first = scroll / ROW_HEIGHT;
        int end = Math.min(rows.size(), (scroll + viewport.height() + ROW_HEIGHT - 1) / ROW_HEIGHT);
        boolean pointerInList = viewport.contains(mouseX, mouseY);
        List<OrderedText> tooltip = List.of();
        context.enableScissor(viewport.left, viewport.top, viewport.right, viewport.bottom);
        for (int index = first; index < end; index++) {
            int y = cardTop(index);
            CardRow row = rows.get(index);
            boolean hovered = pointerInList && mouseY >= y && mouseY < y + CARD_HEIGHT;
            drawCard(context, row, y, hovered, mouseX, mouseY);
            if (hovered && mouseY < y + BUTTON_TOP) {
                tooltip = mouseX >= layout.buttonLeft() && mouseY >= y + 14
                    ? row.content.awardTip : row.content.descriptionTip;
            }
        }
        context.disableScissor();
        drawScrollbar(context);
        if (!tooltip.isEmpty() && thumbDragOffset < 0) {
            context.drawOrderedTooltip(textRenderer, tooltip, mouseX, mouseY);
        }
    }

    private void drawCard(DrawContext context, CardRow row, int y, boolean hovered, int mouseX, int mouseY) {
        Rect list = layout.list;
        CardContent text = row.content;
        Tier tier = text.tier;
        plate(context, list.left, y, list.right, y + CARD_HEIGHT, OUTLINE, hovered ? CARD_HOVER : CARD);
        context.fill(list.left + 4, y + 1, list.right - 3, y + 2, 0xFFF0FBF5);
        context.fill(list.left + 1, y + 4, list.left + 3, y + CARD_HEIGHT - 4, tier.accent);
        plate(context, list.left + 7, y + 8, list.left + 29, y + 30, CARD_EDGE, HEADER);
        textures.drawIcon(context, text.icon, list.left + 10, y + 11, true);

        int left = list.left + 34;
        int right = list.right - 7;
        context.drawText(textRenderer, text.title, left, y + 6, CARD_TEXT, false);
        context.drawText(textRenderer, text.description, left, y + 18, CARD_MUTED, false);
        context.drawText(textRenderer, text.descriptionLine2, left, y + 28, CARD_MUTED, false);
        int difficultyX = right - 4 - text.difficultyWidth;
        stepFill(context, difficultyX - 4, y + 4, right, y + 16, tier.badge);
        context.drawText(textRenderer, text.difficulty, difficultyX, y + 6, tier.ink, false);
        int iconsLeft = right - text.awardIcons.size() * 17;
        int dollarsRight = iconsLeft - (text.awardIcons.isEmpty() ? 0 : 3);
        context.drawText(textRenderer, text.dollars, dollarsRight - text.dollarsWidth, y + 21, CARD_TEXT, false);
        for (int index = 0; index < text.awardIcons.size(); index++) {
            context.drawItemWithoutEntity(text.awardIcons.get(index), iconsLeft + index * 17, y + 17);
        }

        int buttonLeft = layout.buttonLeft();
        int barLeft = list.left + 8;
        int progressLeft = buttonLeft - row.progressWidth - 6;
        int barRight = progressLeft - 5;
        boolean claimed = row.mission.claimed();
        if (barRight > barLeft) {
            int fill = (int) ((long) (barRight - barLeft) * row.mission.progress() / Math.max(1, row.mission.details().amount()));
            context.fill(barLeft, y + 39, barRight, y + 45, TRACK);
            if (fill > 0) context.fill(barLeft, y + 39, barLeft + fill, y + 45, claimed ? COMPLETE : tier.accent);
        }
        context.drawText(textRenderer, row.progress, progressLeft, y + 38, CARD_TEXT, false);
        boolean ready = row.mission.ready() && tab != Tab.HISTORY;
        boolean buttonHover = hovered && overClaim(y, mouseX, mouseY);
        int button = ready ? (buttonHover ? CLAIM_HOVER : CLAIM_BUTTON) : claimed ? COMPLETE_BACKGROUND : 0xFFBDDAD6;
        int label = ready ? WHITE : claimed ? COMPLETE : CARD_MUTED;
        if (ready) {
            plate(context, buttonLeft, y + BUTTON_TOP, right, y + BUTTON_TOP + BUTTON_HEIGHT, OUTLINE, button);
        } else {
            stepFill(context, buttonLeft, y + BUTTON_TOP, right, y + BUTTON_TOP + BUTTON_HEIGHT, button);
        }
        context.drawText(textRenderer, row.status, buttonLeft + (layout.buttonWidth - row.statusWidth) / 2, y + 38, label, false);
    }

    private static void plate(DrawContext context, int left, int top, int right, int bottom, int edge, int fill) {
        stepFill(context, left, top, right, bottom, edge);
        stepFill(context, left + 1, top + 1, right - 1, bottom - 1, fill);
    }

    private static void stepFill(DrawContext context, int left, int top, int right, int bottom, int color) {
        context.fill(left + 1, top, right - 1, bottom, color);
        context.fill(left, top + 1, left + 1, bottom - 1, color);
        context.fill(right - 1, top + 1, right, bottom - 1, color);
    }

    private void drawScrollbar(DrawContext context) {
        Rect track = layout.scrollbar;
        if (maxScroll() == 0) return;
        int top = thumbTop();
        context.fill(track.left, track.top, track.right, track.bottom, OUTLINE);
        context.fill(track.left, top, track.right, top + thumbHeight(), thumbDragOffset >= 0 ? WHITE : AQUA);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        for (Tab view : TABS) {
            if (layout.tabs[view.ordinal()].contains(mouseX, mouseY)) {
                switchTab(view);
                return true;
            }
        }
        if (maxScroll() > 0 && layout.scrollbar.contains(mouseX, mouseY)) {
            int top = thumbTop();
            thumbDragOffset = mouseY >= top && mouseY < top + thumbHeight() ? (int) mouseY - top : thumbHeight() / 2;
            dragScrollbar(mouseY);
            return true;
        }
        if (tab != Tab.HISTORY && layout.list.contains(mouseX, mouseY)) {
            int index = ((int) mouseY - layout.list.top + scroll()) / ROW_HEIGHT;
            if (index < rows.size() && rows.get(index).mission.ready() && overClaim(cardTop(index), mouseX, mouseY)) {
                ClientChallengeState.requestClaim(rows.get(index).mission.details().id());
                playClick();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (thumbDragOffset >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragScrollbar(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (thumbDragOffset >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            thumbDragOffset = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount != 0 && (layout.list.contains(mouseX, mouseY) || layout.scrollbar.contains(mouseX, mouseY))) {
            setScroll(scroll() - (int) Math.round(verticalAmount * 29));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> switchTab(TABS[(tab.ordinal() + TABS.length - 1) % TABS.length]);
            case GLFW.GLFW_KEY_RIGHT -> switchTab(TABS[(tab.ordinal() + 1) % TABS.length]);
            case GLFW.GLFW_KEY_UP -> setScroll(scroll() - ROW_HEIGHT);
            case GLFW.GLFW_KEY_DOWN -> setScroll(scroll() + ROW_HEIGHT);
            case GLFW.GLFW_KEY_PAGE_UP -> setScroll(scroll() - layout.list.height());
            case GLFW.GLFW_KEY_PAGE_DOWN -> setScroll(scroll() + layout.list.height());
            case GLFW.GLFW_KEY_HOME -> setScroll(0);
            case GLFW.GLFW_KEY_END -> setScroll(maxScroll());
            default -> { return super.keyPressed(keyCode, scanCode, modifiers); }
        }
        return true;
    }

    private void playClick() {
        var sound = Registries.SOUND_EVENT.getOrEmpty(POKEDEX_CLICK).orElse(SoundEvents.UI_BUTTON_CLICK.value());
        client.getSoundManager().play(PositionedSoundInstance.master(sound, 1.0F));
    }

    private boolean overClaim(int y, double mouseX, double mouseY) {
        return mouseX >= layout.buttonLeft() && mouseX < layout.list.right - 7
            && mouseY >= y + BUTTON_TOP && mouseY < y + BUTTON_TOP + BUTTON_HEIGHT;
    }

    private int cardTop(int index) {
        return layout.list.top + index * ROW_HEIGHT - scroll();
    }

    private int scroll() {
        return scrollPositions[tab.ordinal()];
    }

    private void setScroll(int scroll) {
        scrollPositions[tab.ordinal()] = Math.min(maxScroll(), Math.max(0, scroll));
    }

    private int maxScroll() {
        return Math.max(0, rows.size() * ROW_HEIGHT - (rows.isEmpty() ? 0 : ROW_HEIGHT - CARD_HEIGHT) - layout.list.height());
    }

    private int thumbHeight() {
        int height = layout.scrollbar.height();
        return Math.min(height, Math.max(12, height * height / Math.max(1, height + maxScroll())));
    }

    private int thumbTop() {
        return layout.scrollbar.top + (layout.scrollbar.height() - thumbHeight()) * scroll() / Math.max(1, maxScroll());
    }

    private void dragScrollbar(double mouseY) {
        int range = Math.max(1, layout.scrollbar.height() - thumbHeight());
        double relative = mouseY - layout.scrollbar.top - thumbDragOffset;
        setScroll((int) Math.round(relative * maxScroll() / range));
    }

    private OrderedText firstLine(Text text, int maxWidth) {
        return line(textRenderer.wrapLines(text, maxWidth), 0);
    }

    private static OrderedText line(List<OrderedText> lines, int index) {
        return lines.size() > index ? lines.get(index) : OrderedText.EMPTY;
    }

    private String trim(String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (textRenderer.getWidth(text) <= maxWidth) return text;
        String ellipsis = "…";
        int remaining = maxWidth - textRenderer.getWidth(ellipsis);
        return remaining > 0 ? textRenderer.trimToWidth(text, remaining) + ellipsis : "";
    }

    private static String translate(String key) {
        return Text.translatable(UI + key).getString();
    }

    private static Tier tier(String difficulty) {
        return switch (difficulty) {
            case "easy" -> Tier.EASY;
            case "normal" -> Tier.NORMAL;
            case "hard" -> Tier.HARD;
            case "elite" -> Tier.ELITE;
            default -> Tier.UNKNOWN;
        };
    }

    private static Icon actionIcon(String action) {
        return switch (action.toLowerCase(Locale.ROOT)) {
            case "catch" -> Icon.CAPTURE;
            case "defeat" -> Icon.DEFEAT;
            case "evolve" -> Icon.EVOLVE;
            case "breed" -> Icon.BREED;
            case "trade" -> Icon.TRADE;
            case "fish" -> Icon.FISH;
            case "mine" -> Icon.MINE;
            case "craft" -> Icon.CRAFT;
            case "explore" -> Icon.EXPLORE;
            case "heal" -> Icon.HEAL;
            case "battle" -> Icon.BATTLE;
            default -> Icon.JOURNAL;
        };
    }

    private enum Tier {
        EASY(0xFF18573F, 0xFFABE0C6, 0xFF348B67),
        NORMAL(0xFF1C5268, 0xFFAADBE8, 0xFF30859E),
        HARD(0xFF793E22, 0xFFF4D1AA, 0xFFAD6541),
        ELITE(0xFF5B3E77, 0xFFDBCDF0, 0xFF8462A5),
        UNKNOWN(CARD_MUTED, 0xFFC6DDDA, CARD_EDGE);

        final int ink;
        final int badge;
        final int accent;

        Tier(int ink, int badge, int accent) {
            this.ink = ink;
            this.badge = badge;
            this.accent = accent;
        }
    }

    private enum Tab {
        DAILY("daily", Icon.DAILY),
        WEEKLY("weekly", Icon.WEEKLY),
        HISTORY("history", Icon.HISTORY);

        final String key;
        final Icon icon;

        Tab(String key, Icon icon) {
            this.key = key;
            this.icon = icon;
        }
    }

    private record TabRows(List<Mission> missions, List<CardRow> cards) {}

    private record CardRow(Mission mission, CardContent content, String progress,
                           int progressWidth, String status, int statusWidth) {}

    private record CardContent(OrderedText title, OrderedText description, OrderedText descriptionLine2,
                               String difficulty, int difficultyWidth, Tier tier, Icon icon,
                               String dollars, int dollarsWidth, List<ItemStack> awardIcons,
                               List<OrderedText> descriptionTip, List<OrderedText> awardTip) {}

    private record Rect(int left, int top, int right, int bottom) {
        int width() { return Math.max(0, right - left); }
        int height() { return Math.max(0, bottom - top); }

        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    private record Layout(Rect shell, Rect header, Rect[] tabs, Rect list, Rect scrollbar, int buttonWidth) {
        static Layout create(int width, int height) {
            int margin = width < 220 || height < 200 ? 4 : 8;
            int w = Math.max(0, Math.min(width - margin * 2, 440));
            int h = Math.max(0, Math.min(height - margin * 2, 320));
            int x = (width - w) / 2;
            int y = (height - h) / 2;
            Rect shell = new Rect(x, y, x + w, y + h);
            int inset = w < 260 ? 19 : 23;
            int headerHeight = h < 230 ? 26 : 30;
            Rect header = new Rect(x + inset, y + 20, x + w - inset, y + 20 + headerHeight);
            int tabY = header.bottom + 5;
            int tabHeight = h < 230 ? 19 : 22;
            int tabGap = 4;
            int available = Math.max(0, header.width() - (TABS.length - 1) * tabGap);
            Rect[] tabs = new Rect[TABS.length];
            for (int index = 0; index < tabs.length; index++) {
                int left = header.left + index * tabGap;
                tabs[index] = new Rect(left + available * index / tabs.length, tabY,
                    left + available * (index + 1) / tabs.length, tabY + tabHeight);
            }
            Rect list = new Rect(header.left, tabY + tabHeight + 5, header.right - 8, shell.bottom - 15);
            Rect scrollbar = new Rect(list.right + 4, list.top, header.right, list.bottom);
            int buttonWidth = Math.min(84, Math.max(w < 260 ? 53 : 68, list.width() / 4));
            return new Layout(shell, header, tabs, list, scrollbar, buttonWidth);
        }

        int buttonLeft() { return list.right - 7 - buttonWidth; }
        int textWidth() { return Math.max(1, buttonLeft() - list.left - 40); }
        int progressWidth() { return Math.max(0, Math.min(80, buttonLeft() - list.left - 14)); }
    }
}

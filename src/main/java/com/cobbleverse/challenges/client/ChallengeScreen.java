package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;
import static com.cobbleverse.challenges.client.QuestScreenTextures.ICON_SIZE;
import static com.cobbleverse.challenges.client.QuestText.UI;
import static com.cobbleverse.challenges.client.QuestText.localize;
import static com.cobbleverse.challenges.client.QuestText.translate;

import com.cobbleverse.challenges.DailyChest;
import com.cobbleverse.challenges.TrainerProgress.MilestoneView;
import com.cobbleverse.challenges.TrainerProgress.View;
import com.cobbleverse.challenges.client.ClientChallengeState.Details;
import com.cobbleverse.challenges.client.ClientChallengeState.Mission;
import com.cobbleverse.challenges.client.ClientChallengeState.Reward;
import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import com.cobbleverse.challenges.client.QuestScreenTextures.Icon;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.Language;
import org.lwjgl.glfw.GLFW;

public final class ChallengeScreen extends Screen {
    private static final int NAV_HEIGHT = 22;
    private static final int FOOTER_HEIGHT = 24;
    private static final Identifier POKEDEX_CLICK = Identifier.of("cobblemon", "item.pokedex.click");
    private static final String CYCLE_SEPARATOR = " • ";
    private static final String LEGENDS_CHAPTER_ID = "legends_codex";
    private static final Pattern CYCLE_DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private static final int TRAINER_STATS_HEIGHT = 99;
    private static final int MILESTONE_ITEM_WIDTH = 34;
    private static final int MILESTONE_ITEM_HEIGHT = 19;
    private static final ItemStack MILESTONE_CURRENCY_ICON = new ItemStack(Items.GOLD_NUGGET);
    private static final ItemStack DAILY_CHEST_ICON = new ItemStack(Items.CHEST);
    private static final int ROW_HEIGHT = 56;
    private static final int CARD_HEIGHT = 52;
    private static final int BUTTON_TOP = 35;
    private static final int BUTTON_HEIGHT = 14;
    private static final int ICON_TEXT_GAP = 4;


    private static final Tab[] TABS = Tab.values();

    private final EnumMap<Tab, TabRows> rowsByTab = new EnumMap<>(Tab.class);
    private final int[] scrollPositions = new int[TABS.length];
    private Snapshot snapshot = ClientChallengeState.snapshot();
    private static Tab lastTab = Tab.MAIN;

    static void resetSessionState() {
        lastTab = Tab.MAIN;
        TrainerJournalView.resetAlbumFilter();
    }
    private Tab tab = lastTab;
    private int focus = -1;
    private long tabChangedAt;
    private String atlasCount = "";
    private String atlasName = "";
    private int atlasCountWidth, atlasRuleWidth;
    private String summary = "";
    private int summaryWidth;
    private String storyLabel, specialsLabel, backLabel;
    private String trainerProgressionLabel, trainerJournalLabel;
    private String dailyMissionsLabel, dailyPokemonLabel;
    private String weeklyMissionsLabel, weeklyChallengesLabel, weeklyCircuitLabel;
    private final boolean[] tabReady = new boolean[TABS.length];
    private boolean specials;
    private boolean trainerJournal;
    private int trainerJournalScroll;
    private boolean dailyPokemonTab;
    private int dailyPokemonScroll;
    private WeeklySubtab weeklySubtab = WeeklySubtab.MISSIONS;
    private int weeklyChallengesScroll;
    private int weeklyCircuitScroll;
    private final VoluntaryChallengesView voluntaryView = new VoluntaryChallengesView();
    private final MasterCircuitView circuitView = new MasterCircuitView();
    private boolean inLegends;
    private boolean spanishLocale;
    private final LegendsCodexView legendsView = new LegendsCodexView();
    private String chapterId;
    private List<Chapter> chapters = List.of();
    private int indexScroll;
    private QuestPage detail;
    private int detailScroll;
    private List<CardRow> rows = List.of();
    private Layout layout;
    private Language language;
    private QuestScreenTextures textures;
    private AtlasIcons atlasIcons;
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
    private boolean showTabIcons;
    private String emptyMessage;
    private int emptyMessageWidth;
    private record TrainerLabels(String rank, String level, String xp, String streak, String totals,
                                 String boards, String bonuses, String milestones) {}
    private TrainerLabels trainerLabels;
    private List<MilestoneRow> milestones = List.of();
    private int thumbDragOffset = -1;

    public ChallengeScreen() {
        super(Text.translatable(UI + "title"));
    }

    @Override
    protected void init() {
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
        if (tab == next) {
            if (inLegends) {
                inLegends = false;
                legendsView.reset();
                refreshRows();
                playClick();
                return;
            }
            if (detail != null) closeDetail();
            else if (inChapter()) setChapter(null);
            return;
        }
        detail = null;
        inLegends = false;
        legendsView.reset();
        tab = lastTab = next;
        focus = -1;
        tabChangedAt = System.nanoTime();
        thumbDragOffset = -1;
        refreshRows();
        updateCountdown();
        playClick();
    }

    private void prepareLanguage() {
        layout = Layout.create(width, height);
        language = Language.getInstance();
        textures = new QuestScreenTextures(client.getResourceManager());
        atlasIcons = new AtlasIcons(client.getResourceManager());
        String langCode = client.getLanguageManager().getLanguage();
        spanishLocale = langCode != null && langCode.toLowerCase(Locale.ROOT).startsWith("es");
        Locale locale = Locale.forLanguageTag(langCode.replace('_', '-'));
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
        // Reserve the same padding on both sides of each translated label.
        int textSpace = layout.header.width() - 4 * (TABS.length - 1);
        int labels = 0;
        for (Tab view : TABS) {
            int index = view.ordinal();
            tabLabels[index] = translate(view.key);
            tabLabelWidths[index] = textRenderer.getWidth(tabLabels[index]);
            labels += tabLabelWidths[index];
        }
        int free = textSpace - labels;
        showTabIcons = free >= TABS.length * (ICON_SIZE + ICON_TEXT_GAP + 8);
        int left = layout.header.left;
        for (int i = 0; i < TABS.length; i++) {
            Rect original = layout.tabs[i];
            if (free >= TABS.length * 6) {
                int padding = free * (i + 1) / TABS.length - free * i / TABS.length;
                int right = left + tabLabelWidths[i] + padding;
                layout.tabs[i] = new Rect(left, original.top, right, original.bottom);
                left = right + 4;
            } else {
                tabLabels[i] = trim(tabLabels[i], original.width() - 6);
                tabLabelWidths[i] = textRenderer.getWidth(tabLabels[i]);
            }
        }
        storyLabel = translate("story");
        specialsLabel = translate("specials");
        trainerProgressionLabel = translate("trainer_progression_tab");
        trainerJournalLabel = translate("trainer_journal_tab");
        dailyMissionsLabel = translate("daily_missions_tab");
        dailyPokemonLabel = translate("daily_pokemon_tab");
        weeklyMissionsLabel = translate("weekly_missions_tab");
        weeklyChallengesLabel = translate("weekly_challenges_tab");
        weeklyCircuitLabel = translate("weekly_circuit_tab");
        backLabel = "‹ " + translate("back");
        rowsByTab.clear();
        refreshRows();
    }

    private void refreshRows() {
        tabReady[Tab.MAIN.ordinal()] = snapshot.main().stream().anyMatch(Mission::ready) || snapshot.atlas().hasAnyReady();
        tabReady[Tab.DAILY.ordinal()] = snapshot.daily().stream().anyMatch(Mission::ready)
            || (snapshot.dailyChest() != null && (snapshot.dailyChest().available() || snapshot.dailyChest().pending()));
        tabReady[Tab.WEEKLY.ordinal()] = snapshot.weekly().stream().anyMatch(Mission::ready)
            || (snapshot.voluntary() != null && snapshot.voluntary().hasClaimable());
        tabReady[Tab.TRAINER.ordinal()] = snapshot.trainer() != null && snapshot.trainer().milestones().stream()
            .anyMatch(m -> m.unlocked() && !m.claimed());
        if (tab == Tab.MAIN) {
            var grouped = new LinkedHashMap<String, List<Mission>>();
            for (Mission mission : snapshot.main()) {
                if (mission.details().optional() == specials) {
                    grouped.computeIfAbsent(mission.details().chapter(), ignored -> new ArrayList<>()).add(mission);
                }
            }
            List<Chapter> built = new ArrayList<>();
            if (specials && ClientAtlasState.catalog() != null) {
                ClientAtlasState atlas = snapshot.atlas();
                built.add(new Chapter(LEGENDS_CHAPTER_ID, translate("legends_codex"), List.of(),
                    atlas.completedQuests(), atlas.hasAnyReady(), atlas.totalQuests()));
            }
            for (var entry : grouped.entrySet()) {
                built.add(Chapter.of(entry.getKey(), entry.getValue()));
            }
            chapters = List.copyOf(built);
            if (!grouped.containsKey(chapterId)) chapterId = null;
            int done = 0, total = 0;
            for (Chapter ch : chapters) {
                if (LEGENDS_CHAPTER_ID.equals(ch.id)) continue;
                done += ch.done;
                total += ch.total;
            }
            atlasCount = inLegends
                ? snapshot.atlas().completedQuests() + " / " + snapshot.atlas().totalQuests()
                : done + " / " + total;
            atlasCountWidth = textRenderer.getWidth(atlasCount);
            String heading = inLegends ? translate("legends_codex") : translate("atlas");
            atlasName = trim(heading, layout.header.width() - 47 - atlasCountWidth);
            atlasRuleWidth = layout.header.width() - atlasCountWidth - textRenderer.getWidth(atlasName) - 57;
            prepareTiles();
            if (inLegends) legendsView.refresh(legendsHost);
        }
        List<Mission> missions = switch (tab) {
            case MAIN -> inChapter() ? chapters.get(chapterIndex()).missions : List.of();
            case DAILY -> snapshot.daily();
            case WEEKLY -> snapshot.weekly();
            case HISTORY -> snapshot.history();
            case TRAINER -> List.of();
        };
        summary = switch (tab) {
            case HISTORY -> translate("history") + " · " + missions.size();
            case TRAINER -> snapshot.trainer() == null ? "" : translate("trainer_level", snapshot.trainer().level());
            default -> "";
        };
        summaryWidth = textRenderer.getWidth(summary);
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
        if (tab == Tab.TRAINER) {
            View trainer = snapshot.trainer();
            if (trainer != null && trainer.enabled()) trainerLabels = prepareTrainer(trainer);
            milestones = trainer == null || !trainer.enabled() ? List.of() : trainer.milestones().stream()
                .map(this::prepareMilestone).toList();
        }
        if (detail != null) {
            String id = detail.mission().details().id();
            detail = missions.stream().filter(m -> m.details().id().equals(id)).findFirst()
                .map(this::page).orElse(null);
        }
        setScroll(scroll());
    }

    private MilestoneRow prepareMilestone(MilestoneView milestone) {
        List<MilestoneIcon> icons = new ArrayList<>();
        List<OrderedText> tooltip = new ArrayList<>();
        String amount = "";
        if (milestone.cobbleDollars() > 0) {
            amount = Text.translatable(UI + "reward_currency", moneyFormat.format(milestone.cobbleDollars())).getString();
            tooltip.add(Text.literal(amount).formatted(Formatting.GOLD).asOrderedText());
        }
        if (milestone.items() != null) {
            for (var reward : milestone.items()) {
                Identifier id = Identifier.tryParse(reward.item());
                Item item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
                String name = item != null ? item.getName().getString() : reward.item();
                icons.add(new MilestoneIcon(item == null ? ItemStack.EMPTY : item.getDefaultStack(), Integer.toString(reward.count())));
                tooltip.add(Text.literal(reward.count() + " × " + name).asOrderedText());
            }
        }
        String level = translate("trainer_level", milestone.level());
        String label = translate(milestone.pending() ? "payout_pending"
            : milestone.claimed() ? "claimed" : milestone.unlocked() ? "claim" : "locked");
        return new MilestoneRow(milestone, level, trim(label, milestoneButton(0).width() - 4), amount, List.copyOf(icons), List.copyOf(tooltip));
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
            String status = translate(mission.pending() ? "payout_pending" : mission.locked() ? "mission_locked" : mission.claimed() ? "claimed" : mission.ready() ? "claim" : "in_progress");
            status = trim(status, layout.buttonWidth - 6);
            List<OrderedText> tip = content.descriptionTip;
            if (!mission.stages().isEmpty() || mission.pending()) {
                tip = new ArrayList<>(tip);
                if (mission.pending()) tip.add(Text.translatable("message.cobbleverse_challenges.mission_reward_pending")
                    .formatted(Formatting.GOLD).asOrderedText());
                if (!mission.stages().isEmpty()) {
                    var counts = mission.stages().stream().map(ClientChallengeState.Stage::counter).toList();
                    tip.add(Text.translatable(UI + "stage_progress", String.join(" · ", counts))
                        .formatted(Formatting.AQUA).asOrderedText());
                }
            }
            prepared.add(new CardRow(mission, content, List.copyOf(tip), progress, textRenderer.getWidth(progress),
                status, textRenderer.getWidth(status)));
        }
        return List.copyOf(prepared);
    }

    private CardContent prepareCard(Details details) {
        String title = QuestText.title(details);
        boolean history = tab == Tab.HISTORY;
        String caption = history ? historyCaption(details.description()) : "";
        boolean hasCaption = !caption.isEmpty();
        String objective = QuestText.description(details, history);
        if (history && !hasCaption && objective.isEmpty()) objective = details.description();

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
        if (details.optional()) descriptionTip.add(Text.translatable(UI + "optional").asOrderedText());
        if (!history) descriptionTip.add(Text.translatable(UI + "view_details").formatted(Formatting.YELLOW).asOrderedText());
        String difficulty = details.difficulty().toLowerCase(Locale.ROOT);
        String difficultyLabel = Text.translatableWithFallback(UI + "difficulty." + difficulty, details.difficulty()).getString();
        difficultyLabel = trim(difficultyLabel, layout.buttonWidth - 10);
        String dollars = details.dollars() > 0 ? Text.translatable(UI + "reward_currency", moneyFormat.format(details.dollars())).getString() : "";
        dollars = trim(dollars, layout.buttonWidth);
        int dollarsWidth = textRenderer.getWidth(dollars);
        List<ItemStack> icons = new ArrayList<>(2);
        List<OrderedText> awardTip = new ArrayList<>();
        if (details.trainerXp() > 0) {
            awardTip.add(Text.translatable(UI + "xp_reward", moneyFormat.format(details.trainerXp()))
                .formatted(Formatting.AQUA).asOrderedText());
        }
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
                icons.add(new ItemStack(item, reward.count()));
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
        if (description.startsWith("Main" + CYCLE_SEPARATOR)) {
            return translate("main") + CYCLE_SEPARATOR + Text.translatableWithFallback("chapter." + date + ".title", date).getString();
        }
        if (description.startsWith("Atlas" + CYCLE_SEPARATOR)) {
            return translate("legends_codex") + CYCLE_SEPARATOR + date;
        }
        if (!CYCLE_DATE.matcher(date).matches()) return "";
        String key = switch (description.substring(0, split).toLowerCase(Locale.ROOT)) {
            case "daily", "diarias" -> "daily";
            case "weekly", "semanales" -> "weekly";
            default -> null;
        };
        return key == null ? description : translate(key) + CYCLE_SEPARATOR + date;
    }

    private void updateCountdown() {
        if (!hasResetTimer() || layout == null) return;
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
        context.fill(0, 0, width, height, SCRIM);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        if (language != Language.getInstance() || atlasIcons.stale()) prepareLanguage();
        Rect shell = layout.shell;
        stepFill(context, shell.left + 2, shell.top + 3, shell.right + 2, shell.bottom + 3, SHADOW);
        context.fill(shell.left + 5, shell.top + 5, shell.right - 5, shell.bottom - 5, DISPLAY);
        if (!textures.drawFrame(context, shell.left, shell.top, shell.right, shell.bottom)) {
            plate(context, shell.left, shell.top, shell.right, shell.bottom, OUTLINE, CASING);
            context.fill(shell.left + 13, shell.top + 14, shell.right - 13, shell.bottom - 12, DISPLAY);
        }
        if (tab == Tab.MAIN && inLegends) {
            legendsView.render(context, codexArea(), layout.scrollbar, mouseX, mouseY, delta, legendsHost);
            return;
        }
        drawHeader(context);
        drawTabs(context, mouseX, mouseY);
        if (detail != null) drawDetail(context, mouseX, mouseY, delta);
        else if (tab == Tab.TRAINER) drawTrainer(context, mouseX, mouseY, delta);
        else if (tab == Tab.DAILY) drawDaily(context, mouseX, mouseY, delta);
        else if (tab == Tab.WEEKLY) drawWeekly(context, mouseX, mouseY, delta);
        else if (tab == Tab.MAIN && chapterId == null) drawIndex(context, mouseX, mouseY);
        else {
            if (inChapter()) drawChapterBar(context, mouseX, mouseY);
            drawCards(context, mouseX, mouseY);
        }
    }

    private void drawHeader(DrawContext context) {
        Rect header = layout.header;
        plate(context, header.left, header.top, header.right, header.bottom, OUTLINE, HEADER);
        context.fill(header.left + 2, header.bottom - 2, header.right - 2, header.bottom - 1, HEADER_LINE);
        int centerY = (header.top + header.bottom) / 2;
        plate(context, header.left + 5, centerY - 11, header.left + 27, centerY + 11, LENS, OUTLINE);
        if (tab == Tab.MAIN) {
            String badge = inLegends ? LEGENDS_CHAPTER_ID : chapterId == null ? "main" : chapterId;
            textures.drawBadge(context, badge, header.left + 8, centerY - 8);
            drawAtlasHeading(context, header, centerY);
            return;
        }
        textures.drawIcon(context, Icon.JOURNAL, header.left + 8, centerY - 8, true);
        var matrices = context.getMatrices();
        matrices.push();
        matrices.translate(header.left + 33, centerY - 4 * titleScale, 0);
        matrices.scale(titleScale, titleScale, 1);
        context.drawText(textRenderer, journalTitle, 0, 0, WHITE, false);
        matrices.pop();

        if (hasResetTimer()) {
            int right = header.right - 11;
            stepFill(context, right - timerWidth - 5, centerY - 11, right + 5, centerY + 11, OUTLINE);
            context.drawText(textRenderer, resetLabel, right - resetLabelWidth, centerY - 9, DISPLAY_MUTED, false);
            context.drawText(textRenderer, resetTime, right - resetTimeWidth, centerY + 1, AQUA, false);
        } else if (!summary.isEmpty() && summaryWidth <= timerWidth + 6) {
            context.drawText(textRenderer, summary, header.right - summaryWidth - 8, centerY - 4, AQUA, false);
        }
    }

    private void drawTabs(DrawContext context, int mouseX, int mouseY) {
        for (Tab view : TABS) {
            int index = view.ordinal();
            Rect button = layout.tabs[index];
            boolean current = view == tab;
            int fill = current ? TAB_SELECTED : button.contains(mouseX, mouseY) ? TAB_HOVER : TAB_IDLE;
            plate(context, button.left, button.top, button.right, button.bottom, OUTLINE, fill);
            if (tabReady[index]) {
                context.fill(button.right - 5, button.top + 2, button.right - 2, button.top + 5, MILESTONE_GOLD_BACKGROUND);
            }
            if (current) {
                float phase = Math.clamp((System.nanoTime() - tabChangedAt) / 140_000_000f, 0f, 1f);
                int inset = 3 + (int) ((button.width() - 6) * .5f * (1 - phase) * (1 - phase));
                context.fill(button.left + inset, button.bottom - 2, button.right - inset, button.bottom - 1, AQUA);
            }
            int labelWidth = tabLabelWidths[index];
            int iconsWidth = showTabIcons ? ICON_SIZE + ICON_TEXT_GAP : 0;
            int left = button.left + (button.width() - labelWidth - iconsWidth) / 2;
            int centerY = (button.top + button.bottom) / 2;
            if (showTabIcons) {
                if (view == Tab.MAIN) textures.drawBadge(context, "main", left, centerY - ICON_SIZE / 2);
                else textures.drawIcon(context, view.icon, left, centerY - ICON_SIZE / 2, current);
            }
            context.drawText(textRenderer, tabLabels[index], left + iconsWidth, centerY - 4,
                current ? WHITE : DISPLAY_MUTED, false);
        }
    }

    private boolean hasResetTimer() {
        return tab == Tab.DAILY || tab == Tab.WEEKLY;
    }

    private record Chapter(String id, String title, List<Mission> missions, int done, boolean ready, int total) {
        static Chapter of(String id, List<Mission> missions) {
            return new Chapter(id, localize("chapter." + id + ".title", missions.getFirst().details().chapterTitle()),
                missions, (int) missions.stream().filter(Mission::finished).count(), missions.stream().anyMatch(Mission::ready),
                missions.size());
        }
    }

    private Rect codexArea() {
        return new Rect(layout.header.left, layout.header.top, layout.header.right, layout.list.bottom);
    }

    private final LegendsCodexView.Host legendsHost = new LegendsCodexView.Host() {
        @Override public net.minecraft.client.font.TextRenderer font() { return textRenderer; }
        @Override public NumberFormat money() { return moneyFormat; }
        @Override public AtlasIcons icons() { return atlasIcons; }
        @Override public ClientAtlasState atlas() { return snapshot.atlas(); }
        @Override public boolean isSpanish() { return spanishLocale; }
        @Override public void playClick() { ChallengeScreen.this.playClick(); }
        @Override public void drawBookIcon(DrawContext ctx, int x, int y) {
            textures.drawBadge(ctx, "main", x, y);
        }
        @Override public void closeScreen() {
            ChallengeScreen.this.playClick();
            ChallengeScreen.this.close();
        }
        @Override public void closeCodex() {
            inLegends = false;
            legendsView.reset();
            refreshRows();
            ChallengeScreen.this.playClick();
        }
        @Override public void openCampaignMission(String campaignMissionId) {
            if (campaignMissionId == null || campaignMissionId.isBlank()) return;
            Mission found = snapshot.main().stream()
                .filter(m -> m.details().id().equals(campaignMissionId)).findFirst().orElse(null);
            if (found == null) return;
            inLegends = false;
            legendsView.reset();
            specials = found.details().optional();
            chapterId = found.details().chapter();
            refreshRows();
            detail = page(found);
            detailScroll = 0;
        }
    };

    private int columns() { return layout.list.width() >= 360 ? 2 : 1; }
    private boolean inChapter() { return tab == Tab.MAIN && chapterId != null && !inLegends; }

    private int chapterIndex() {
        for (int i = 0; i < chapters.size(); i++) if (chapters.get(i).id.equals(chapterId)) return i;
        return 0;
    }

    private void setChapter(String id) {
        if (LEGENDS_CHAPTER_ID.equals(id)) {
            indexScroll = scroll();
            inLegends = true;
            chapterId = null;
            detail = null;
            legendsView.reset();
            refreshRows();
            playClick();
            return;
        }
        if (id != null) indexScroll = scroll();
        focus = -1;
        chapterId = id;
        thumbDragOffset = -1;
        refreshRows();
        setScroll(id == null ? indexScroll : 0);
        playClick();
    }

    private Rect viewport() {
        Rect r = layout.list;
        int topOffset = 0;
        if (detail != null || tab == Tab.MAIN || tab == Tab.TRAINER || tab == Tab.WEEKLY) {
            topOffset = NAV_HEIGHT;
        } else if (tab == Tab.DAILY) {
            topOffset = dailyPokemonTab ? NAV_HEIGHT : NAV_HEIGHT + 22;
        }
        return new Rect(r.left, r.top + topOffset,
            r.right, r.bottom - (detail != null ? FOOTER_HEIGHT : 0));
    }

    private Rect scrollbar() {
        Rect s = layout.scrollbar, v = viewport();
        return new Rect(s.left, v.top, s.right, v.bottom);
    }

    private QuestPage page(Mission mission) {
        return new QuestPage(textRenderer, layout.list.width(), mission, snapshot, moneyFormat);
    }

    private void closeDetail() {
        detail = null;
        thumbDragOffset = -1;
        setScroll(scroll());
        playClick();
    }

    private Rect backButton() {
        Rect r = layout.list;
        return new Rect(r.left, r.top, r.left + 56, r.top + 19);
    }

    private Rect pinButton() {
        Rect r = layout.list;
        return new Rect(r.left, r.bottom - 20, r.left + r.width()/2 - 2, r.bottom);
    }

    private Rect claimButton() {
        Rect r = layout.list;
        return new Rect(r.left + r.width()/2 + 2, r.bottom - 20, r.right, r.bottom);
    }

    private boolean canPin() { return !detail.mission().locked() && !detail.mission().finished(); }

    private void control(DrawContext c, Rect r, String label, boolean enabled, boolean selected, int x, int y) {
        int fill = selected ? TAB_SELECTED : enabled && r.contains(x,y) ? CLAIM_HOVER : HEADER;
        plate(c, r.left, r.top, r.right, r.bottom, OUTLINE, fill);
        String caption = trim(label, r.width() - 8);
        c.drawText(textRenderer, caption, r.left + (r.width() - textRenderer.getWidth(caption))/2,
            r.top + (r.height()-8)/2, selected ? AQUA : enabled ? WHITE : DISPLAY_MUTED, false);
    }

    private void drawAtlasHeading(DrawContext c, Rect r, int y) {
        int right = r.right - 8 - atlasCountWidth;
        c.drawText(textRenderer, atlasCount, right, y - 4, AQUA, false);
        c.drawText(textRenderer, atlasName, r.left + 33, y - 4, WHITE, false);
        int length = atlasRuleWidth;
        if (length > 12) c.fill(right - length - 5, y, right - 5, y + 1, DISPLAY);
    }

    private record TileText(String title, String state, String count, int countWidth, int color) {}
    private List<TileText> tileText = List.of();

    private void prepareTiles() {
        var labels = new ArrayList<TileText>(chapters.size());
        for (int i = 0; i < chapters.size(); i++) {
            Chapter ch = chapters.get(i);
            boolean isCodex = LEGENDS_CHAPTER_ID.equals(ch.id);
            boolean locked = !isCodex && ch.missions.stream().allMatch(Mission::locked);
            boolean complete = ch.total > 0 && ch.done == ch.total;
            int space = tile(i).width() - 38;
            String stateText;
            if (isCodex) {
                ClientAtlasState atlas = snapshot.atlas();
                stateText = translate("legends_subtitle", atlas.activeQuests(), atlas.totalQuests(),
                    atlas.completedShinyQuests(), atlas.totalShinyQuests());
            } else {
                String state = locked ? "mission_locked" : complete ? "chapter_complete" : ch.ready ? "claim" : "in_progress";
                stateText = translate(state);
            }
            String count = (ch.ready ? "★ " : "") + ch.done + "/" + ch.total;
            String heading = isCodex ? "★ " + ch.title : (i + 1) + ". " + ch.title;
            labels.add(new TileText(trim(heading, space), trim(stateText, space),
                count, textRenderer.getWidth(count), ch.ready || isCodex ? GOLD_INK : complete ? COMPLETE : CARD_MUTED));
        }
        tileText = List.copyOf(labels);
    }

    private Rect sectionSlot(int idx) {
        Rect r = layout.list;
        int w = (r.width() - 6) / 3;
        int left = r.left + idx * (w + 3);
        int right = idx == 2 ? r.right : left + w;
        return new Rect(left, r.top, right, r.top + 19);
    }

    private Rect section(boolean extra) {
        return sectionSlot(extra ? 1 : 0);
    }

    private Rect codexSectionButton() {
        return sectionSlot(2);
    }

    private int chapterRowHeight() {
        int rows = Math.max(1, (chapters.size() + columns() - 1) / columns());
        return Math.clamp((viewport().height() + 3) / rows, 34, 50);
    }

    private Rect tile(int i) {
        Rect v = viewport();
        int cols = columns(), x = v.left + (i%cols)*(v.width()+4)/cols;
        int y = v.top + (i/cols)*chapterRowHeight() - scroll();
        return new Rect(x, y, x+(v.width()+4)/cols-4, y+chapterRowHeight()-3);
    }

    private boolean clickChapter(double x, double y) {
        if (inChapter()) {
            if (!backButton().contains(x,y)) return false;
            setChapter(null);
            return true;
        }
        if (section(false).contains(x,y) || section(true).contains(x,y)) {
            selectSection(section(true).contains(x,y));
        } else if (codexSectionButton().contains(x,y) && ClientAtlasState.catalog() != null) {
            setChapter(LEGENDS_CHAPTER_ID);
        } else if (viewport().contains(x,y)) {
            for (int i=0; i<chapters.size(); i++) {
                if (tile(i).contains(x,y)) { setChapter(chapters.get(i).id); break; }
            }
        }
        return true;
    }

    private void selectSection(boolean extra) {
        focus = -1;
        specials = extra;
        refreshRows();
        setScroll(0);
        playClick();
    }

    private void drawIndex(DrawContext c, int mx, int my) {
        control(c, section(false), storyLabel, true, !specials, mx, my);
        control(c, section(true), specialsLabel, true, specials, mx, my);
        Rect cb = codexSectionButton();
        boolean cbHov = cb.contains(mx, my);
        plate(c, cb.left, cb.top, cb.right, cb.bottom, cbHov ? AQUA : MILESTONE_GOLD, cbHov ? TAB_HOVER : TAB_SELECTED);
        String cbLabel = trim("★ " + translate("legends_codex"), cb.width() - 6);
        c.drawText(textRenderer, cbLabel, cb.left + (cb.width() - textRenderer.getWidth(cbLabel)) / 2, cb.top + 6, AQUA, false);
        Rect v = viewport();
        c.enableScissor(v.left, v.top, v.right, v.bottom);
        if (chapters.isEmpty()) c.drawText(textRenderer, emptyMessage, v.left+6, v.top+6, WHITE, false);
        for (int i=0; i<chapters.size(); i++) {
            Rect r = tile(i);
            if (r.top >= v.bottom || r.bottom <= v.top) continue;
            Chapter ch = chapters.get(i);
            boolean isCodex = LEGENDS_CHAPTER_ID.equals(ch.id);
            boolean locked = !isCodex && !ch.missions.isEmpty() && ch.missions.getFirst().locked() && ch.done == 0;
            int bg = ch.ready ? MILESTONE_GOLD_BACKGROUND : locked ? NEUTRAL : ch.total > 0 && ch.done == ch.total ? COMPLETE_BACKGROUND : CARD;
            plate(c, r.left, r.top, r.right, r.bottom, focus == i ? AQUA : isCodex ? MILESTONE_GOLD : OUTLINE,
                v.contains(mx, my) && r.contains(mx, my) ? CARD_HOVER : bg);
            int middle = (r.top + r.bottom) / 2;
            plate(c, r.left + 5, middle - 11, r.left + 28, middle + 12, isCodex ? MILESTONE_GOLD : CARD_EDGE, HEADER);
            textures.drawBadge(c, locked && r.height() < 42 ? "locked" : ch.id, r.left + 8, middle - 8);
            int start = r.left + 32;
            int end = r.right - 6;
            TileText label = tileText.get(i);
            c.drawText(textRenderer, label.title, start, r.top + 5, CARD_TEXT, false);
            if (r.height() >= 42) {
                c.drawText(textRenderer, label.state, start, r.top + 17, label.color, false);
            }
            int barEnd = end - label.countWidth - 5;
            int y = r.bottom - 14;
            c.drawText(textRenderer, label.count, barEnd + 5, y, label.color, false);
            c.fill(start, y + 2, barEnd, y + 6, TRACK);
            if (ch.done > 0 && ch.total > 0) c.fill(start, y + 2, start + (barEnd - start) * ch.done / ch.total, y + 6, COMPLETE);
        }
        c.disableScissor();
        drawScrollbar(c);
    }

    private void navigation(DrawContext c, String title, int mx, int my) {
        Rect b = backButton();
        control(c,b,backLabel,true,false,mx,my);
        c.drawText(textRenderer,trim(title,layout.list.right-b.right-7),b.right+6,b.top+6,WHITE,false);
    }

    private void drawChapterBar(DrawContext c,int x,int y) {
        navigation(c,chapters.get(chapterIndex()).title,x,y);
    }

    private Rect dailySubtabButton(boolean pokemonTab) {
        Rect r = layout.list;
        int w = (r.width() - 3) / 2;
        int left = pokemonTab ? r.left + w + 3 : r.left;
        int right = pokemonTab ? r.right : r.left + w;
        return new Rect(left, r.top, right, r.top + 19);
    }

    private void selectDailySubtab(boolean pokemonTab) {
        if (dailyPokemonTab == pokemonTab) return;
        dailyPokemonTab = pokemonTab;
        focus = -1;
        thumbDragOffset = -1;
        setScroll(scroll());
        playClick();
    }

    private void drawDaily(DrawContext context, int mouseX, int mouseY, float delta) {
        Rect missionsBtn = dailySubtabButton(false);
        Rect potdBtn = dailySubtabButton(true);
        control(context, missionsBtn, dailyMissionsLabel, true, !dailyPokemonTab, mouseX, mouseY);
        control(context, potdBtn, dailyPokemonLabel, true, dailyPokemonTab, mouseX, mouseY);
        if (dailyPokemonTab && (snapshot.daily().stream().anyMatch(Mission::ready)
            || (snapshot.dailyChest() != null && (snapshot.dailyChest().available() || snapshot.dailyChest().pending())))) {
            context.fill(missionsBtn.right - 5, missionsBtn.top + 2, missionsBtn.right - 2, missionsBtn.top + 5, MILESTONE_GOLD_BACKGROUND);
        }
        if (dailyPokemonTab) {
            PokemonOfTheDayView.render(context, textRenderer, textures, atlasIcons, moneyFormat,
                snapshot.dailyPokemon(), viewport(), scroll(), delta);
            drawScrollbar(context);
        } else {
            drawDailyChestBar(context, mouseX, mouseY);
            drawCards(context, mouseX, mouseY);
            if (thumbDragOffset < 0 && dailyChestBar().contains(mouseX, mouseY)) {
                drawDailyChestTooltip(context, mouseX, mouseY);
            }
        }
    }

    private Rect dailyChestBar() {
        Rect r = layout.list;
        return new Rect(r.left, r.top + NAV_HEIGHT, r.right, r.top + NAV_HEIGHT + 20);
    }

    private Rect dailyChestButton() {
        Rect bar = dailyChestBar();
        int btnW = Math.min(108, Math.max(84, bar.width() / 4));
        return new Rect(bar.right - 4 - btnW, bar.top + 3, bar.right - 4, bar.bottom - 3);
    }

    private DailyChest.View effectiveDailyChest() {
        DailyChest.View chest = snapshot.dailyChest();
        if (chest != null) return chest;
        int total = snapshot.daily().size();
        int required = Math.min(5, total);
        int claimed = (int) snapshot.daily().stream().filter(Mission::claimed).count();
        return new DailyChest.View(snapshot.dailyCycle(), DailyChest.Status.LOCKED.key, claimed, required, total, 0, java.util.Map.of());
    }

    private void drawDailyChestBar(DrawContext ctx, int mouseX, int mouseY) {
        Rect bar = dailyChestBar();
        Rect btn = dailyChestButton();
        DailyChest.View chest = effectiveDailyChest();
        boolean available = chest.available();
        boolean pending = chest.pending();
        boolean opened = chest.opened();
        int border = available || pending ? MILESTONE_GOLD : opened ? COMPLETE : OUTLINE;
        plate(ctx, bar.left, bar.top, bar.right, bar.bottom, border, HEADER);
        ctx.drawItemWithoutEntity(DAILY_CHEST_ICON, bar.left + 4, bar.top + 2);

        String title = translate("daily_chest_title");
        String statusDetail;
        int detailColor;
        int required = chest.effectiveRequired();
        int progressClaimed = chest.cappedClaimed();
        if (available) {
            statusDetail = translate("daily_chest_ready_tag");
            detailColor = MILESTONE_GOLD_BACKGROUND;
        } else if (pending) {
            String prize = formatChestReward(chest);
            statusDetail = prize.isEmpty() ? translate("daily_chest_pending_tag")
                : translate("daily_chest_pending_tag") + " · " + prize;
            detailColor = MILESTONE_GOLD_BACKGROUND;
        } else if (opened) {
            String prize = formatChestReward(chest);
            statusDetail = prize.isEmpty() ? translate("daily_chest_opened") : prize;
            detailColor = COMPLETE_BACKGROUND;
        } else {
            String needKey = required == 1 ? "daily_chest_need_one_tag" : "daily_chest_need_tag";
            statusDetail = Text.translatable(UI + needKey, required).getString();
            detailColor = DISPLAY_MUTED;
        }

        int textLeft = bar.left + 24;
        int maxTextWidth = Math.max(20, btn.left - 6 - textLeft);
        int titleColor = available || pending ? AQUA : WHITE;
        int titleW = textRenderer.getWidth(title);
        String sep = " · ";
        int sepW = textRenderer.getWidth(sep);
        if (titleW + sepW + 18 <= maxTextWidth) {
            ctx.drawText(textRenderer, title, textLeft, bar.top + 6, titleColor, false);
            ctx.drawText(textRenderer, sep, textLeft + titleW, bar.top + 6, DISPLAY_MUTED, false);
            String trimmedDetail = trim(statusDetail, maxTextWidth - titleW - sepW);
            ctx.drawText(textRenderer, trimmedDetail, textLeft + titleW + sepW, bar.top + 6, detailColor, false);
        } else {
            ctx.drawText(textRenderer, trim(title, maxTextWidth), textLeft, bar.top + 6, titleColor, false);
        }

        boolean hovered = btn.contains(mouseX, mouseY);
        String btnText;
        int btnFill;
        int btnInk;
        if (available) {
            btnText = translate("daily_chest_open");
            btnFill = hovered ? CLAIM_HOVER : CLAIM_BUTTON;
            btnInk = WHITE;
            plate(ctx, btn.left, btn.top, btn.right, btn.bottom, MILESTONE_GOLD, btnFill);
        } else if (pending) {
            btnText = translate("daily_chest_retry");
            btnFill = hovered ? CLAIM_HOVER : MILESTONE_GOLD_BACKGROUND;
            btnInk = hovered ? WHITE : GOLD_INK;
            plate(ctx, btn.left, btn.top, btn.right, btn.bottom, MILESTONE_GOLD, btnFill);
        } else if (opened) {
            btnText = translate("daily_chest_opened");
            btnFill = COMPLETE_BACKGROUND;
            btnInk = COMPLETE;
            stepFill(ctx, btn.left, btn.top, btn.right, btn.bottom, btnFill);
        } else {
            btnText = Text.translatable(UI + "daily_chest_locked_progress", progressClaimed, required).getString();
            btnFill = INACTIVE;
            btnInk = CARD_MUTED;
            stepFill(ctx, btn.left, btn.top, btn.right, btn.bottom, btnFill);
        }
        String caption = trim(btnText, btn.width() - 6);
        ctx.drawText(textRenderer, caption, btn.left + (btn.width() - textRenderer.getWidth(caption)) / 2,
            btn.top + 3, btnInk, false);
    }

    private void drawDailyChestTooltip(DrawContext ctx, int mouseX, int mouseY) {
        DailyChest.View chest = effectiveDailyChest();
        String body;
        if (chest.available()) {
            body = translate("daily_chest_tip_available");
        } else if (chest.pending()) {
            body = translate("daily_chest_tip_pending");
        } else if (chest.opened()) {
            body = translate("daily_chest_tip_opened");
        } else {
            int req = chest.effectiveRequired();
            body = Text.translatable(UI + "daily_chest_tip_locked", req, chest.cappedClaimed(), req).getString();
        }
        int tipW = Math.min(240, Math.max(80, width - 30));
        List<OrderedText> lines = new ArrayList<>();
        lines.addAll(textRenderer.wrapLines(Text.literal(translate("daily_chest_title")).formatted(Formatting.AQUA, Formatting.BOLD), tipW));
        lines.addAll(textRenderer.wrapLines(Text.literal(body), tipW));
        String prize = formatChestReward(chest);
        if ((chest.opened() || chest.pending()) && !prize.isEmpty()) {
            lines.addAll(textRenderer.wrapLines(Text.literal(prize).formatted(Formatting.GOLD), tipW));
        }
        ctx.drawOrderedTooltip(textRenderer, lines, mouseX, mouseY);
    }

    private String formatChestReward(DailyChest.View chest) {
        if (chest == null) return "";
        List<String> parts = new ArrayList<>();
        if (chest.rewardDollars() > 0) {
            parts.add(Text.translatable(UI + "reward_currency", moneyFormat.format(chest.rewardDollars())).getString());
        }
        if (chest.rewardItems() != null) {
            for (var entry : chest.rewardItems().entrySet()) {
                if (entry.getValue() == null || entry.getValue() <= 0) continue;
                Identifier id = Identifier.tryParse(entry.getKey());
                Item item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
                String name = item != null ? item.getName().getString() : entry.getKey();
                parts.add(entry.getValue() + " × " + name);
            }
        }
        return String.join(" + ", parts);
    }

    private void drawDetail(DrawContext c, int x, int y, float delta) {
        Mission m = detail.mission();
        navigation(c, QuestText.title(m.details()), x,y);
        Rect v = viewport();
        plate(c,v.left,v.top,v.right,v.bottom,OUTLINE,CARD);
        c.enableScissor(v.left+1,v.top+1,v.right-1,v.bottom-1);
        detail.draw(c,v.left,v.top,v.bottom,scroll());
        c.disableScissor();
        drawScrollbar(c);
        control(c,pinButton(),translate(QuestHud.pinned(m) ? "unpin" : "pin"),canPin(),QuestHud.pinned(m),x,y);
        String status = m.pending() ? "payout_pending" : m.locked() ? "mission_locked" : m.claimed() ? "claimed" : m.ready() ? "claim" : "in_progress";
        control(c,claimButton(),translate(status),m.ready(),m.ready(),x,y);
    }

    private Rect weeklySubtabButton(WeeklySubtab sub) {
        Rect r = layout.list;
        int w = (r.width() - 6) / 3;
        int idx = sub.ordinal();
        int left = r.left + idx * (w + 3);
        int right = idx == 2 ? r.right : left + w;
        return new Rect(left, r.top, right, r.top + 19);
    }

    private void selectWeeklySubtab(WeeklySubtab sub) {
        if (weeklySubtab == sub) return;
        weeklySubtab = sub;
        focus = -1;
        thumbDragOffset = -1;
        setScroll(scroll());
        playClick();
    }

    private void drawWeekly(DrawContext context, int mouseX, int mouseY, float delta) {
        Rect missionsBtn = weeklySubtabButton(WeeklySubtab.MISSIONS);
        Rect challengesBtn = weeklySubtabButton(WeeklySubtab.CHALLENGES);
        Rect circuitBtn = weeklySubtabButton(WeeklySubtab.CIRCUIT);
        control(context, missionsBtn, weeklyMissionsLabel, true, weeklySubtab == WeeklySubtab.MISSIONS, mouseX, mouseY);
        control(context, challengesBtn, weeklyChallengesLabel, true, weeklySubtab == WeeklySubtab.CHALLENGES, mouseX, mouseY);
        control(context, circuitBtn, weeklyCircuitLabel, true, weeklySubtab == WeeklySubtab.CIRCUIT, mouseX, mouseY);
        if (weeklySubtab != WeeklySubtab.MISSIONS && snapshot.weekly().stream().anyMatch(Mission::ready)) {
            context.fill(missionsBtn.right - 5, missionsBtn.top + 2, missionsBtn.right - 2, missionsBtn.top + 5, MILESTONE_GOLD_BACKGROUND);
        }
        if (weeklySubtab != WeeklySubtab.CHALLENGES && snapshot.voluntary() != null && snapshot.voluntary().hasClaimable()) {
            context.fill(challengesBtn.right - 5, challengesBtn.top + 2, challengesBtn.right - 2, challengesBtn.top + 5, MILESTONE_GOLD_BACKGROUND);
        }
        if (weeklySubtab != WeeklySubtab.CIRCUIT && snapshot.circuit() != null && snapshot.circuit().enabled()
            && !snapshot.circuit().weekWon() && snapshot.circuit().completedLines() != null
            && !snapshot.circuit().completedLines().isEmpty()
            && (snapshot.circuit().activeFinale() == null || snapshot.circuit().activeFinale().isEmpty())) {
            context.fill(circuitBtn.right - 5, circuitBtn.top + 2, circuitBtn.right - 2, circuitBtn.top + 5, MILESTONE_GOLD_BACKGROUND);
        }
        if (weeklySubtab == WeeklySubtab.CHALLENGES) {
            voluntaryView.render(context, textRenderer, textures, moneyFormat, snapshot.voluntary(), viewport(), scroll(), mouseX, mouseY);
            drawScrollbar(context);
        } else if (weeklySubtab == WeeklySubtab.CIRCUIT) {
            circuitView.render(context, textRenderer, textures, atlasIcons, snapshot.circuit(), viewport(), scroll(), mouseX, mouseY, delta);
            drawScrollbar(context);
        } else {
            drawCards(context, mouseX, mouseY);
        }
    }

    private Rect trainerSubtabButton(boolean journal) {
        Rect r = layout.list;
        int w = (r.width() - 3) / 2;
        int left = journal ? r.left + w + 3 : r.left;
        int right = journal ? r.right : r.left + w;
        return new Rect(left, r.top, right, r.top + 19);
    }

    private void selectTrainerSubtab(boolean journal) {
        if (trainerJournal == journal) return;
        trainerJournal = journal;
        thumbDragOffset = -1;
        setScroll(scroll());
        playClick();
    }

    private void drawTrainer(DrawContext context, int mouseX, int mouseY, float delta) {
        Rect progBtn = trainerSubtabButton(false);
        Rect journalBtn = trainerSubtabButton(true);
        control(context, progBtn, trainerProgressionLabel, true, !trainerJournal, mouseX, mouseY);
        control(context, journalBtn, trainerJournalLabel, true, trainerJournal, mouseX, mouseY);
        if (tabReady[Tab.TRAINER.ordinal()] && trainerJournal) {
            context.fill(progBtn.right - 5, progBtn.top + 2, progBtn.right - 2, progBtn.top + 5, MILESTONE_GOLD_BACKGROUND);
        }
        Rect view = viewport();
        if (view.width() <= 0 || view.height() <= 0) return;
        if (trainerJournal) {
            TrainerJournalView.render(context, textRenderer, textures, atlasIcons, moneyFormat,
                snapshot.journal(), snapshot.circuit(), view, scroll(), mouseX, mouseY, delta);
            drawScrollbar(context);
            return;
        }
        int y = view.top - scroll();
        View trainer = snapshot.trainer();
        if (trainer == null || !trainer.enabled()) {
            plate(context, view.left, view.top, view.right, Math.min(view.bottom, view.top + 24), OUTLINE, HEADER);
            String message = translate(trainer == null ? "trainer_loading" : "trainer_disabled");
            context.drawText(textRenderer, trim(message, view.width() - 14), view.left + 7, view.top + 8, DISPLAY_MUTED, false);
            return;
        }
        context.enableScissor(view.left, view.top, view.right, view.bottom);
        drawTrainerStats(context, trainer, y);
        List<OrderedText> tooltip = List.of();
        for (int index = 0; index < milestones.size(); index++) {
            int rowY = y + TRAINER_STATS_HEIGHT + index * milestoneRowHeight();
            if (rowY + milestoneRowHeight() <= view.top || rowY >= view.bottom) continue;
            MilestoneRow row = milestones.get(index);
            drawMilestone(context, row, rowY, view.contains(mouseX, mouseY)
                && milestoneButton(rowY).contains(mouseX, mouseY));
            if (view.contains(mouseX, mouseY) && !milestoneButton(rowY).contains(mouseX, mouseY)
                && mouseY >= rowY && mouseY < rowY + milestoneRowHeight() - 3) {
                tooltip = row.tooltip;
            }
        }
        context.disableScissor();
        drawScrollbar(context);
        if (!tooltip.isEmpty() && thumbDragOffset < 0) context.drawOrderedTooltip(textRenderer, tooltip, mouseX, mouseY);
    }

    private TrainerLabels prepareTrainer(View trainer) {
        int space = layout.list.width() - 16;
        int labelWidth = space - 52;
        String level = Text.translatable(UI + "trainer_level", trainer.level()).getString();
        String rank = Text.translatableWithFallback(UI + "rank." + trainer.rank(), trainer.rank()).getString();
        String xp = trainer.needed() > 0 ? Text.translatable(UI + "xp_bar",
            moneyFormat.format(trainer.earned()), moneyFormat.format(trainer.needed())).getString() : translate("max_level");
        String streakKey = trainer.streak() == 1 ? "streaks_one" : "streaks";
        String streak = Text.translatable(UI + streakKey, trainer.streak(), trainer.bestStreak()).getString();
        String completed = Text.translatable(UI + "trainer_totals", trainer.missions(), moneyFormat.format(trainer.totalXp())).getString();
        String boards = Text.translatable(UI + "trainer_boards", trainer.dailyBoards(), trainer.weeklyBoards()).getString();
        String bonuses = Text.translatable(UI + "trainer_bonuses", trainer.dailyBonusXp(), trainer.weeklyBonusXp()).getString();
        return new TrainerLabels(trim(rank, labelWidth), trim(level, 50), trim(xp, space),
            trim(streak, space), trim(completed, space), trim(boards, space), trim(bonuses, space),
            trim(translate("milestones"), space));
    }

    private void drawTrainerStats(DrawContext context, View trainer, int y) {
        Rect view = layout.list;
        int left = view.left + 8;
        int right = view.right - 8;
        int space = Math.max(0, right - left);
        TrainerLabels labels = trainerLabels;
        plate(context, view.left, y, view.right, y + 87, OUTLINE, HEADER);
        context.drawText(textRenderer, labels.rank, left, y + 7, AQUA, false);
        context.drawText(textRenderer, labels.level, right - textRenderer.getWidth(labels.level), y + 7, WHITE, false);
        context.drawText(textRenderer, labels.xp, left, y + 19, WHITE, false);
        int fill = trainer.needed() > 0 ? (int) (space * Math.min(trainer.earned(), trainer.needed()) / trainer.needed()) : space;
        context.fill(left, y + 31, right, y + 36, OUTLINE);
        if (fill > 0) context.fill(left, y + 31, left + fill, y + 36, AQUA);
        context.drawText(textRenderer, labels.streak, left, y + 41, WHITE, false);
        context.drawText(textRenderer, labels.totals, left, y + 52, DISPLAY_MUTED, false);
        context.drawText(textRenderer, labels.boards, left, y + 63, DISPLAY_MUTED, false);
        context.drawText(textRenderer, labels.bonuses, left, y + 74, DISPLAY_MUTED, false);
        context.drawText(textRenderer, labels.milestones, left, y + 89, WHITE, false);
    }

    private void drawMilestone(DrawContext context, MilestoneRow row, int y, boolean hovered) {
        Rect view = layout.list;
        Rect button = milestoneButton(y);
        MilestoneView reward = row.milestone;
        boolean gold = reward.level() == 30;
        plate(context, view.left, y, view.right, y + milestoneRowHeight() - 3, gold ? MILESTONE_GOLD : OUTLINE,
            gold ? MILESTONE_GOLD_BACKGROUND : CARD);
        if (gold) context.fill(view.left + 2, y + 4, view.left + 4, y + milestoneRowHeight() - 7, MILESTONE_GOLD);
        int labelLeft = view.left + 8;
        String level = row.level;
        context.drawText(textRenderer, trim(level, button.left - labelLeft - 4), labelLeft, y + 8,
            gold ? GOLD_INK : CARD_TEXT, false);
        if (!row.currency.isEmpty()) {
            context.drawItemWithoutEntity(MILESTONE_CURRENCY_ICON, labelLeft, y + 18);
            context.drawText(textRenderer, row.currency, labelLeft + 19, y + 22, CARD_TEXT, false);
        }
        int columns = milestoneColumns();
        for (int index = 0; index < row.icons.size(); index++) {
            MilestoneIcon icon = row.icons.get(index);
            int x = labelLeft + index % columns * MILESTONE_ITEM_WIDTH;
            int iconY = y + 35 + index / columns * MILESTONE_ITEM_HEIGHT;
            context.drawItemWithoutEntity(icon.stack, x, iconY);
            context.drawText(textRenderer, icon.count, x + 17, iconY + 4, CARD_TEXT, false);
        }
        boolean available = reward.unlocked() && !reward.claimed();
        String label = row.label;
        int fill = reward.pending() ? MILESTONE_GOLD_BACKGROUND
            : reward.claimed() ? COMPLETE_BACKGROUND : available ? (hovered ? CLAIM_HOVER : CLAIM_BUTTON) : TRACK;
        stepFill(context, button.left, button.top, button.right, button.bottom, fill);
        context.drawText(textRenderer, label, button.left + (button.width() - textRenderer.getWidth(label)) / 2,
            button.top + 4, available ? WHITE : CARD_TEXT, false);
    }

    private int milestoneColumns() {
        return Math.max(1, Math.min(4, (layout.list.width() - 16) / MILESTONE_ITEM_WIDTH));
    }

    private int milestoneRowHeight() {
        int columns = milestoneColumns();
        return 38 + (4 + columns - 1) / columns * MILESTONE_ITEM_HEIGHT;
    }

    private Rect milestoneButton(int y) {
        int right = layout.list.right - 7;
        return new Rect(right - Math.min(72, Math.max(41, layout.list.width() / 4)), y + 7, right, y + 22);
    }

    private void drawCards(DrawContext context, int mouseX, int mouseY) {
        Rect viewport = viewport();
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
            drawCard(context, row, y, index == focus, hovered, mouseX, mouseY);
            if (hovered && mouseY < y + BUTTON_TOP) {
                tooltip = mouseX >= layout.buttonLeft() && mouseY >= y + 14
                    ? row.content.awardTip : row.tooltip;
            }
        }
        context.disableScissor();
        drawScrollbar(context);
        if (!tooltip.isEmpty() && thumbDragOffset < 0) {
            context.drawOrderedTooltip(textRenderer, tooltip, mouseX, mouseY);
        }
    }

    private void drawCard(DrawContext context, CardRow row, int y, boolean selected, boolean hovered, int mouseX, int mouseY) {
        Rect list = layout.list;
        CardContent text = row.content;
        Tier tier = text.tier;
        int surface = row.mission.locked() ? NEUTRAL : row.mission.ready() ? MILESTONE_GOLD_BACKGROUND : CARD;
        plate(context, list.left, y, list.right, y + CARD_HEIGHT, selected ? AQUA : OUTLINE, hovered ? CARD_HOVER : surface);
        context.fill(list.left + 4, y + 1, list.right - 3, y + 2, HIGHLIGHT);
        context.fill(list.left + 1, y + 4, list.left + 3, y + CARD_HEIGHT - 4, tier.accent);
        plate(context, list.left + 7, y + 8, list.left + 29, y + 30, CARD_EDGE, HEADER);
        String badge = row.mission.locked() ? "locked" : row.mission.finished() ? "finished"
            : QuestHud.pinned(row.mission) ? "pin" : null;
        if (badge == null || tab == Tab.HISTORY) {
            if (!atlasIcons.draw(context, row.mission.details().id(), list.left + 10, y + 11)) {
                textures.drawIcon(context, text.icon, list.left + 10, y + 11, true);
            }
        } else {
            textures.drawBadge(context, badge, list.left + 10, y + 11);
        }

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
            ItemStack stack = text.awardIcons.get(index);
            int iconX = iconsLeft + index * 17;
            context.drawItemWithoutEntity(stack, iconX, y + 17);
            if (stack.getCount() > 1) context.drawItemInSlot(textRenderer, stack, iconX, y + 17);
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
            int segments = row.mission.stages().size();
            for (int i = 1; i < segments; i++) {
                int x = barLeft + (barRight - barLeft) * i / segments;
                context.fill(x, y + 39, x + 1, y + 45, CARD);
            }
        }
        context.drawText(textRenderer, row.progress, progressLeft, y + 38, CARD_TEXT, false);
        boolean ready = row.mission.ready() && tab != Tab.HISTORY;
        boolean buttonHover = hovered && overClaim(y, mouseX, mouseY);
        int button = ready ? (buttonHover ? CLAIM_HOVER : CLAIM_BUTTON) : claimed ? COMPLETE_BACKGROUND : INACTIVE;
        if (row.mission.pending()) button = MILESTONE_GOLD_BACKGROUND;
        int label = row.mission.pending() ? GOLD_INK : ready ? WHITE : claimed ? COMPLETE : CARD_MUTED;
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
        Rect track = scrollbar();
        if (maxScroll() == 0) return;
        int top = thumbTop();
        context.fill(track.left, track.top, track.right, track.bottom, OUTLINE);
        context.fill(track.left, top, track.right, top + thumbHeight(), thumbDragOffset >= 0 ? WHITE : AQUA);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        focus = -1;
        if (tab == Tab.MAIN && inLegends) {
            if (legendsView.mouseClicked(mouseX, mouseY, button, codexArea(), legendsHost)) return true;
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (Tab view : TABS) {
                if (layout.tabs[view.ordinal()].contains(mouseX, mouseY)) {
                    switchTab(view);
                    return true;
                }
            }
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && (detail != null || inChapter())) {
            if (detail != null) closeDetail();
            else setChapter(null);
            return true;
        }
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        if (maxScroll() > 0 && scrollbar().contains(mouseX, mouseY)) {
            int top = thumbTop();
            thumbDragOffset = mouseY >= top && mouseY < top + thumbHeight() ? (int) mouseY - top : thumbHeight() / 2;
            dragScrollbar(mouseY);
            return true;
        }
        if (detail != null) {
            if (backButton().contains(mouseX, mouseY)) closeDetail();
            else if (pinButton().contains(mouseX, mouseY) && canPin()) {
                QuestHud.toggle(tab.key, detail.mission());
                playClick();
            } else if (claimButton().contains(mouseX, mouseY) && detail.mission().ready()) {
                ClientChallengeState.requestClaim(detail.mission().details().id(), tab.key);
                playClick();
            }
            return true;
        }
        if (tab == Tab.MAIN && clickChapter(mouseX, mouseY)) return true;
        if (tab == Tab.DAILY) {
            if (dailySubtabButton(false).contains(mouseX, mouseY)) {
                selectDailySubtab(false);
                return true;
            }
            if (dailySubtabButton(true).contains(mouseX, mouseY)) {
                selectDailySubtab(true);
                return true;
            }
            if (dailyPokemonTab) {
                return true;
            }
            if (dailyChestBar().contains(mouseX, mouseY)) {
                DailyChest.View chest = snapshot.dailyChest();
                if (dailyChestButton().contains(mouseX, mouseY) && chest != null && (chest.available() || chest.pending())) {
                    ClientChallengeState.requestDailyChestOpen();
                    playClick();
                }
                return true;
            }
        }
        if (tab == Tab.WEEKLY) {
            for (WeeklySubtab sub : WeeklySubtab.values()) {
                if (weeklySubtabButton(sub).contains(mouseX, mouseY)) {
                    selectWeeklySubtab(sub);
                    return true;
                }
            }
            if (weeklySubtab == WeeklySubtab.CHALLENGES) {
                if (voluntaryView.mouseClicked(mouseX, mouseY, textRenderer, snapshot.voluntary(), viewport(), scroll())) {
                    playClick();
                    return true;
                }
                return true;
            }
            if (weeklySubtab == WeeklySubtab.CIRCUIT) {
                if (circuitView.mouseClicked(mouseX, mouseY, textRenderer, snapshot.circuit(), viewport(), scroll())) {
                    playClick();
                    return true;
                }
                return true;
            }
        }
        if (tab == Tab.TRAINER) {
            if (trainerSubtabButton(false).contains(mouseX, mouseY)) {
                selectTrainerSubtab(false);
                return true;
            }
            if (trainerSubtabButton(true).contains(mouseX, mouseY)) {
                selectTrainerSubtab(true);
                return true;
            }
            if (trainerJournal && viewport().contains(mouseX, mouseY)) {
                if (TrainerJournalView.mouseClicked(mouseX, mouseY, textRenderer, snapshot.journal(), snapshot.circuit(), viewport(), scroll())) {
                    playClick();
                    return true;
                }
            }
            if (!trainerJournal && viewport().contains(mouseX, mouseY)) {
                Rect view = viewport();
                int offset = (int) mouseY - view.top + scroll() - TRAINER_STATS_HEIGHT;
                int index = offset / milestoneRowHeight();
                if (offset >= 0 && index < milestones.size()) {
                    MilestoneView reward = milestones.get(index).milestone;
                    int y = view.top - scroll() + TRAINER_STATS_HEIGHT + index * milestoneRowHeight();
                    if (reward.unlocked() && !reward.claimed() && milestoneButton(y).contains(mouseX, mouseY)) {
                        ClientChallengeState.requestMilestone(reward.level());
                        playClick();
                        return true;
                    }
                }
            }
        }
        if ((hasResetTimer() || inChapter()) && viewport().contains(mouseX, mouseY)) {
            int index = ((int) mouseY - viewport().top + scroll()) / ROW_HEIGHT;
            if (index < rows.size() && mouseY < cardTop(index) + CARD_HEIGHT) {
                Mission mission = rows.get(index).mission;
                if (mission.ready() && overClaim(cardTop(index), mouseX, mouseY)) {
                    ClientChallengeState.requestClaim(mission.details().id(), tab.key);
                } else {
                    detail = page(mission);
                    detailScroll = 0;
                    thumbDragOffset = -1;
                }
                playClick();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (tab == Tab.MAIN && inLegends && legendsView.mouseDragged(mouseX, mouseY, button, codexArea(), legendsHost)) {
            return true;
        }
        if (thumbDragOffset >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragScrollbar(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (tab == Tab.MAIN && inLegends && legendsView.mouseReleased(mouseX, mouseY, button, codexArea(), legendsHost)) {
            return true;
        }
        if (thumbDragOffset >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            thumbDragOffset = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (tab == Tab.MAIN && inLegends && (verticalAmount != 0 || horizontalAmount != 0)
            && codexArea().contains(mouseX, mouseY)) {
            return legendsView.mouseScrolled(mouseX, mouseY, verticalAmount, hasShiftDown(), codexArea(), legendsHost);
        }
        if (verticalAmount != 0 && (layout.list.contains(mouseX, mouseY) || scrollbar().contains(mouseX, mouseY))) {
            focus = -1;
            setScroll(scroll() - (int) Math.round(verticalAmount * 29));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (tab == Tab.MAIN && inLegends && legendsView.charTyped(chr, legendsHost)) {
            return true;
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (tab == Tab.MAIN && inLegends) {
            Rect ca = codexArea();
            if (legendsView.keyPressed(keyCode, ca, legendsHost)) return true;
            if (legendsView.isSearchFocused()) return true;
            switch (keyCode) {
                case GLFW.GLFW_KEY_UP -> { legendsView.setScroll(legendsView.scroll() - 46, ca, legendsHost); return true; }
                case GLFW.GLFW_KEY_DOWN -> { legendsView.setScroll(legendsView.scroll() + 46, ca, legendsHost); return true; }
                case GLFW.GLFW_KEY_PAGE_UP -> { legendsView.setScroll(legendsView.scroll() - ca.height(), ca, legendsHost); return true; }
                case GLFW.GLFW_KEY_PAGE_DOWN -> { legendsView.setScroll(legendsView.scroll() + ca.height(), ca, legendsHost); return true; }
                case GLFW.GLFW_KEY_HOME -> { legendsView.setScroll(0, ca, legendsHost); return true; }
                case GLFW.GLFW_KEY_END -> { legendsView.setScroll(legendsView.maxScroll(ca, legendsHost), ca, legendsHost); return true; }
                default -> {}
            }
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (detail != null) closeDetail();
            else if (inChapter()) setChapter(null);
            else return super.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_5) {
            switchTab(TABS[keyCode - GLFW.GLFW_KEY_1]);
            return true;
        }
        boolean index = tab == Tab.MAIN && !inChapter();
        if (index && keyCode == GLFW.GLFW_KEY_SPACE) {
            selectSection(!specials);
            return true;
        }
        if (detail == null && tab == Tab.DAILY && keyCode == GLFW.GLFW_KEY_SPACE) {
            selectDailySubtab(!dailyPokemonTab);
            return true;
        }
        if (detail == null && tab == Tab.WEEKLY && keyCode == GLFW.GLFW_KEY_SPACE) {
            WeeklySubtab[] vals = WeeklySubtab.values();
            selectWeeklySubtab(vals[(weeklySubtab.ordinal() + 1) % vals.length]);
            return true;
        }
        if (detail == null && tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CIRCUIT && keyCode == GLFW.GLFW_KEY_P) {
            circuitView.togglePinCurrentLine(snapshot.circuit());
            playClick();
            return true;
        }
        if (detail == null && tab == Tab.TRAINER && keyCode == GLFW.GLFW_KEY_SPACE) {
            selectTrainerSubtab(!trainerJournal);
            return true;
        }
        int size = index ? chapters.size() : rows.size();
        if (detail == null && keyCode == GLFW.GLFW_KEY_TAB && size > 0 && tab != Tab.HISTORY) {
            focus = focus < 0 ? (hasShiftDown() ? size - 1 : 0)
                : Math.floorMod(focus + (hasShiftDown() ? -1 : 1), size);
            int top = index ? tile(focus).top : cardTop(focus);
            int bottom = index ? tile(focus).bottom : top + CARD_HEIGHT;
            Rect v = viewport();
            setScroll(scroll() + (top < v.top ? top - v.top : Math.max(0, bottom - v.bottom)));
            return true;
        }
        if (detail == null && focus >= 0 && focus < size && keyCode == GLFW.GLFW_KEY_ENTER) {
            if (index) setChapter(chapters.get(focus).id);
            else {
                detail = page(rows.get(focus).mission);
                detailScroll = 0;
                playClick();
            }
            return true;
        }
        if (detail != null && keyCode == GLFW.GLFW_KEY_P && canPin()) {
            QuestHud.toggle(tab.key, detail.mission());
            playClick();
            return true;
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> switchTab(TABS[(tab.ordinal() + TABS.length - 1) % TABS.length]);
            case GLFW.GLFW_KEY_RIGHT -> switchTab(TABS[(tab.ordinal() + 1) % TABS.length]);
            case GLFW.GLFW_KEY_UP -> setScroll(scroll() - ROW_HEIGHT);
            case GLFW.GLFW_KEY_DOWN -> setScroll(scroll() + ROW_HEIGHT);
            case GLFW.GLFW_KEY_PAGE_UP -> setScroll(scroll() - viewport().height());
            case GLFW.GLFW_KEY_PAGE_DOWN -> setScroll(scroll() + viewport().height());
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
        return viewport().top + index * ROW_HEIGHT - scroll();
    }

    private int scroll() {
        if (detail != null) return detailScroll;
        if (tab == Tab.DAILY && dailyPokemonTab) return dailyPokemonScroll;
        if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CHALLENGES) return weeklyChallengesScroll;
        if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CIRCUIT) return weeklyCircuitScroll;
        if (tab == Tab.TRAINER && trainerJournal) return trainerJournalScroll;
        return scrollPositions[tab.ordinal()];
    }

    private void setScroll(int scroll) {
        int offset = Math.min(maxScroll(), Math.max(0, scroll));
        if (detail != null) detailScroll = offset;
        else if (tab == Tab.DAILY && dailyPokemonTab) dailyPokemonScroll = offset;
        else if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CHALLENGES) weeklyChallengesScroll = offset;
        else if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CIRCUIT) weeklyCircuitScroll = offset;
        else if (tab == Tab.TRAINER && trainerJournal) trainerJournalScroll = offset;
        else scrollPositions[tab.ordinal()] = offset;
    }

    private int maxScroll() {
        if (detail != null) return Math.max(0, detail.height() - viewport().height());
        if (tab == Tab.MAIN && chapterId == null) {
            int count = (chapters.size() + columns() - 1) / columns();
            return Math.max(0, count * chapterRowHeight() - 3 - viewport().height());
        }
        if (tab == Tab.DAILY && dailyPokemonTab) {
            return Math.max(0, PokemonOfTheDayView.contentHeight(textRenderer, viewport().width(), snapshot.dailyPokemon()) - viewport().height());
        }
        if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CHALLENGES) {
            return Math.max(0, voluntaryView.contentHeight(textRenderer, viewport().width(), snapshot.voluntary()) - viewport().height());
        }
        if (tab == Tab.WEEKLY && weeklySubtab == WeeklySubtab.CIRCUIT) {
            return Math.max(0, circuitView.contentHeight(textRenderer, viewport().width(), snapshot.circuit()) - viewport().height());
        }
        if (tab == Tab.TRAINER) {
            if (trainerJournal) {
                return Math.max(0, TrainerJournalView.contentHeight(textRenderer, viewport().width(), snapshot.journal(), snapshot.circuit()) - viewport().height());
            }
            return snapshot.trainer() != null && snapshot.trainer().enabled()
                ? Math.max(0, TRAINER_STATS_HEIGHT + milestones.size() * milestoneRowHeight() - viewport().height()) : 0;
        }
        return Math.max(0, rows.size() * ROW_HEIGHT - (rows.isEmpty() ? 0 : ROW_HEIGHT - CARD_HEIGHT) - viewport().height());
    }

    private int thumbHeight() {
        int height = scrollbar().height();
        return Math.min(height, Math.max(12, height * height / Math.max(1, height + maxScroll())));
    }

    private int thumbTop() {
        return scrollbar().top + (scrollbar().height() - thumbHeight()) * scroll() / Math.max(1, maxScroll());
    }

    private void dragScrollbar(double mouseY) {
        int range = Math.max(1, scrollbar().height() - thumbHeight());
        double relative = mouseY - scrollbar().top - thumbDragOffset;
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
            case "own", "catch_train", "catch", "catch_unique" -> Icon.CAPTURE;
            case "defeat", "defeat_unique", "train", "train_xp", "wild_battle" -> Icon.DEFEAT;
            case "evolve" -> Icon.EVOLVE;
            case "breed", "hatch" -> Icon.BREED;
            case "trade" -> Icon.TRADE;
            case "fish" -> Icon.FISH;
            case "mine" -> Icon.MINE;
            case "craft", "craft_ball", "apricorn", "berry", "berry_yield" -> Icon.CRAFT;
            case "explore", "habitat_catch", "scan", "scan_entity" -> Icon.EXPLORE;
            case "heal" -> Icon.HEAL;
            case "battle" -> Icon.BATTLE;
            default -> Icon.JOURNAL;
        };
    }

    private enum WeeklySubtab { MISSIONS, CHALLENGES, CIRCUIT }

    private enum Tab {
        MAIN("main", Icon.JOURNAL),
        DAILY("daily", Icon.DAILY),
        WEEKLY("weekly", Icon.WEEKLY),
        TRAINER("trainer", Icon.JOURNAL),
        HISTORY("history", Icon.HISTORY);

        final String key;
        final Icon icon;

        Tab(String key, Icon icon) {
            this.key = key;
            this.icon = icon;
        }
    }

    private record MilestoneIcon(ItemStack stack, String count) {}
    private record MilestoneRow(MilestoneView milestone, String level, String label, String currency, List<MilestoneIcon> icons,
                                List<OrderedText> tooltip) {}

    private record TabRows(List<Mission> missions, List<CardRow> cards) {}

    private record CardRow(Mission mission, CardContent content, List<OrderedText> tooltip, String progress,
                           int progressWidth, String status, int statusWidth) {}

    private record CardContent(OrderedText title, OrderedText description, OrderedText descriptionLine2,
                               String difficulty, int difficultyWidth, Tier tier, Icon icon,
                               String dollars, int dollarsWidth, List<ItemStack> awardIcons,
                               List<OrderedText> descriptionTip, List<OrderedText> awardTip) {}

    record Rect(int left, int top, int right, int bottom) {
        int width() { return Math.max(0, right - left); }
        int height() { return Math.max(0, bottom - top); }

        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    record Layout(Rect shell, Rect header, Rect[] tabs, Rect list, Rect scrollbar, int buttonWidth) {
        static Layout create(int width, int height) {
            int margin = width < 220 || height < 200 ? 4 : 8;
            int w = Math.max(0, Math.min(width - margin * 2, 500));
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
            int tabCount = Tab.values().length;
            int available = Math.max(0, header.width() - (tabCount - 1) * tabGap);
            Rect[] tabs = new Rect[tabCount];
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

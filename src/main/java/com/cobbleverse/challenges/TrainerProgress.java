package com.cobbleverse.challenges;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class TrainerProgress {
    private static final long MAX_XP = 1_000_000_000_000L;

    long xp;
    long missions;
    long dailyBoards;
    long weeklyBoards;
    int streak;
    int bestStreak;
    String lastStreakDay = "";
    String lastDailyBonus = "";
    String lastWeeklyBonus = "";
    Set<Integer> claimedMilestones = new HashSet<>();

    void complete(Config config, String day, String difficulty, boolean streakDay,
                  boolean dailyBoard, boolean weeklyBoard) {
        if (!config.enabled) return;

        missions++;
        long gained = config.missionXp(difficulty);
        if (streakDay && day.compareTo(lastStreakDay) > 0) {
            streak = LocalDate.parse(day).minusDays(1).toString().equals(lastStreakDay) ? streak + 1 : 1;
            bestStreak = Math.max(bestStreak, streak);
            lastStreakDay = day;
        }
        if (dailyBoard && day.compareTo(lastDailyBonus) > 0) {
            lastDailyBonus = day;
            dailyBoards++;
            gained += config.dailyBonusXp;
        }
        if (weeklyBoard) {
            String week = LocalDate.parse(day).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString();
            if (week.compareTo(lastWeeklyBonus) > 0) {
                lastWeeklyBonus = week;
                weeklyBoards++;
                gained += config.weeklyBonusXp;
            }
        }
        xp = Math.min(MAX_XP, xp + gained);
    }

    Milestone reserveMilestone(Config config, int targetLevel) {
        if (!config.enabled || targetLevel > level(config)) return null;
        for (Milestone milestone : config.milestones) {
            if (milestone.level == targetLevel && claimedMilestones.add(targetLevel)) return milestone;
        }
        return null;
    }

    View view(Config config, String day) {
        int level = level(config);
        Rank rank = config.ranks.getFirst();
        for (Rank candidate : config.ranks) {
            if (candidate.level > level) break;
            rank = candidate;
        }
        long earned = Math.max(0, xp - config.threshold(level));
        long needed = level < config.maxLevel ? config.threshold(level + 1) - config.threshold(level) : 0;
        int currentStreak = lastStreakDay.compareTo(LocalDate.parse(day).minusDays(1).toString()) >= 0 ? streak : 0;
        List<MilestoneView> rewards = config.milestones.stream()
            .map(reward -> new MilestoneView(reward.level, reward.item, reward.count,
                level >= reward.level, claimedMilestones.contains(reward.level)))
            .toList();
        return new View(config.enabled, level, rank.label, xp, earned, needed,
            currentStreak, bestStreak, missions, dailyBoards, weeklyBoards, config.dailyBonusXp, config.weeklyBonusXp, rewards);
    }

    private int level(Config config) {
        int level = 1;
        while (level < config.maxLevel && xp >= config.threshold(level + 1)) {
            level++;
        }
        return level;
    }

    public record View(boolean enabled, int level, String rank, long totalXp, long earned, long needed,
                       int streak, int bestStreak, long missions, long dailyBoards, long weeklyBoards,
                       int dailyBonusXp, int weeklyBonusXp, List<MilestoneView> milestones) {
    }

    public record MilestoneView(int level, String item, int count, boolean unlocked, boolean claimed) {
    }

    record Rank(int level, String label) {
    }

    record Milestone(int level, String item, int count) {
    }

    static final class Config {
        boolean enabled = true;
        int balanceRevision = 2;
        int easyXp = 10;
        int normalXp = 18;
        int hardXp = 28;
        int eliteXp = 42;
        int dailyBonusXp = 30;
        int weeklyBonusXp = 65;
        int levelBaseXp = 180;
        int levelStepXp = 70;
        int maxLevel = 30;
        List<Rank> ranks = List.of(new Rank(1, "novice"), new Rank(5, "scout"), new Rank(10, "ace"),
            new Rank(16, "veteran"), new Rank(24, "master"));
        List<Milestone> milestones = List.of(new Milestone(3, "cobblemon:great_ball", 5),
            new Milestone(5, "cobblemon:ultra_ball", 5), new Milestone(10, "cobblemon:rare_candy", 2),
            new Milestone(16, "cobblemon:rare_candy", 3), new Milestone(24, "cobblemon:rare_candy", 4),
            new Milestone(30, "cobblemon:rare_candy", 5));

        static boolean updateStockBalance(JsonObject data) {
            if (data.has("balanceRevision")) return false;
            Config defaults = new Config();
            String[] keys = {"easyXp", "normalXp", "hardXp", "eliteXp", "dailyBonusXp", "weeklyBonusXp"};
            int[] previous = {45, 80, 115, 150, 65, 180};
            int[] revised = {defaults.easyXp, defaults.normalXp, defaults.hardXp, defaults.eliteXp,
                defaults.dailyBonusXp, defaults.weeklyBonusXp};
            for (int index = 0; index < keys.length; index++) {
                var value = data.get(keys[index]);
                if (value == null) continue;
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
                try {
                    if (value.getAsBigDecimal().intValueExact() != previous[index]) return false;
                } catch (ArithmeticException exception) {
                    return false;
                }
            }
            for (int index = 0; index < keys.length; index++) data.addProperty(keys[index], revised[index]);
            data.addProperty("balanceRevision", defaults.balanceRevision);
            return true;
        }

        long threshold(int level) {
            long n = level - 1L;
            return n * levelBaseXp + n * (n - 1) / 2 * levelStepXp;
        }

        int missionXp(String difficulty) {
            return switch (difficulty) {
                case "easy" -> easyXp;
                case "normal" -> normalXp;
                case "hard" -> hardXp;
                case "elite" -> eliteXp;
                default -> 0;
            };
        }

        void validate() throws IOException {
            for (int amount : new int[] {easyXp, normalXp, hardXp, eliteXp, dailyBonusXp, weeklyBonusXp, levelStepXp}) {
                if (amount < 0 || amount > 100_000) throw new IOException("Progression XP out of range");
            }
            if (maxLevel < 1 || maxLevel > 100 || levelBaseXp < 1 || levelBaseXp > 100_000
                || ranks == null || ranks.isEmpty() || ranks.getFirst() == null || ranks.getFirst().level != 1
                || ranks.size() > maxLevel || milestones == null || milestones.size() >= maxLevel) {
                throw new IOException("Invalid trainer levels, ranks or milestones");
            }
            int previous = 0;
            for (Rank rank : ranks) {
                if (rank == null || rank.level <= previous || rank.level > maxLevel
                    || rank.label == null || rank.label.isBlank() || rank.label.length() > 64) {
                    throw new IOException("Trainer ranks must have ascending levels and a bounded label");
                }
                previous = rank.level;
            }
            previous = 1;
            for (Milestone milestone : milestones) {
                if (milestone == null || milestone.level <= previous || milestone.level > maxLevel
                    || milestone.item == null || milestone.count <= 0 || milestone.count > 64) {
                    throw new IOException("Trainer milestones must have ascending levels and a valid item reward");
                }
                previous = milestone.level;
            }
        }
    }
}

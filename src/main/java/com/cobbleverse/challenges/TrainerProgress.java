package com.cobbleverse.challenges;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
    Map<Integer, Milestone> pendingMilestones = new HashMap<>();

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
            .map(reward -> new MilestoneView(reward.level, reward.cobbleDollars, reward.items,
                level >= reward.level, claimedMilestones.contains(reward.level),
                pendingMilestones != null && pendingMilestones.containsKey(reward.level)))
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

    public record MilestoneView(int level, int cobbleDollars, List<MilestoneItem> items, boolean unlocked, boolean claimed, boolean pending) {
    }

    record Rank(int level, String label) {
    }

    public record MilestoneItem(String item, int count) {
    }

    record Milestone(int level, int cobbleDollars, List<MilestoneItem> items) {
        Milestone(int level, int cobbleDollars, MilestoneItem... items) {
            this(level, cobbleDollars, List.of(items));
        }
    }

    private record LegacyMilestone(int level, String item, int count) {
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
        List<Milestone> milestones = List.of(
            new Milestone(3, 5_000, item("great_ball", 10), item("exp_candy_s", 5)),
            new Milestone(5, 10_000, item("ultra_ball", 10), item("exp_candy_m", 5)),
            new Milestone(8, 15_000, item("dusk_ball", 5), item("rare_candy", 5)),
            new Milestone(10, 25_000, item("ultra_ball", 10), item("exp_candy_m", 10)),
            new Milestone(13, 35_000, item("luxury_ball", 5), item("rare_candy", 8)),
            new Milestone(16, 50_000, item("quick_ball", 10), item("exp_candy_l", 10)),
            new Milestone(20, 75_000, item("ultra_ball", 15), item("rare_candy", 15)),
            new Milestone(24, 100_000, item("ability_capsule", 1), item("exp_candy_xl", 10)),
            new Milestone(27, 150_000, item("ability_patch", 1), item("rare_candy", 20)),
            new Milestone(30, 250_000, item("master_ball", 1), item("rare_candy", 30), item("exp_candy_xl", 20)));

        private static MilestoneItem item(String name, int count) {
            return new MilestoneItem("cobblemon:" + name, count);
        }

        static boolean updateMilestoneRewards(JsonObject data, Gson gson) {
            if (!data.has("milestones") || !data.get("milestones").isJsonArray()) return false;
            var rows = data.getAsJsonArray("milestones");
            var oldDefaults = List.of(new LegacyMilestone(3, "cobblemon:great_ball", 5),
                new LegacyMilestone(5, "cobblemon:ultra_ball", 5),
                new LegacyMilestone(10, "cobblemon:rare_candy", 2),
                new LegacyMilestone(16, "cobblemon:rare_candy", 3),
                new LegacyMilestone(24, "cobblemon:rare_candy", 4),
                new LegacyMilestone(30, "cobblemon:rare_candy", 5));
            if (rows.equals(gson.toJsonTree(oldDefaults))) {
                data.add("milestones", gson.toJsonTree(new Config().milestones));
                return true;
            }

            boolean changed = false;
            for (var element : rows) {
                if (!element.isJsonObject()) continue;
                var row = element.getAsJsonObject();
                if (row.has("items") || !row.has("item") || !row.has("count")) continue;
                var reward = new JsonObject();
                reward.add("item", row.remove("item"));
                reward.add("count", row.remove("count"));
                var items = new com.google.gson.JsonArray();
                items.add(reward);
                row.add("items", items);
                changed = true;
            }
            return changed;
        }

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
                    || milestone.cobbleDollars < 0 || milestone.cobbleDollars > 1_000_000
                    || milestone.items == null || milestone.items.size() > 4
                    || (milestone.cobbleDollars == 0 && milestone.items.isEmpty())) {
                    throw new IOException("Trainer milestones must have ascending levels and valid rewards");
                }
                Set<String> items = new HashSet<>();
                for (MilestoneItem reward : milestone.items) {
                    if (reward == null || reward.item == null || reward.count <= 0 || reward.count > 64
                        || !items.add(reward.item)) {
                        throw new IOException("Invalid or duplicate trainer milestone item");
                    }
                }
                previous = milestone.level;
            }
        }
    }
}

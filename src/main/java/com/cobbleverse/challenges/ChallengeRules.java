package com.cobbleverse.challenges;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.ToIntFunction;

final class ChallengeRules {
    private ChallengeRules() {
    }

    static <T> List<T> selectWeighted(
        List<T> candidates,
        int count,
        String cycleKey,
        String periodKey,
        ToIntFunction<T> weight
    ) {
        ArrayList<T> remaining = new ArrayList<>(candidates);
        ArrayList<T> selected = new ArrayList<>(Math.min(Math.max(count, 0), remaining.size()));
        Random random = new Random((periodKey + ":" + cycleKey).hashCode());

        while (!remaining.isEmpty() && selected.size() < count) {
            long totalWeight = 0;
            for (T candidate : remaining) {
                totalWeight += Math.max(0, weight.applyAsInt(candidate));
            }
            if (totalWeight == 0) {
                break;
            }

            long selection = random.nextLong(totalWeight);
            int selectedIndex = -1;
            for (int index = 0; index < remaining.size(); index++) {
                selection -= Math.max(0, weight.applyAsInt(remaining.get(index)));
                if (selection < 0) {
                    selectedIndex = index;
                    break;
                }
            }
            if (selectedIndex < 0) {
                throw new IllegalStateException("Weighted selection failed despite a positive total weight");
            }
            selected.add(remaining.remove(selectedIndex));
        }
        return selected;
    }

    static int advanceProgress(int current, int amount, int required) {
        if (amount <= 0 || required <= 0) {
            return Math.max(0, Math.min(current, Math.max(0, required)));
        }
        return (int) Math.min((long) required, (long) Math.max(0, current) + amount);
    }

    static boolean canClaim(int progress, int required, boolean alreadyClaimed) {
        return !alreadyClaimed && required > 0 && progress >= required;
    }

    static String dailyCycleKey(ZonedDateTime now) {
        ZonedDateTime reset = now.withHour(17).withMinute(0).withSecond(0).withNano(0);
        ZonedDateTime start = now.isBefore(reset) ? reset.minusDays(1) : reset;
        return String.format(Locale.ROOT, "%04d-%02d-%02d", start.getYear(), start.getMonthValue(), start.getDayOfMonth());
    }

    static String weeklyCycleKey(ZonedDateTime now) {
        ZonedDateTime reset = now.with(ChronoField.DAY_OF_WEEK, 1)
            .withHour(17).withMinute(0).withSecond(0).withNano(0);
        if (now.isBefore(reset)) {
            reset = reset.minusWeeks(1);
        }
        return String.format(Locale.ROOT, "%04d-%02d-%02d", reset.getYear(), reset.getMonthValue(), reset.getDayOfMonth());
    }
}

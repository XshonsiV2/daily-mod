package com.cobbleverse.challenges;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-player Trainer Journal persisted on the server inside state.json.
 * Tracks capture milestones (first capture, first shiny, first legendary), Pokémon of the Day
 * records, and totals without fabricating historical dates for pre-existing worlds.
 */
public final class TrainerJournal {
    private static final int MAX_RECENT_RECEIPTS = 128;
    private static final int MAX_DAILY_POKEMON_HISTORY = 10;

    String trackingSince = "";
    CaptureRecord firstCapture;
    CaptureRecord firstShiny;
    CaptureRecord firstLegendary;
    long totalCaptures;
    long totalShinies;
    long dailyPokemonCaptures;
    int bestDailyPokemonStreak;
    List<DailyPokemonRecord> recentDailyPokemon;

    private transient Set<String> recentCaptures;

    public record CaptureRecord(String species, int level, String recordedAt) {
        boolean isValid() {
            return species != null && !species.isBlank()
                && level >= 1
                && recordedAt != null && !recordedAt.isBlank();
        }
    }

    public record DailyPokemonRecord(String cycle, String species, int ivSum, String medal, String recordedAt) {
        boolean isValid() {
            return cycle != null && !cycle.isBlank()
                && species != null && !species.isBlank()
                && ivSum >= 0 && ivSum <= 186
                && recordedAt != null && !recordedAt.isBlank();
        }
    }

    public record View(
        String trackingSince,
        CaptureRecord firstCapture,
        CaptureRecord firstShiny,
        CaptureRecord firstLegendary,
        long totalCaptures,
        long totalShinies,
        long completedMissions,
        int bestStreak,
        long dailyPokemonCaptures,
        int bestDailyPokemonStreak,
        List<DailyPokemonRecord> recentDailyPokemon
    ) {
        public View(String trackingSince, CaptureRecord firstCapture, CaptureRecord firstShiny,
                    CaptureRecord firstLegendary, long totalCaptures, long totalShinies,
                    long completedMissions, int bestStreak) {
            this(trackingSince, firstCapture, firstShiny, firstLegendary, totalCaptures, totalShinies,
                completedMissions, bestStreak, 0L, 0, List.of());
        }
    }

    boolean normalize(Instant now) {
        boolean changed = false;
        Instant safeNow = now == null ? Instant.now() : now;
        if (trackingSince == null || trackingSince.isBlank()) {
            trackingSince = formatInstant(safeNow);
            changed = true;
        }
        if (totalCaptures < 0L) {
            totalCaptures = 0L;
            changed = true;
        }
        if (totalShinies < 0L) {
            totalShinies = 0L;
            changed = true;
        }
        if (totalShinies > totalCaptures) {
            totalCaptures = totalShinies;
            changed = true;
        }
        if (firstCapture != null && !firstCapture.isValid()) {
            firstCapture = null;
            changed = true;
        }
        if (firstShiny != null && !firstShiny.isValid()) {
            firstShiny = null;
            changed = true;
        }
        if (firstLegendary != null && !firstLegendary.isValid()) {
            firstLegendary = null;
            changed = true;
        }
        if (dailyPokemonCaptures < 0L) {
            dailyPokemonCaptures = 0L;
            changed = true;
        }
        if (bestDailyPokemonStreak < 0) {
            bestDailyPokemonStreak = 0;
            changed = true;
        }
        if (recentDailyPokemon == null) {
            recentDailyPokemon = new ArrayList<>();
        } else {
            boolean removed = recentDailyPokemon.removeIf(r -> r == null || !r.isValid());
            changed |= removed;
            if (recentDailyPokemon.size() > MAX_DAILY_POKEMON_HISTORY) {
                recentDailyPokemon.subList(MAX_DAILY_POKEMON_HISTORY, recentDailyPokemon.size()).clear();
                changed = true;
            }
        }
        return changed;
    }

    boolean recordDailyPokemon(String cycle, String species, int ivSum, String medal, int streak, Instant now) {
        if (cycle == null || cycle.isBlank() || species == null || species.isBlank()) return false;
        Instant safeNow = now == null ? Instant.now() : now;
        normalize(safeNow);
        int safeIv = Math.clamp(ivSum, 0, 186);
        String safeMedal = (medal == null || medal.isBlank()) ? PokemonOfTheDay.MEDAL_NONE : medal;
        String stamp = formatInstant(safeNow);
        if (streak > bestDailyPokemonStreak) {
            bestDailyPokemonStreak = streak;
        }
        for (int i = 0; i < recentDailyPokemon.size(); i++) {
            DailyPokemonRecord existing = recentDailyPokemon.get(i);
            if (cycle.equals(existing.cycle())) {
                if (safeIv > existing.ivSum() || medalOrder(safeMedal) > medalOrder(existing.medal())) {
                    recentDailyPokemon.set(i, new DailyPokemonRecord(cycle, species,
                        Math.max(existing.ivSum(), safeIv),
                        medalOrder(safeMedal) >= medalOrder(existing.medal()) ? safeMedal : existing.medal(),
                        stamp));
                    return true;
                }
                return false;
            }
        }
        dailyPokemonCaptures++;
        recentDailyPokemon.add(0, new DailyPokemonRecord(cycle, species, safeIv, safeMedal, stamp));
        if (recentDailyPokemon.size() > MAX_DAILY_POKEMON_HISTORY) {
            recentDailyPokemon.subList(MAX_DAILY_POKEMON_HISTORY, recentDailyPokemon.size()).clear();
        }
        return true;
    }

    private static int medalOrder(String medal) {
        if (PokemonOfTheDay.MEDAL_GOLD.equals(medal)) return 2;
        if (PokemonOfTheDay.MEDAL_SILVER.equals(medal)) return 1;
        return 0;
    }

    boolean recordCapture(String species, int level, boolean shiny, boolean legendary, Instant now) {
        return recordCapture(null, species, level, shiny, legendary, now);
    }

    boolean recordCapture(String uniqueKey, String species, int level, boolean shiny, boolean legendary, Instant now) {
        if (species == null || species.isBlank()) return false;
        Instant safeNow = now == null ? Instant.now() : now;
        normalize(safeNow);
        if (uniqueKey != null && !uniqueKey.isBlank()) {
            if (recentCaptures == null) recentCaptures = new LinkedHashSet<>();
            if (!recentCaptures.add(uniqueKey)) return false;
            if (recentCaptures.size() > MAX_RECENT_RECEIPTS) {
                var it = recentCaptures.iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
        int safeLevel = Math.max(1, level);
        String stamp = formatInstant(safeNow);
        totalCaptures++;
        if (firstCapture == null) {
            firstCapture = new CaptureRecord(species, safeLevel, stamp);
        }
        if (shiny) {
            totalShinies++;
            if (firstShiny == null) {
                firstShiny = new CaptureRecord(species, safeLevel, stamp);
            }
        }
        if (legendary && firstLegendary == null) {
            firstLegendary = new CaptureRecord(species, safeLevel, stamp);
        }
        return true;
    }

    View view(long completedMissions, int bestStreak) {
        List<DailyPokemonRecord> validDaily = recentDailyPokemon == null ? List.of()
            : recentDailyPokemon.stream().filter(r -> r != null && r.isValid()).toList();
        return new View(
            trackingSince == null ? "" : trackingSince,
            firstCapture != null && firstCapture.isValid() ? firstCapture : null,
            firstShiny != null && firstShiny.isValid() ? firstShiny : null,
            firstLegendary != null && firstLegendary.isValid() ? firstLegendary : null,
            Math.max(0L, totalCaptures),
            Math.max(0L, totalShinies),
            Math.max(0L, completedMissions),
            Math.max(0, bestStreak),
            Math.max(0L, dailyPokemonCaptures),
            Math.max(0, bestDailyPokemonStreak),
            validDaily
        );
    }

    private static String formatInstant(Instant instant) {
        return instant.truncatedTo(ChronoUnit.SECONDS).toString();
    }
}

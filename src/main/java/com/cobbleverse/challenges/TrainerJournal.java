package com.cobbleverse.challenges;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Per-player Trainer Journal persisted on the server inside state.json.
 * Tracks capture milestones (first capture, first shiny, first legendary) and totals
 * without fabricating historical dates for pre-existing worlds.
 */
public final class TrainerJournal {
    private static final int MAX_RECENT_RECEIPTS = 128;

    String trackingSince = "";
    CaptureRecord firstCapture;
    CaptureRecord firstShiny;
    CaptureRecord firstLegendary;
    long totalCaptures;
    long totalShinies;

    private transient Set<String> recentCaptures;

    public record CaptureRecord(String species, int level, String recordedAt) {
        boolean isValid() {
            return species != null && !species.isBlank()
                && level >= 1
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
        int bestStreak
    ) {}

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
        return changed;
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
        return new View(
            trackingSince == null ? "" : trackingSince,
            firstCapture != null && firstCapture.isValid() ? firstCapture : null,
            firstShiny != null && firstShiny.isValid() ? firstShiny : null,
            firstLegendary != null && firstLegendary.isValid() ? firstLegendary : null,
            Math.max(0L, totalCaptures),
            Math.max(0L, totalShinies),
            Math.max(0L, completedMissions),
            Math.max(0, bestStreak)
        );
    }

    private static String formatInstant(Instant instant) {
        return instant.truncatedTo(ChronoUnit.SECONDS).toString();
    }
}

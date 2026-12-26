package com.cobbleverse.challenges;

import com.cobbleverse.challenges.atlas134.TypeChart;
import java.util.*;

/**
 * Pure, unit-testable translator for Cobblemon Showdown battle logs and battle end outcomes.
 * Used directly by {@link CobblemonBridge} at runtime so JUnit tests exercise the exact same logic.
 */
final class CobblemonBattleTranslator {
    private CobblemonBattleTranslator() {}

    /** Minimal move metadata resolved via Cobblemon's Moves registry at runtime (or stubbed in JUnit). */
    record MoveInfo(String elementalType, boolean damaging) {}

    @FunctionalInterface
    interface MoveResolver {
        MoveInfo resolve(String normalizedMoveKey);
    }

    record KoAnalysis(
        String finishingMoveType,
        boolean superEffectiveKo,
        boolean switchedInBattle,
        boolean passiveKo,
        String finisherPnx
    ) {
        KoAnalysis(String finishingMoveType, boolean superEffectiveKo, boolean switchedInBattle, boolean passiveKo) {
            this(finishingMoveType, superEffectiveKo, switchedInBattle, passiveKo, "");
        }
    }

    enum Outcome {
        NONE,
        PLAYER_WIN_WILD,
        PLAYER_WIN_NPC,
        PLAYER_DEFEAT
    }

    /**
     * Classifies a BattleVictoryEvent for a specific player.
     * Fixes the 1.4.1 early-return bug where player defeats were ignored because losers only contained PLAYER.
     */
    static Outcome classifyBattleVictory(boolean wasWildCapture, boolean winnerHasPlayer,
                                         boolean winnerHasNpc, boolean winnerHasWild,
                                         boolean loserHasPlayer, boolean loserHasNpc, boolean loserHasWild) {
        if (wasWildCapture) return Outcome.NONE;
        if (winnerHasPlayer) {
            if (loserHasNpc) return Outcome.PLAYER_WIN_NPC;
            if (loserHasWild) return Outcome.PLAYER_WIN_WILD;
            return Outcome.NONE; // PvP ignored
        }
        if (loserHasPlayer && (winnerHasNpc || winnerHasWild)) {
            return Outcome.PLAYER_DEFEAT;
        }
        return Outcome.NONE;
    }

    /**
     * Parses Showdown protocol messages chronologically and analyzes ONLY the latest KO segment
     * (after any previous opponent |faint| up to the latest opponent |faint| / end of log).
     *
     * Fixes:
     * 1. A super-effective hit on an earlier Pokémon NEVER bleeds onto subsequent KOs.
     * 2. Status moves (non-damaging) NEVER count as super-effective or finishing moves.
     * 3. Passive KOs (|-damage|...|0 fnt|[from] psn/brn/sandstorm/hail/recoil/item/ability)
     *    NEVER attribute a finishingMoveType or super-effective KO to the player's last move.
     */
    static KoAnalysis analyzeLatestKo(List<String> showdownMessages, String playerSidePrefix,
                                      Set<String> defenderTypes, int participatedCount,
                                      MoveResolver moveResolver) {
        if (showdownMessages == null || showdownMessages.isEmpty() || playerSidePrefix == null || playerSidePrefix.isBlank()) {
            return new KoAnalysis("", false, participatedCount > 1, false);
        }

        List<String> lines = new ArrayList<>();
        for (String raw : showdownMessages) {
            if (raw == null || raw.isEmpty()) continue;
            for (String line : raw.split("\n")) {
                if (!line.isEmpty()) lines.add(line);
            }
        }

        int playerSwitches = 0;
        String currentMoveType = "";
        String currentMovePnx = "";
        boolean currentMoveByPlayer = false;
        boolean currentMoveDamaging = false;
        boolean currentMoveSuperEffective = false;
        boolean currentMoveResisted = false;
        boolean koRecordedForCurrentMove = false;
        boolean passiveKo = false;
        String koMoveType = "";
        String koFinisherPnx = "";
        boolean koSuperEffective = false;

        for (String line : lines) {
            if (line.startsWith("|switch|" + playerSidePrefix) || line.startsWith("|drag|" + playerSidePrefix)) {
                playerSwitches++;
                continue;
            }
            if (line.startsWith("|turn|")) {
                // New turn resets pending move flags so stale effects never bleed across turns.
                currentMoveByPlayer = false;
                currentMoveDamaging = false;
                currentMoveType = "";
                currentMovePnx = "";
                currentMoveSuperEffective = false;
                currentMoveResisted = false;
                koRecordedForCurrentMove = false;
                continue;
            }
            if (line.startsWith("|move|")) {
                String[] parts = line.split("\\|");
                boolean byPlayer = parts.length >= 3 && parts[2].startsWith(playerSidePrefix);
                currentMoveByPlayer = byPlayer;
                currentMoveSuperEffective = false;
                currentMoveResisted = false;
                koRecordedForCurrentMove = false;
                currentMoveType = "";
                currentMovePnx = "";
                currentMoveDamaging = false;
                if (byPlayer && parts.length >= 4) {
                    int colon = parts[2].indexOf(':');
                    String pnx = (colon >= 0 ? parts[2].substring(0, colon) : parts[2]).trim();
                    String moveKey = parts[3].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                    MoveInfo info = moveResolver == null ? null : moveResolver.resolve(moveKey);
                    if (info != null && info.damaging() && info.elementalType() != null && !info.elementalType().isBlank()) {
                        currentMoveDamaging = true;
                        currentMoveType = info.elementalType().toLowerCase(Locale.ROOT);
                        currentMovePnx = pnx;
                    }
                }
                continue;
            }
            if (line.startsWith("|-supereffective|")) {
                String[] parts = line.split("\\|");
                boolean targetIsOpponent = parts.length >= 3 && !parts[2].startsWith(playerSidePrefix);
                if (targetIsOpponent && currentMoveByPlayer && currentMoveDamaging) {
                    currentMoveSuperEffective = true;
                }
                continue;
            }
            if (line.startsWith("|-resisted|") || line.startsWith("|-immune|")) {
                String[] parts = line.split("\\|");
                boolean targetIsOpponent = parts.length >= 3 && !parts[2].startsWith(playerSidePrefix);
                if (targetIsOpponent && currentMoveByPlayer) {
                    currentMoveResisted = true;
                    currentMoveSuperEffective = false;
                }
                continue;
            }
            if (line.startsWith("|-damage|")) {
                String[] parts = line.split("\\|");
                if (parts.length >= 4 && !parts[2].startsWith(playerSidePrefix) && parts[3].contains("0 fnt")) {
                    koRecordedForCurrentMove = true;
                    boolean hasFromClause = line.contains("|[from]");
                    if (hasFromClause || !currentMoveByPlayer || !currentMoveDamaging) {
                        // Passive KO (poison, burn, weather, recoil, item, ability, self-KO)
                        passiveKo = true;
                        koMoveType = "";
                        koFinisherPnx = "";
                        koSuperEffective = false;
                    } else {
                        passiveKo = false;
                        koMoveType = currentMoveType;
                        koFinisherPnx = currentMovePnx;
                        boolean se = currentMoveSuperEffective;
                        if (!se && !currentMoveResisted && !currentMoveType.isEmpty()
                                && defenderTypes != null && !defenderTypes.isEmpty()) {
                            se = TypeChart.isSuperEffective(currentMoveType, defenderTypes);
                        }
                        koSuperEffective = se;
                    }
                }
                continue;
            }
            if (line.startsWith("|faint|")) {
                String[] parts = line.split("\\|");
                boolean oppFainted = parts.length >= 3 && !parts[2].startsWith(playerSidePrefix);
                if (oppFainted) {
                    // If opponent fainted without a |-damage|0 fnt (e.g. Explosion, Self-Destruct, Perish Song,
                    // Memento, Destiny Bond), clear any prior KO's move/SE/finisher so earlier KOs never bleed forward!
                    if (!koRecordedForCurrentMove) {
                        passiveKo = true;
                        koMoveType = "";
                        koFinisherPnx = "";
                        koSuperEffective = false;
                    }
                    currentMoveByPlayer = false;
                    currentMoveDamaging = false;
                    currentMoveType = "";
                    currentMovePnx = "";
                    currentMoveSuperEffective = false;
                    currentMoveResisted = false;
                    koRecordedForCurrentMove = false;
                }
            }
        }

        boolean switched = playerSwitches > 1 || participatedCount > 1;
        return new KoAnalysis(koMoveType, koSuperEffective, switched, passiveKo, koFinisherPnx);
    }
}

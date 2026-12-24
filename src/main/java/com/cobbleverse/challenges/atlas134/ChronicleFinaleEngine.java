package com.cobbleverse.challenges.atlas134;

import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleManager.ChronicleState;
import com.cobbleverse.challenges.atlas134.ChronicleManager.Event;
import com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember;

import java.util.*;

/**
 * Pure server-side 3-stage state machine for the 10 signature Regional Finales (Daily Quest 1.4.1).
 *
 * Guarantees:
 * - Every Finale has 3 saved stages; failing resets ONLY the active stage, never earlier saved stages.
 * - Disconnects, server restarts, or closing the journal NEVER count as a defeat.
 * - Optional challenge grants ONLY a cosmetic distinction (badge/title/trophy) and can be retried
 *   after claiming the base reward without ever paying CobbleDollars or items twice.
 * - 100% playable solo with standard Cobblemon 1.8.4 (zero external addons required).
 */
public final class ChronicleFinaleEngine {
    private ChronicleFinaleEngine() {}

    /** Compact per-finale persisted state inside ChronicleState. */
    public static final class TrialState {
        // Locked team UUIDs / species / role tags (e.g. "ice:<uuid>", "past1:<uuid>")
        public List<String> lockedUuids = new ArrayList<>();
        public List<String> lockedSpecies = new ArrayList<>();
        public Map<String, String> lockedRoles = new LinkedHashMap<>();

        // Recorded species observations & their types (e.g. Johto forest day, Sinnoh 3 habitats, Kalos duals, Alola 4, Paldea 4)
        public Map<String, List<String>> recordedSpeciesTypes = new LinkedHashMap<>();
        public Map<String, String> slotRecords = new LinkedHashMap<>(); // e.g. "river" -> "cobblemon:magikarp"

        // Interactive player selections (Sinnoh chosen attack types, Kalos 3 chosen duals, Paldea deduction guess)
        public Map<String, String> selections = new LinkedHashMap<>();
        public Set<String> stageHits = new LinkedHashSet<>(); // per-stage distinct achievements (cleared on stage fail!)
        public List<String> sequence = new ArrayList<>();     // ordered progress (Sinnoh return, Paradox relay)

        // Timing & optional challenge flags
        public long startWorldDay = -1L;
        public long stage3StartWorldDay = -1L;
        public boolean optionalFailed = false;
        public boolean usedExtraHint = false;
        public int wrongDeductions = 0;
        public Set<String> optionalMarks = new LinkedHashSet<>(); // e.g. Hoenn rain_coast + clear_arid
        public boolean optionalRetryMode = false; // true when retrying optional challenge AFTER base completion/claim
        public String lastFeedbackCode = "";      // localized key/detail for UI feedback

        public void normalize() {
            if (lockedUuids == null) lockedUuids = new ArrayList<>();
            if (lockedSpecies == null) lockedSpecies = new ArrayList<>();
            if (lockedRoles == null) lockedRoles = new LinkedHashMap<>();
            if (recordedSpeciesTypes == null) recordedSpeciesTypes = new LinkedHashMap<>();
            if (slotRecords == null) slotRecords = new LinkedHashMap<>();
            if (selections == null) selections = new LinkedHashMap<>();
            if (stageHits == null) stageHits = new LinkedHashSet<>();
            if (sequence == null) sequence = new ArrayList<>();
            if (optionalMarks == null) optionalMarks = new LinkedHashSet<>();
            if (lastFeedbackCode == null) lastFeedbackCode = "";
        }

        public void resetCurrentStageOnly(String reasonCode) {
            stageHits.clear();
            sequence.clear();
            stage3StartWorldDay = -1L;
            lastFeedbackCode = reasonCode == null ? "" : reasonCode;
        }
    }

    public record ActionResult(boolean changed, boolean ok, String feedbackCode) {}

    public static TrialState trial(ChronicleState state, String cid) {
        state.normalize();
        TrialState ts = state.finaleTrials.computeIfAbsent(cid, k -> new TrialState());
        ts.normalize();
        return ts;
    }

    /** Start an optional-only retry AFTER the finale is already completed/claimed (never resets completedAt or claimed!). */
    public static ActionResult startOptionalRetry(ChronicleState state, Entry entry) {
        if (state == null || entry == null || !entry.isFinale() || entry.finale() == null) {
            return new ActionResult(false, false, "invalid");
        }
        state.normalize();
        if (!state.completedAt.containsKey(entry.id())) {
            return new ActionResult(false, false, "not_completed");
        }
        String distId = entry.finale().distinctionId();
        if (distId != null && !distId.isBlank() && state.distinctions.contains(distId)) {
            return new ActionResult(false, false, "distinction_already_owned");
        }
        TrialState ts = trial(state, entry.id());
        ts.optionalRetryMode = true;
        ts.optionalFailed = false;
        ts.usedExtraHint = false;
        ts.wrongDeductions = 0;
        ts.optionalMarks.clear();
        ts.stageHits.clear();
        ts.sequence.clear();
        ts.startWorldDay = -1L;
        ts.stage3StartWorldDay = -1L;
        // For full-run optional trials (Johto/Alola/Sinnoh/Kalos/Paldea), keep locked team if applicable or reset stage 3 cleanly.
        String tid = entry.finale().trialId();
        if ("johto".equals(tid)) {
            ts.slotRecords.clear();
            ts.recordedSpeciesTypes.clear();
            state.stageIndex.put(entry.id(), 0);
            state.stageProgress.put(entry.id(), 0);
        } else if ("sinnoh".equals(tid) || "paldea".equals(tid)) {
            ts.selections.clear();
            state.stageIndex.put(entry.id(), 2);
            state.stageProgress.put(entry.id(), 0);
        } else {
            // Stage-3 optional trials (Kanto, Hoenn, Unova, Kalos, Alola, Galar, Paradox)
            state.stageIndex.put(entry.id(), 2);
            state.stageProgress.put(entry.id(), 0);
        }
        ts.lastFeedbackCode = "optional_retry_started";
        return new ActionResult(true, true, "optional_retry_started");
    }

    /** Handle explicit player interactions from the Chronicle detail panel (lock team, validate move types, pick duals, deduce, hint). */
    public static ActionResult handleAction(ChronicleState state, Entry entry, String action, String arg,
                                            List<PartyMember> party) {
        if (state == null || entry == null || !entry.isFinale() || entry.finale() == null) {
            return new ActionResult(false, false, "invalid");
        }
        state.normalize();
        if ("retry_optional".equals(action)) {
            return startOptionalRetry(state, entry);
        }
        boolean completed = state.completedAt.containsKey(entry.id());
        TrialState ts = trial(state, entry.id());
        if (completed && !ts.optionalRetryMode) {
            return new ActionResult(false, false, "already_completed");
        }

        String tid = entry.finale().trialId();
        int stageIdx = state.stageIndex.getOrDefault(entry.id(), 0);
        List<PartyMember> safeParty = party == null ? List.of() : party;

        if ("reveal_hint".equals(action)) {
            ts.usedExtraHint = true;
            ts.optionalFailed = true;
            ts.lastFeedbackCode = "hint_revealed";
            return new ActionResult(true, true, "hint_revealed");
        }

        return switch (tid) {
            case "kanto" -> handleKantoAction(state, entry, ts, stageIdx, action, safeParty);
            case "hoenn" -> handleHoennAction(state, entry, ts, stageIdx, action, safeParty);
            case "sinnoh" -> handleSinnohAction(state, entry, ts, stageIdx, action, arg);
            case "unova" -> handleUnovaAction(state, entry, ts, stageIdx, action, safeParty);
            case "kalos" -> handleKalosAction(state, entry, ts, stageIdx, action, arg);
            case "alola" -> handleAlolaAction(state, entry, ts, stageIdx, action, safeParty);
            case "galar" -> handleGalarAction(state, entry, ts, stageIdx, action, safeParty);
            case "paldea" -> handlePaldeaAction(state, entry, ts, stageIdx, action, arg);
            case "paradox" -> handleParadoxAction(state, entry, ts, stageIdx, action, safeParty);
            default -> new ActionResult(false, false, "unsupported_action");
        };
    }

    /** Evaluate a server-verified game event against an active Finale (or an active optional-only retry!). */
    public static boolean evaluateEvent(ChronicleState state, Entry entry, Event ev) {
        if (state == null || entry == null || !entry.isFinale() || entry.finale() == null || ev == null) {
            return false;
        }
        state.normalize();
        TrialState ts = trial(state, entry.id());
        boolean alreadyCompleted = state.completedAt.containsKey(entry.id());
        if (alreadyCompleted && !ts.optionalRetryMode) return false;

        int stageIdx = Math.max(0, Math.min(2, state.stageIndex.getOrDefault(entry.id(), 0)));
        String tid = entry.finale().trialId();
        boolean stageCompletedNow = switch (tid) {
            case "kanto" -> evalKanto(state, entry, ts, stageIdx, ev);
            case "johto" -> evalJohto(state, entry, ts, stageIdx, ev);
            case "hoenn" -> evalHoenn(state, entry, ts, stageIdx, ev);
            case "sinnoh" -> evalSinnoh(state, entry, ts, stageIdx, ev);
            case "unova" -> evalUnova(state, entry, ts, stageIdx, ev);
            case "kalos" -> evalKalos(state, entry, ts, stageIdx, ev);
            case "alola" -> evalAlola(state, entry, ts, stageIdx, ev);
            case "galar" -> evalGalar(state, entry, ts, stageIdx, ev);
            case "paldea" -> evalPaldea(state, entry, ts, stageIdx, ev);
            case "paradox" -> evalParadox(state, entry, ts, stageIdx, ev);
            default -> false;
        };

        if (!stageCompletedNow) return false;

        if (stageIdx < 2) {
            state.stageIndex.put(entry.id(), stageIdx + 1);
            state.stageProgress.put(entry.id(), 0);
            ts.stageHits.clear();
            ts.sequence.clear();
            return false; // Stage saved; finale not yet finished
        }

        // Stage 3 finished!
        boolean optionalSucceeded = evaluateOptionalSuccess(tid, ts, ev);
        if (optionalSucceeded && entry.finale().distinctionId() != null && !entry.finale().distinctionId().isBlank()) {
            state.distinctions.add(entry.finale().distinctionId());
            if ("title".equals(entry.finale().distinctionKind())) {
                state.titles.add(entry.finale().distinctionId());
            }
            ts.lastFeedbackCode = "distinction_unlocked";
        }

        if (alreadyCompleted && ts.optionalRetryMode) {
            ts.optionalRetryMode = false;
            state.stageIndex.remove(entry.id());
            state.stageProgress.remove(entry.id());
            return false; // Already completed & never double-pay!
        }

        long timestamp = ev.timestampMs() > 0 ? ev.timestampMs() : System.currentTimeMillis();
        state.completedAt.put(entry.id(), timestamp);
        state.stageIndex.remove(entry.id());
        state.stageProgress.remove(entry.id());
        ts.optionalRetryMode = false;
        return true;
    }

    private static boolean evaluateOptionalSuccess(String tid, TrialState ts, Event ev) {
        if (ts.optionalFailed) return false;
        return switch (tid) {
            case "johto" -> ts.startWorldDay < 0 || ev.worldDay() <= ts.startWorldDay + 1;
            case "hoenn" -> ts.optionalMarks.contains("rain_coast") && ts.optionalMarks.contains("clear_arid");
            case "sinnoh" -> !ts.usedExtraHint;
            case "unova" -> ts.optionalMarks.size() >= 3; // 3 different trio finishers
            case "kalos" -> ts.optionalMarks.size() >= 12; // 12 distinct types across 6 species
            case "alola" -> ts.stage3StartWorldDay < 0 || ev.worldDay() <= ts.stage3StartWorldDay + 1;
            case "paldea" -> !ts.usedExtraHint && ts.wrongDeductions == 0;
            default -> true; // kanto (no switch), galar (no faint), paradox (no faint)
        };
    }

    // -------------------------------------------------------------------------
    // 01. KANTO — Plumas y ADN (Team & Evolution)
    // -------------------------------------------------------------------------

    private static ActionResult handleKantoAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 0) return new ActionResult(false, false, "stage_mismatch");
        List<PartyMember> picked = findDistinctRoleMembers(party, List.of("ice", "electric", "fire"), true);
        if (picked == null) {
            ts.lastFeedbackCode = "need_ice_electric_fire";
            return new ActionResult(true, false, "need_ice_electric_fire");
        }
        ts.lockedUuids.clear();
        ts.lockedSpecies.clear();
        ts.lockedRoles.clear();
        String[] roles = {"ice", "electric", "fire"};
        for (int i = 0; i < 3; i++) {
            ts.lockedUuids.add(picked.get(i).uuid());
            ts.lockedSpecies.add(picked.get(i).speciesId());
            ts.lockedRoles.put(roles[i], picked.get(i).uuid());
        }
        state.stageIndex.put(e.id(), 1);
        state.stageProgress.put(e.id(), 0);
        ts.lastFeedbackCode = "team_locked";
        return new ActionResult(true, true, "team_locked");
    }

    private static boolean evalKanto(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) {
            // Also auto-detect lock if player doesn't press button yet? Keep explicit lock OR party check on capture/victory?
            // Explicit lock button is clearest, AND if player already carries valid trio and clicks lock it saves immediately.
            return false;
        }
        if (stageIdx == 1) {
            if (!"evolve".equals(ev.kind()) || !ev.types().contains("psychic")) return false;
            if (!partyContainsAllUuids(ev.party(), ts.lockedUuids)) {
                ts.lastFeedbackCode = "missing_locked_trio";
                return false;
            }
            state.stageProgress.put(e.id(), 1);
            return true;
        }
        // Stage 3: Win 1 duel with each locked member vs distinct opponents of level >= member level.
        // Fainting a locked member resets ONLY Stage 3. Switching fails ONLY the optional challenge.
        if ("player_faint".equals(ev.kind())) {
            if (ts.lockedUuids.contains(ev.actorUuid())) {
                ts.resetCurrentStageOnly("kanto_trio_fainted");
                state.stageProgress.put(e.id(), 0);
            }
            return false;
        }
        if ("defeat".equals(ev.kind())) {
            ts.resetCurrentStageOnly("battle_defeat_reset");
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank() || !ev.battleWon()) return false;
        if (!ev.battleId().isBlank() && ts.stageHits.contains("b:" + ev.battleId())) return false;
        if (!partyContainsAllUuids(ev.party(), ts.lockedUuids)) return false;
        if (ev.anyPlayerFainted() && containsAny(ev.faintedPlayerUuids(), ts.lockedUuids)) {
            ts.resetCurrentStageOnly("kanto_trio_fainted");
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        String winnerUuid = firstMatchingUuid(ev.finisherUuid(), ev.participatedUuids(), ts.lockedUuids);
        if (winnerUuid == null) return false;
        if (ev.opponentLevel() < ev.playerActiveLevel()) {
            ts.lastFeedbackCode = "opponent_level_too_low";
            return false;
        }
        if (ts.stageHits.contains("sp:" + ev.speciesId()) || ts.stageHits.contains("u:" + winnerUuid)) {
            return false;
        }
        if (ev.switchedInBattle()) ts.optionalFailed = true;
        if (!ev.battleId().isBlank()) ts.stageHits.add("b:" + ev.battleId());
        ts.stageHits.add("u:" + winnerUuid);
        ts.stageHits.add("sp:" + ev.speciesId());
        int wins = (int) ts.stageHits.stream().filter(s -> s.startsWith("u:")).count();
        state.stageProgress.put(e.id(), wins);
        return wins >= 3;
    }

    // -------------------------------------------------------------------------
    // 02. JOHTO — Campanas del Ocaso (Time-Window Tracking)
    // -------------------------------------------------------------------------

    private static boolean evalJohto(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        boolean isObs = isObservation(ev.kind());
        if (stageIdx == 0) {
            if (!isObs || ev.speciesId().isBlank()) return false;
            boolean isDaytime = "day".equals(ev.timeOfDay()) || "dawn".equals(ev.timeOfDay());
            if (!ChronicleManager.matchesBiome("forest", ev.biomeCategory()) || !isDaytime) return false;
            if (ts.recordedSpeciesTypes.size() < 3 && !ts.recordedSpeciesTypes.containsKey(ev.speciesId())) {
                ts.recordedSpeciesTypes.put(ev.speciesId(), List.copyOf(ev.types()));
                if (ts.startWorldDay < 0) ts.startWorldDay = ev.worldDay();
                state.stageProgress.put(e.id(), ts.recordedSpeciesTypes.size());
                return ts.recordedSpeciesTypes.size() >= 3;
            }
            return false;
        }
        if (stageIdx == 1) {
            if (!isObs || ev.speciesId().isBlank()) return false;
            if (!ChronicleManager.matchesBiome("forest", ev.biomeCategory()) || !"night".equals(ev.timeOfDay())) return false;
            boolean changed = false;
            if (ts.recordedSpeciesTypes.containsKey(ev.speciesId()) && !ts.stageHits.contains("noted")) {
                ts.stageHits.add("noted");
                ts.slotRecords.put("noted_night", ev.speciesId());
                changed = true;
            } else if (ev.types().contains("ghost") && !ev.speciesId().equals(ts.slotRecords.get("noted_night"))
                    && !ts.stageHits.contains("ghost")) {
                ts.stageHits.add("ghost");
                changed = true;
            }
            if (changed) {
                state.stageProgress.put(e.id(), ts.stageHits.size());
                return ts.stageHits.size() >= 2;
            }
            return false;
        }
        // Stage 3: During morning (dawn), 2 distinct Flying observations + 1 capture. If morning closes -> reset ONLY Stage 3.
        if (!"dawn".equals(ev.timeOfDay())) {
            if (!ts.stageHits.isEmpty()) {
                ts.resetCurrentStageOnly("morning_window_closed");
                state.stageProgress.put(e.id(), 0);
            }
            return false;
        }
        if (!isObs || ev.speciesId().isBlank()) return false;
        boolean changed = false;
        if (ev.types().contains("flying")) {
            long flyCount = ts.stageHits.stream().filter(s -> s.startsWith("fly:")).count();
            if (flyCount < 2 && ts.stageHits.add("fly:" + ev.speciesId())) changed = true;
        }
        if ("capture".equals(ev.kind()) && ts.stageHits.add("cap:1")) {
            changed = true;
        }
        if (changed) {
            state.stageProgress.put(e.id(), Math.min(3, ts.stageHits.size()));
            return ts.stageHits.stream().filter(s -> s.startsWith("fly:")).count() >= 2
                && ts.stageHits.contains("cap:1");
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // 03. HOENN — Cielo y Caldera (Coast vs Arid Contrast)
    // -------------------------------------------------------------------------

    private static ActionResult handleHoennAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 0) return new ActionResult(false, false, "stage_mismatch");
        long waterCoast = ts.stageHits.stream().filter(s -> s.startsWith("wc:")).count();
        long groundArid = ts.stageHits.stream().filter(s -> s.startsWith("ga:")).count();
        if (waterCoast < 2 || groundArid < 2) {
            ts.lastFeedbackCode = "hoenn_need_observations_first";
            return new ActionResult(true, false, "hoenn_need_observations_first");
        }
        List<PartyMember> picked = findDistinctRoleMembers(party, List.of("water", "ground"), false);
        if (picked == null) {
            ts.lastFeedbackCode = "need_water_ground";
            return new ActionResult(true, false, "need_water_ground");
        }
        ts.lockedUuids.clear();
        ts.lockedRoles.clear();
        ts.lockedUuids.add(picked.get(0).uuid());
        ts.lockedUuids.add(picked.get(1).uuid());
        ts.lockedRoles.put("water", picked.get(0).uuid());
        ts.lockedRoles.put("ground", picked.get(1).uuid());
        state.stageIndex.put(e.id(), 1);
        state.stageProgress.put(e.id(), 0);
        ts.stageHits.clear();
        ts.lastFeedbackCode = "pair_locked";
        return new ActionResult(true, true, "pair_locked");
    }

    private static boolean evalHoenn(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        // Optional weather marks can be earned during any stage!
        if (isObservation(ev.kind()) && !ev.speciesId().isBlank()) {
            if (isCoast(ev.biomeCategory()) && ("rain".equals(ev.weather()) || "thunder".equals(ev.weather()))) {
                ts.optionalMarks.add("rain_coast");
            }
            if (isArid(ev.biomeCategory()) && "clear".equals(ev.weather())) {
                ts.optionalMarks.add("clear_arid");
            }
        }

        if (stageIdx == 0) {
            if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return false;
            boolean changed = false;
            if (isCoast(ev.biomeCategory()) && ev.types().contains("water")
                    && ts.stageHits.stream().filter(s -> s.startsWith("wc:")).count() < 2) {
                changed |= ts.stageHits.add("wc:" + ev.speciesId());
            }
            if (isArid(ev.biomeCategory()) && ev.types().contains("ground")
                    && ts.stageHits.stream().filter(s -> s.startsWith("ga:")).count() < 2) {
                changed |= ts.stageHits.add("ga:" + ev.speciesId());
            }
            if (changed) {
                state.stageProgress.put(e.id(), ts.stageHits.size());
                // Auto-lock partner pair immediately if player already has Water + Ground in party!
                long wc = ts.stageHits.stream().filter(s -> s.startsWith("wc:")).count();
                long ga = ts.stageHits.stream().filter(s -> s.startsWith("ga:")).count();
                if (wc >= 2 && ga >= 2) {
                    List<PartyMember> picked = findDistinctRoleMembers(ev.party(), List.of("water", "ground"), false);
                    if (picked != null) {
                        ts.lockedUuids.clear();
                        ts.lockedRoles.clear();
                        ts.lockedUuids.add(picked.get(0).uuid());
                        ts.lockedUuids.add(picked.get(1).uuid());
                        ts.lockedRoles.put("water", picked.get(0).uuid());
                        ts.lockedRoles.put("ground", picked.get(1).uuid());
                        return true;
                    }
                }
            }
            return false;
        }
        if (stageIdx == 1) {
            if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return false;
            String waterUuid = ts.lockedRoles.getOrDefault("water", "");
            String groundUuid = ts.lockedRoles.getOrDefault("ground", "");
            boolean changed = false;
            if (isCoast(ev.biomeCategory()) && partyContainsUuid(ev.party(), groundUuid)
                    && !ts.stageHits.contains("coast_done") && !ev.speciesId().equals(ts.slotRecords.get("arid_sp"))) {
                ts.stageHits.add("coast_done");
                ts.slotRecords.put("coast_sp", ev.speciesId());
                changed = true;
            }
            if (isArid(ev.biomeCategory()) && partyContainsUuid(ev.party(), waterUuid)
                    && !ts.stageHits.contains("arid_done") && !ev.speciesId().equals(ts.slotRecords.get("coast_sp"))) {
                ts.stageHits.add("arid_done");
                ts.slotRecords.put("arid_sp", ev.speciesId());
                changed = true;
            }
            if (changed) {
                state.stageProgress.put(e.id(), ts.stageHits.size());
                return ts.stageHits.size() >= 2;
            }
            return false;
        }
        // Stage 3: In mountain, capture 1 Flying + 1 Rock without removing locked pair. Changing pair resets ONLY Stage 3!
        if (!"capture".equals(ev.kind()) || ev.speciesId().isBlank()) return false;
        if (!ChronicleManager.matchesBiome("mountain", ev.biomeCategory())) return false;
        if (!partyContainsAllUuids(ev.party(), ts.lockedUuids)) {
            if (!ts.stageHits.isEmpty()) {
                ts.resetCurrentStageOnly("hoenn_pair_changed");
                state.stageProgress.put(e.id(), 0);
            } else {
                ts.lastFeedbackCode = "hoenn_bring_locked_pair";
            }
            return false;
        }
        boolean changed = false;
        if (ev.types().contains("flying") && !ts.stageHits.contains("fly")) {
            ts.stageHits.add("fly");
            changed = true;
        } else if (ev.types().contains("rock") && !ts.stageHits.contains("rock")) {
            ts.stageHits.add("rock");
            changed = true;
        }
        if (changed) {
            state.stageProgress.put(e.id(), ts.stageHits.size());
            return ts.stageHits.size() >= 2;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // 04. SINNOH — Flauta y Distorsión (Clues & Reverse Path)
    // -------------------------------------------------------------------------

    private static ActionResult handleSinnohAction(ChronicleState state, Entry e, TrialState ts,
                                                   int stageIdx, String action, String arg) {
        if (!"pick_move_type".equals(action) || stageIdx != 1 || arg == null) {
            return new ActionResult(false, false, "stage_mismatch");
        }
        // arg format: "river:electric" | "cave:water" | "mountain:ice"
        String[] parts = arg.split(":");
        if (parts.length != 2) return new ActionResult(false, false, "bad_arg");
        String slot = parts[0].toLowerCase(Locale.ROOT);
        String moveType = parts[1].toLowerCase(Locale.ROOT);
        if (!ts.slotRecords.containsKey(slot) || !TypeChart.isValidType(moveType)) {
            return new ActionResult(false, false, "bad_arg");
        }
        String sp = ts.slotRecords.get(slot);
        List<String> defTypes = ts.recordedSpeciesTypes.getOrDefault(sp, List.of());
        if (!TypeChart.isSuperEffective(moveType, new LinkedHashSet<>(defTypes))) {
            ts.lastFeedbackCode = "not_super_effective";
            return new ActionResult(true, false, "not_super_effective");
        }
        ts.selections.put(slot, moveType);
        state.stageProgress.put(e.id(), ts.selections.size());
        if (ts.selections.size() >= 3) {
            state.stageIndex.put(e.id(), 2);
            state.stageProgress.put(e.id(), 0);
            ts.sequence.clear();
            ts.lastFeedbackCode = "sinnoh_moves_validated";
            return new ActionResult(true, true, "sinnoh_moves_validated");
        }
        ts.lastFeedbackCode = "sinnoh_move_ok";
        return new ActionResult(true, true, "sinnoh_move_ok");
    }

    private static boolean evalSinnoh(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) {
            if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return false;
            if (ts.recordedSpeciesTypes.containsKey(ev.speciesId())) return false;
            String slot = null;
            if (!ts.slotRecords.containsKey("river") && ChronicleManager.matchesBiome("river", ev.biomeCategory())) slot = "river";
            else if (!ts.slotRecords.containsKey("cave") && ChronicleManager.matchesBiome("cave", ev.biomeCategory())) slot = "cave";
            else if (!ts.slotRecords.containsKey("mountain") && ChronicleManager.matchesBiome("mountain", ev.biomeCategory())) slot = "mountain";
            if (slot == null) return false;
            ts.slotRecords.put(slot, ev.speciesId());
            ts.recordedSpeciesTypes.put(ev.speciesId(), List.copyOf(ev.types()));
            state.stageProgress.put(e.id(), ts.slotRecords.size());
            return ts.slotRecords.size() >= 3;
        }
        if (stageIdx == 1) return false; // Interactive type validation in Atlas panel
        // Stage 3: Return in strict reverse order: mountain -> cave -> river, landing a super-effective hit on a listed species!
        if (!"victory".equals(ev.kind()) && !"super_effective".equals(ev.kind())) return false;
        boolean seHit = ev.superEffectiveHit() || "super_effective".equals(ev.kind());
        if (!seHit) return false;
        if (!ts.recordedSpeciesTypes.containsKey(ev.speciesId())) return false;
        String[] reverseOrder = {"mountain", "cave", "river"};
        String expectedHabitat = reverseOrder[Math.min(2, ts.sequence.size())];
        if (ChronicleManager.matchesBiome(expectedHabitat, ev.biomeCategory())) {
            ts.sequence.add(expectedHabitat);
            state.stageProgress.put(e.id(), ts.sequence.size());
            return ts.sequence.size() >= 3;
        }
        // If player landed a super-effective hit on a listed species in the WRONG one of the 3 habitats -> reset ONLY Stage 3!
        for (String hab : reverseOrder) {
            if (!hab.equals(expectedHabitat) && ChronicleManager.matchesBiome(hab, ev.biomeCategory())) {
                ts.resetCurrentStageOnly("sinnoh_wrong_reverse_order");
                state.stageProgress.put(e.id(), 0);
                break;
            }
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // 05. TESELIA — Espadas y Dragones (Type Strategy)
    // -------------------------------------------------------------------------

    private static ActionResult handleUnovaAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 0) return new ActionResult(false, false, "stage_mismatch");
        List<PartyMember> picked = findDistinctRoleMembers(party, List.of("fighting", "steel", "grass"), true);
        if (picked == null) {
            ts.lastFeedbackCode = "need_fighting_steel_grass";
            return new ActionResult(true, false, "need_fighting_steel_grass");
        }
        ts.lockedUuids.clear();
        ts.lockedSpecies.clear();
        for (PartyMember m : picked) {
            ts.lockedUuids.add(m.uuid());
            ts.lockedSpecies.add(m.speciesId());
        }
        state.stageIndex.put(e.id(), 1);
        state.stageProgress.put(e.id(), 0);
        ts.lastFeedbackCode = "team_locked";
        return new ActionResult(true, true, "team_locked");
    }

    private static boolean evalUnova(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) return false;
        if (stageIdx == 1) {
            boolean se = ev.superEffectiveHit() || "super_effective".equals(ev.kind());
            if (!se || ev.speciesId().isBlank()) return false;
            String actor = firstMatchingUuid(ev.actorUuid(), ev.participatedUuids(), ts.lockedUuids);
            if (actor == null) return false;
            if (ts.stageHits.contains("u:" + actor) || ts.stageHits.contains("sp:" + ev.speciesId())) return false;
            ts.stageHits.add("u:" + actor);
            ts.stageHits.add("sp:" + ev.speciesId());
            int hits = (int) ts.stageHits.stream().filter(s -> s.startsWith("u:")).count();
            state.stageProgress.put(e.id(), hits);
            return hits >= 3;
        }
        // Stage 3: Defeat 3 opponents of level >= playerActiveLevel without repeating finishing move type.
        if ("defeat".equals(ev.kind())) {
            ts.resetCurrentStageOnly("battle_defeat_reset");
            ts.optionalMarks.clear();
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (!"victory".equals(ev.kind()) || ev.finishingMoveType().isBlank() || !ev.battleWon()) return false;
        if (!ev.battleId().isBlank() && ts.stageHits.contains("b:" + ev.battleId())) return false;
        if (ev.opponentLevel() < ev.playerActiveLevel()) {
            ts.lastFeedbackCode = "opponent_level_too_low";
            return false;
        }
        String moveType = ev.finishingMoveType();
        if (ts.stageHits.contains("mt:" + moveType)) {
            ts.resetCurrentStageOnly("unova_repeated_move_type");
            ts.optionalMarks.clear();
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (!ev.battleId().isBlank()) ts.stageHits.add("b:" + ev.battleId());
        ts.stageHits.add("mt:" + moveType);
        if (!ev.finisherUuid().isBlank() && ts.lockedUuids.contains(ev.finisherUuid())) {
            ts.optionalMarks.add(ev.finisherUuid());
        }
        int count = (int) ts.stageHits.stream().filter(s -> s.startsWith("mt:")).count();
        state.stageProgress.put(e.id(), count);
        return count >= 3;
    }

    // -------------------------------------------------------------------------
    // 06. KALOS — Cristales y Biodiversidad (Dual-Type Diversity)
    // -------------------------------------------------------------------------

    private static ActionResult handleKalosAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, String arg) {
        if (!"toggle_dual".equals(action) || stageIdx != 1 || arg == null) {
            return new ActionResult(false, false, "stage_mismatch");
        }
        if (!ts.recordedSpeciesTypes.containsKey(arg)) return new ActionResult(false, false, "unknown_species");
        if (ts.selections.containsKey(arg)) {
            ts.selections.remove(arg);
        } else {
            if (ts.selections.size() >= 3) {
                ts.lastFeedbackCode = "kalos_max_three";
                return new ActionResult(true, false, "kalos_max_three");
            }
            ts.selections.put(arg, "1");
        }
        // Check if 3 chosen species sum to 6 unique types!
        Set<String> combined = new LinkedHashSet<>();
        for (String sp : ts.selections.keySet()) {
            combined.addAll(ts.recordedSpeciesTypes.getOrDefault(sp, List.of()));
        }
        state.stageProgress.put(e.id(), combined.size());
        if (ts.selections.size() == 3) {
            if (combined.size() >= 6) {
                ts.lockedSpecies.clear();
                ts.lockedSpecies.addAll(ts.selections.keySet());
                ts.optionalMarks.clear();
                ts.optionalMarks.addAll(combined); // start with the 6 base types
                state.stageIndex.put(e.id(), 2);
                state.stageProgress.put(e.id(), 6);
                ts.lastFeedbackCode = "kalos_six_types_ok";
                return new ActionResult(true, true, "kalos_six_types_ok");
            } else {
                ts.lastFeedbackCode = "kalos_types_overlap";
                return new ActionResult(true, false, "kalos_types_overlap");
            }
        }
        return new ActionResult(true, true, "kalos_toggled");
    }

    private static boolean evalKalos(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return false;
        if (stageIdx <= 1) {
            // Stage 1 (and Stage 2 sample expansion!): dual-type species in forest, meadow, or cave.
            if (ev.types().size() < 2) return false;
            String hab = null;
            if (ChronicleManager.matchesBiome("forest", ev.biomeCategory())) hab = "forest";
            else if (ChronicleManager.matchesBiome("meadow", ev.biomeCategory())) hab = "meadow";
            else if (ChronicleManager.matchesBiome("cave", ev.biomeCategory())) hab = "cave";
            if (hab == null) return false;
            if (!ts.recordedSpeciesTypes.containsKey(ev.speciesId())) {
                ts.recordedSpeciesTypes.put(ev.speciesId(), List.copyOf(ev.types()));
                ts.stageHits.add("hab:" + hab);
                if (stageIdx == 0) {
                    state.stageProgress.put(e.id(), Math.min(6, ts.recordedSpeciesTypes.size()));
                    return ts.recordedSpeciesTypes.size() >= 6
                        && ts.stageHits.contains("hab:forest")
                        && ts.stageHits.contains("hab:meadow")
                        && ts.stageHits.contains("hab:cave");
                }
            }
            return false;
        }
        // Stage 3: Hold the 3 chosen species (covering 6 types) in party & register 3 more species,
        // each adding >= 1 new type until reaching 9 distinct types (optional: 12 types with those 6 species!).
        if (!partyCoversTypes(ev.party(), ts.lockedSpecies, ts.recordedSpeciesTypes)) {
            ts.lastFeedbackCode = "kalos_bring_trio";
            return false;
        }
        if (ts.lockedSpecies.contains(ev.speciesId()) || ts.stageHits.contains("s3:" + ev.speciesId())) return false;
        Set<String> covered = new LinkedHashSet<>(ts.optionalMarks);
        boolean addsNew = false;
        for (String t : ev.types()) {
            if (!covered.contains(t)) {
                addsNew = true;
                break;
            }
        }
        if (!addsNew) return false;
        ts.stageHits.add("s3:" + ev.speciesId());
        ts.optionalMarks.addAll(ev.types());
        state.stageProgress.put(e.id(), Math.min(9, ts.optionalMarks.size()));
        int addedSpecies = (int) ts.stageHits.stream().filter(s -> s.startsWith("s3:")).count();
        return addedSpecies >= 3 && ts.optionalMarks.size() >= 9;
    }

    // -------------------------------------------------------------------------
    // 07. ALOLA — Islas y Grietas (Day & Night Pairs)
    // -------------------------------------------------------------------------

    private static ActionResult handleAlolaAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 1) return new ActionResult(false, false, "stage_mismatch");
        // Verify party has 4 members matching the 4 recorded species (coast_day, coast_night, other_day, other_night)
        String[] keys = {"coast_day", "coast_night", "other_day", "other_night"};
        List<String> uuids = new ArrayList<>();
        Map<String, String> oppositeByUuid = new LinkedHashMap<>();
        for (String k : keys) {
            String sp = ts.slotRecords.get(k);
            if (sp == null) return new ActionResult(false, false, "alola_incomplete_records");
            PartyMember match = party.stream()
                .filter(m -> sp.equals(m.speciesId()) && !uuids.contains(m.uuid()))
                .findFirst().orElse(null);
            if (match == null) {
                ts.lastFeedbackCode = "alola_missing_four_species";
                return new ActionResult(true, false, "alola_missing_four_species");
            }
            uuids.add(match.uuid());
            oppositeByUuid.put(match.uuid(), k.endsWith("_day") ? "night" : "day");
        }
        ts.lockedUuids.clear();
        ts.lockedUuids.addAll(uuids);
        ts.lockedRoles.clear();
        ts.lockedRoles.putAll(oppositeByUuid);
        state.stageIndex.put(e.id(), 2);
        state.stageProgress.put(e.id(), 0);
        ts.stageHits.clear();
        ts.stage3StartWorldDay = -1L;
        ts.lastFeedbackCode = "alola_pairs_ready";
        return new ActionResult(true, true, "alola_pairs_ready");
    }

    private static boolean evalAlola(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) {
            if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return false;
            if (ts.slotRecords.containsValue(ev.speciesId())) return false;
            boolean day = "day".equals(ev.timeOfDay()) || "dawn".equals(ev.timeOfDay());
            boolean night = "night".equals(ev.timeOfDay()) || "dusk".equals(ev.timeOfDay());
            if (!day && !night) return false;
            String key = null;
            if (isCoast(ev.biomeCategory())) {
                key = day ? "coast_day" : "coast_night";
            } else if (!ev.biomeCategory().isBlank()) {
                key = day ? "other_day" : "other_night";
            }
            if (key == null || ts.slotRecords.containsKey(key)) return false;
            ts.slotRecords.put(key, ev.speciesId());
            state.stageProgress.put(e.id(), ts.slotRecords.size());
            return ts.slotRecords.size() >= 4;
        }
        if (stageIdx == 1) return false; // Player pairs & locks the 4 species in Atlas panel
        // Stage 3: Win 1 duel with each of the 4 specimens in the OPPOSITE time slot. Each valid win stays saved!
        if (!"victory".equals(ev.kind())) return false;
        String winner = firstMatchingUuid(ev.finisherUuid(), ev.participatedUuids(), ts.lockedUuids);
        if (winner == null || ts.stageHits.contains(winner)) return false;
        String neededSlot = ts.lockedRoles.getOrDefault(winner, "");
        boolean matchesTime = ("day".equals(neededSlot) && ("day".equals(ev.timeOfDay()) || "dawn".equals(ev.timeOfDay())))
            || ("night".equals(neededSlot) && ("night".equals(ev.timeOfDay()) || "dusk".equals(ev.timeOfDay())));
        if (!matchesTime) return false;
        if (ts.stage3StartWorldDay < 0) ts.stage3StartWorldDay = ev.worldDay();
        ts.stageHits.add(winner);
        state.stageProgress.put(e.id(), ts.stageHits.size());
        return ts.stageHits.size() >= 4;
    }

    // -------------------------------------------------------------------------
    // 08. GALAR — Corona y Vestigios (Limited-Team Streak)
    // -------------------------------------------------------------------------

    private static ActionResult handleGalarAction(ChronicleState state, Entry e, TrialState ts,
                                                  int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 0) return new ActionResult(false, false, "stage_mismatch");
        List<PartyMember> pair = findDistinctRoleMembers(party, List.of("steel", "fighting"), false);
        if (pair == null || party.size() < 3) {
            ts.lastFeedbackCode = "need_steel_fighting_third";
            return new ActionResult(true, false, "need_steel_fighting_third");
        }
        PartyMember third = party.stream()
            .filter(m -> !m.uuid().equals(pair.get(0).uuid()) && !m.uuid().equals(pair.get(1).uuid()))
            .findFirst().orElse(null);
        if (third == null) return new ActionResult(true, false, "need_steel_fighting_third");
        ts.lockedUuids.clear();
        ts.lockedSpecies.clear();
        for (PartyMember m : List.of(pair.get(0), pair.get(1), third)) {
            ts.lockedUuids.add(m.uuid());
            ts.lockedSpecies.add(m.speciesId());
        }
        state.stageIndex.put(e.id(), 1);
        state.stageProgress.put(e.id(), 0);
        ts.lastFeedbackCode = "team_locked";
        return new ActionResult(true, true, "team_locked");
    }

    private static boolean evalGalar(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) return false;
        if (stageIdx == 1) {
            if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank()) return false;
            if (ev.opponentLevel() < ev.playerActiveLevel()) return false;
            String winner = firstMatchingUuid(ev.finisherUuid(), ev.participatedUuids(), ts.lockedUuids);
            if (winner == null) return false;
            if (ts.stageHits.contains("u:" + winner) || ts.stageHits.contains("sp:" + ev.speciesId())) return false;
            ts.stageHits.add("u:" + winner);
            ts.stageHits.add("sp:" + ev.speciesId());
            int count = (int) ts.stageHits.stream().filter(s -> s.startsWith("u:")).count();
            state.stageProgress.put(e.id(), count);
            return count >= 3;
        }
        // Stage 3: 5 consecutive BATTLES won vs 5 distinct species of level >= playerActiveLevel using ONLY locked trio!
        if ("defeat".equals(ev.kind())) {
            ts.resetCurrentStageOnly("galar_streak_broken");
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank() || !ev.battleWon()) return false;
        if (!ev.battleId().isBlank() && ts.stageHits.contains("b:" + ev.battleId())) return false;
        // Verify no outsider participated
        for (String u : ev.participatedUuids()) {
            if (!ts.lockedUuids.contains(u)) {
                ts.lastFeedbackCode = "galar_only_locked_trio";
                return false;
            }
        }
        if (ev.participatedUuids().isEmpty() && !ts.lockedUuids.contains(ev.finisherUuid())) return false;
        if (ev.opponentLevel() < ev.playerActiveLevel()) {
            ts.lastFeedbackCode = "opponent_level_too_low";
            return false;
        }
        if (ts.stageHits.contains("sp:" + ev.speciesId())) return false;
        if (ev.anyPlayerFainted()) ts.optionalFailed = true;
        if (!ev.battleId().isBlank()) ts.stageHits.add("b:" + ev.battleId());
        ts.stageHits.add("sp:" + ev.speciesId());
        int wins = (int) ts.stageHits.stream().filter(s -> s.startsWith("sp:")).count();
        state.stageProgress.put(e.id(), wins);
        return wins >= 5;
    }

    // -------------------------------------------------------------------------
    // 09. PALDEA — Santuarios y Cráter (Habitat Deduction)
    // -------------------------------------------------------------------------

    private static ActionResult handlePaldeaAction(ChronicleState state, Entry e, TrialState ts,
                                                   int stageIdx, String action, String arg) {
        if ("confirm_clues".equals(action) && stageIdx == 0) {
            state.stageIndex.put(e.id(), 1);
            state.stageProgress.put(e.id(), 0);
            ts.lastFeedbackCode = "paldea_clues_ready";
            return new ActionResult(true, true, "paldea_clues_ready");
        }
        if ("deduce".equals(action) && stageIdx == 2 && arg != null) {
            String target = paldeaDeductionTarget(ts);
            if (arg.equals(target)) {
                ts.selections.put("deduced", arg);
                state.stageProgress.put(e.id(), 1);
                ts.lastFeedbackCode = "paldea_deduction_correct";
                return new ActionResult(true, true, "paldea_deduction_correct");
            } else {
                ts.wrongDeductions++;
                ts.optionalFailed = true;
                ts.selections.remove("deduced");
                state.stageProgress.put(e.id(), 0);
                ts.lastFeedbackCode = "paldea_deduction_wrong";
                return new ActionResult(true, false, "paldea_deduction_wrong");
            }
        }
        return new ActionResult(false, false, "stage_mismatch");
    }

    /** Deterministic 5th clue constructed from the player's own 4 recorded species (picks the slot with highest type diversity or Clue B). */
    public static String paldeaDeductionTarget(TrialState ts) {
        if (ts == null) return "";
        // Deterministic rule shown clearly to player: among the 4 species, choose the one from the cold/night clue (clue_b)
        // if it has >=2 types, otherwise the first dual-type species in order A..D, else clue_b.
        for (String slot : List.of("clue_b", "clue_d", "clue_c", "clue_a")) {
            String sp = ts.slotRecords.get(slot);
            if (sp != null && ts.recordedSpeciesTypes.getOrDefault(sp, List.of()).size() >= 2) {
                return sp;
            }
        }
        return ts.slotRecords.getOrDefault("clue_b", ts.slotRecords.values().stream().findFirst().orElse(""));
    }

    private static boolean evalPaldea(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) {
            // Auto-advance Stage 1 as soon as player registers their first matching clue OR presses Confirm Clues!
            String matched = matchPaldeaClue(ts, ev);
            if (matched != null) {
                ts.slotRecords.put(matched, ev.speciesId());
                ts.recordedSpeciesTypes.put(ev.speciesId(), List.copyOf(ev.types()));
                state.stageIndex.put(e.id(), 1);
                state.stageProgress.put(e.id(), 1);
                return false;
            }
            return false;
        }
        if (stageIdx == 1) {
            String matched = matchPaldeaClue(ts, ev);
            if (matched == null) return false;
            ts.slotRecords.put(matched, ev.speciesId());
            ts.recordedSpeciesTypes.put(ev.speciesId(), List.copyOf(ev.types()));
            state.stageProgress.put(e.id(), ts.slotRecords.size());
            return ts.slotRecords.size() >= 4;
        }
        // Stage 3: After correct deduction, capture another specimen of that deduced species!
        String deduced = ts.selections.getOrDefault("deduced", "");
        if (deduced.isBlank() || !"capture".equals(ev.kind())) return false;
        if (deduced.equals(ev.speciesId())) {
            state.stageProgress.put(e.id(), 2);
            return true;
        }
        return false;
    }

    private static String matchPaldeaClue(TrialState ts, Event ev) {
        if (!isObservation(ev.kind()) || ev.speciesId().isBlank()) return null;
        if (ts.slotRecords.containsValue(ev.speciesId())) return null;
        boolean day = "day".equals(ev.timeOfDay()) || "dawn".equals(ev.timeOfDay());
        boolean night = "night".equals(ev.timeOfDay()) || "dusk".equals(ev.timeOfDay());
        if (!ts.slotRecords.containsKey("clue_a") && day
                && ChronicleManager.matchesBiome("forest", ev.biomeCategory())
                && (ev.types().contains("grass") || ev.types().contains("bug"))) return "clue_a";
        if (!ts.slotRecords.containsKey("clue_b") && night
                && (ChronicleManager.matchesBiome("snowy", ev.biomeCategory()) || ChronicleManager.matchesBiome("river", ev.biomeCategory()))
                && (ev.types().contains("ice") || ev.types().contains("water"))) return "clue_b";
        if (!ts.slotRecords.containsKey("clue_c") && day
                && (ChronicleManager.matchesBiome("cave", ev.biomeCategory()) || isArid(ev.biomeCategory()))
                && (ev.types().contains("ground") || ev.types().contains("rock"))) return "clue_c";
        if (!ts.slotRecords.containsKey("clue_d") && night
                && (ChronicleManager.matchesBiome("mountain", ev.biomeCategory()) || isArid(ev.biomeCategory()))
                && (ev.types().contains("fire") || ev.types().contains("dark"))) return "clue_d";
        return null;
    }

    // -------------------------------------------------------------------------
    // 10. PARADOJA — Pasado y Futuro (Comparison & Final Relay)
    // -------------------------------------------------------------------------

    private static ActionResult handleParadoxAction(ChronicleState state, Entry e, TrialState ts,
                                                    int stageIdx, String action, List<PartyMember> party) {
        if (!"lock_team".equals(action) || stageIdx != 0) return new ActionResult(false, false, "stage_mismatch");
        // Allow locking all 3 pairs at once (6 party members) OR incrementally pair by pair!
        String[][] pairs = {{"p1", "ground", "steel"}, {"p2", "fire", "electric"}, {"p3", "dragon", "fairy"}};
        Set<String> usedSpecies = new HashSet<>(ts.lockedSpecies);
        Set<String> usedUuids = new HashSet<>(ts.lockedUuids);
        int newlyLocked = 0;
        for (String[] def : pairs) {
            if (ts.lockedRoles.containsKey(def[0] + "_past")) continue;
            List<PartyMember> avail = party.stream()
                .filter(m -> !usedUuids.contains(m.uuid()) && !usedSpecies.contains(m.speciesId()))
                .toList();
            List<PartyMember> pair = findDistinctRoleMembers(avail, List.of(def[1], def[2]), true);
            if (pair != null) {
                ts.lockedRoles.put(def[0] + "_past", pair.get(0).uuid());
                ts.lockedRoles.put(def[0] + "_future", pair.get(1).uuid());
                ts.lockedUuids.add(pair.get(0).uuid());
                ts.lockedUuids.add(pair.get(1).uuid());
                ts.lockedSpecies.add(pair.get(0).speciesId());
                ts.lockedSpecies.add(pair.get(1).speciesId());
                usedUuids.add(pair.get(0).uuid());
                usedUuids.add(pair.get(1).uuid());
                usedSpecies.add(pair.get(0).speciesId());
                usedSpecies.add(pair.get(1).speciesId());
                newlyLocked++;
            }
        }
        int totalPairs = ts.lockedRoles.size() / 2;
        state.stageProgress.put(e.id(), totalPairs);
        if (totalPairs >= 3) {
            state.stageIndex.put(e.id(), 1);
            state.stageProgress.put(e.id(), 0);
            ts.lastFeedbackCode = "paradox_pairs_locked";
            return new ActionResult(true, true, "paradox_pairs_locked");
        }
        if (newlyLocked > 0) {
            ts.lastFeedbackCode = "paradox_pair_added";
            return new ActionResult(true, true, "paradox_pair_added");
        }
        ts.lastFeedbackCode = "paradox_need_pairs";
        return new ActionResult(true, false, "paradox_need_pairs");
    }

    private static boolean evalParadox(ChronicleState state, Entry e, TrialState ts, int stageIdx, Event ev) {
        if (stageIdx == 0) return false;
        if (stageIdx == 1) {
            if (!"victory".equals(ev.kind())) return false;
            boolean changed = false;
            for (String p : List.of("p1", "p2", "p3")) {
                if (ts.stageHits.contains(p)) continue;
                String pastU = ts.lockedRoles.getOrDefault(p + "_past", "");
                String futU = ts.lockedRoles.getOrDefault(p + "_future", "");
                if (!pastU.isBlank() && !futU.isBlank()
                        && ev.participatedUuids().contains(pastU)
                        && ev.participatedUuids().contains(futU)) {
                    ts.stageHits.add(p);
                    changed = true;
                }
            }
            if (changed) {
                state.stageProgress.put(e.id(), ts.stageHits.size());
                return ts.stageHits.size() >= 3;
            }
            return false;
        }
        // Stage 3: 6 duels vs 6 distinct species, strictly alternating Past -> Future -> Past -> Future -> Past -> Future,
        // each of the 6 locked companions closing 1 victory! Defeat resets ONLY Stage 3.
        if ("defeat".equals(ev.kind())) {
            ts.resetCurrentStageOnly("paradox_relay_reset");
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank() || !ev.battleWon()) return false;
        if (!ev.battleId().isBlank() && ts.stageHits.contains("b:" + ev.battleId())) return false;
        if (ts.stageHits.contains("sp:" + ev.speciesId())) return false;
        String finisher = ev.finisherUuid();
        if (finisher.isBlank() || !ts.lockedUuids.contains(finisher) || ts.stageHits.contains("u:" + finisher)) {
            return false;
        }
        boolean expectPast = (ts.sequence.size() % 2) == 0;
        boolean finisherIsPast = isParadoxRole(ts, finisher, "_past");
        if (finisherIsPast != expectPast) {
            ts.resetCurrentStageOnly("paradox_wrong_era_order");
            state.stageProgress.put(e.id(), 0);
            return false;
        }
        if (ev.anyPlayerFainted()) ts.optionalFailed = true;
        if (!ev.battleId().isBlank()) ts.stageHits.add("b:" + ev.battleId());
        ts.sequence.add(finisher);
        ts.stageHits.add("u:" + finisher);
        ts.stageHits.add("sp:" + ev.speciesId());
        state.stageProgress.put(e.id(), ts.sequence.size());
        return ts.sequence.size() >= 6;
    }

    private static boolean isParadoxRole(TrialState ts, String uuid, String suffix) {
        for (var en : ts.lockedRoles.entrySet()) {
            if (en.getKey().endsWith(suffix) && uuid.equals(en.getValue())) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Helpers (pure, allocation-light, server-authoritative)
    // -------------------------------------------------------------------------

    private static boolean isObservation(String kind) {
        return "capture".equals(kind) || "scan".equals(kind) || "victory".equals(kind);
    }

    private static boolean isCoast(String biome) {
        return ChronicleManager.matchesBiome("beach", biome) || ChronicleManager.matchesBiome("ocean", biome);
    }

    private static boolean isArid(String biome) {
        return ChronicleManager.matchesBiome("badlands", biome);
    }

    private static boolean partyContainsUuid(List<PartyMember> party, String uuid) {
        if (uuid == null || uuid.isBlank() || party == null) return false;
        for (PartyMember m : party) if (uuid.equals(m.uuid())) return true;
        return false;
    }

    private static boolean partyContainsAllUuids(List<PartyMember> party, List<String> uuids) {
        if (uuids == null || uuids.isEmpty()) return false;
        for (String u : uuids) if (!partyContainsUuid(party, u)) return false;
        return true;
    }

    private static boolean partyCoversTypes(List<PartyMember> party, List<String> lockedSpecies,
                                            Map<String, List<String>> recordedTypes) {
        if (party == null || lockedSpecies == null || lockedSpecies.size() < 3) return false;
        Set<String> partySpecies = new HashSet<>();
        for (PartyMember m : party) partySpecies.add(m.speciesId());
        for (String sp : lockedSpecies) {
            if (!partySpecies.contains(sp)) return false;
        }
        return true;
    }

    private static boolean containsAny(Set<String> a, List<String> b) {
        if (a == null || b == null) return false;
        for (String s : b) if (a.contains(s)) return true;
        return false;
    }

    private static String firstMatchingUuid(String primary, Set<String> participated, List<String> locked) {
        if (primary != null && !primary.isBlank() && locked.contains(primary)) return primary;
        if (participated != null) {
            for (String u : participated) if (locked.contains(u)) return u;
        }
        return null;
    }

    /** Backtracking matcher: assigns distinct party members (and distinct species) to required elemental types. */
    private static List<PartyMember> findDistinctRoleMembers(List<PartyMember> party, List<String> roles, boolean distinctSpecies) {
        if (party == null || party.size() < roles.size()) return null;
        PartyMember[] chosen = new PartyMember[roles.size()];
        if (backtrackMatch(party, roles, 0, chosen, new HashSet<>(), new HashSet<>(), distinctSpecies)) {
            return Arrays.asList(chosen);
        }
        return null;
    }

    private static boolean backtrackMatch(List<PartyMember> party, List<String> roles, int idx,
                                          PartyMember[] chosen, Set<String> usedUuids, Set<String> usedSpecies,
                                          boolean distinctSpecies) {
        if (idx >= roles.size()) return true;
        String wantedType = roles.get(idx);
        for (PartyMember m : party) {
            if (usedUuids.contains(m.uuid())) continue;
            if (distinctSpecies && usedSpecies.contains(m.speciesId())) continue;
            if (!m.types().contains(wantedType)) continue;
            usedUuids.add(m.uuid());
            usedSpecies.add(m.speciesId());
            chosen[idx] = m;
            if (backtrackMatch(party, roles, idx + 1, chosen, usedUuids, usedSpecies, distinctSpecies)) return true;
            usedUuids.remove(m.uuid());
            usedSpecies.remove(m.speciesId());
        }
        return false;
    }
}

package com.cobbleverse.challenges.echoes140;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Immutable, validated catalog for Daily Quest 1.4.0 — Echoes of the Atlas.
 * Completely independent from the 1,618 protected missions (1,036 rotating + 128 campaign + 294 Codex + 160 Chronicles).
 * Pure Java with zero Minecraft client dependencies for fast, offline JUnit verification.
 */
public final class EchoesCatalog {
    public static final String RESOURCE_PATH = "/data/cobbleverse_challenges/echoes140/echoes_catalog.json";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public record Bilingual(String es, String en) {
        public String get(boolean spanish) {
            return spanish ? (es != null ? es : safe(en)) : (en != null ? en : safe(es));
        }
        private static String safe(String s) { return s == null ? "" : s; }
    }

    public record Stage(String kind, String target, int count, String weather, String timeOfDay, Bilingual desc) {
        public int safeCount() { return Math.max(1, count); }
        public String safeWeather() { return weather == null ? "" : weather; }
        public String safeTime() { return timeOfDay == null ? "" : timeOfDay; }
    }

    public record RewardItem(String id, int count) {}

    public record Reward(int cobbleDollars, List<RewardItem> items, String relicId, String titleId,
                         String customizationId, int researchXp, String specialty) {
        public List<RewardItem> safeItems() { return items == null ? List.of() : items; }
    }

    public record EchoDef(
        String id,
        String region,
        String rarity,        // common | rare | mythic | anomaly
        String triggerKind,   // biome_anomaly | weather | underground | scan | capture | evolve | fossil | shiny | dimension | night
        String triggerTarget, // keyword filter (e.g. "snowy", "thunder", "nether", "any")
        String icon,
        String mysteryId,     // optional linked Regional Mystery
        Bilingual title,
        Bilingual discoveryText,
        Bilingual lore,
        List<Stage> stages,
        Reward reward
    ) {
        public List<Stage> safeStages() { return stages == null ? List.of() : stages; }
    }

    public record ExpeditionDef(
        String id,
        String region,
        String theme,         // ecosystem | weather | fossil | ruins | migration | anomaly | dimension | legendary_trace
        int difficulty,       // 1..5
        int minRank,          // 1..8
        String icon,
        List<String> affinityTypes, // Pokémon types that grant Companion Synergy insight!
        Bilingual title,
        Bilingual briefing,
        Bilingual epilogue,
        List<Stage> fieldRoute,
        List<Stage> deepRoute,
        Reward reward
    ) {
        public List<String> safeAffinityTypes() { return affinityTypes == null ? List.of() : affinityTypes; }
        public List<Stage> stagesFor(String route) {
            if ("deep".equals(route) && deepRoute != null && !deepRoute.isEmpty()) return deepRoute;
            return fieldRoute == null ? List.of() : fieldRoute;
        }
    }

    public record PuzzleDef(
        String id,
        String mysteryId,
        String region,
        List<String> glyphOptions, // 4..6 glyph IDs shown as clickable pixel buttons
        List<String> solution,     // exact 3-glyph ordered sequence
        Bilingual prompt,
        List<Bilingual> hints      // 3 progressive hints (never arbitrary, coherent in ES & EN)
    ) {
        public List<String> safeOptions() { return glyphOptions == null ? List.of() : glyphOptions; }
        public List<String> safeSolution() { return solution == null ? List.of() : solution; }
        public List<Bilingual> safeHints() { return hints == null ? List.of() : hints; }
    }

    public record MysteryDef(
        String id,
        String region,
        String slug,
        String icon,
        String puzzleId,
        String relicId,
        int storyChapterUnlock,
        Bilingual title,
        Bilingual premise,
        Bilingual revelation,
        List<Stage> stages,
        Reward reward
    ) {
        public List<Stage> safeStages() { return stages == null ? List.of() : stages; }
    }

    public record StoryChapterDef(
        int chapter,
        String id,
        int mysteriesRequired,
        int echoesRequired,
        Bilingual title,
        Bilingual excerpt,
        Bilingual secretNote
    ) {}

    public record SpecialtyDef(
        String id,
        String icon,
        Bilingual name,
        Bilingual desc
    ) {}

    public record RankDef(
        int rank,
        String id,
        int xpRequired,
        String icon,
        String unlockCustomizationId,
        Bilingual name,
        Bilingual perk,
        int cobbleDollars
    ) {}

    public record RelicDef(
        String id,
        String region,
        String setId,
        String rarity, // common | rare | epic | mythic
        String icon,
        Bilingual name,
        Bilingual provenance,
        Bilingual lore
    ) {}

    public record RelicSetDef(
        String id,
        List<String> relicIds,
        String rewardCustomizationId,
        Bilingual name,
        Bilingual bonusDesc
    ) {
        public List<String> safeRelicIds() { return relicIds == null ? List.of() : relicIds; }
    }

    public record CustomizationDef(
        String id,
        String category, // frame | backdrop | effect | seal
        boolean defaultUnlocked,
        String icon,
        Bilingual name,
        Bilingual unlockHint
    ) {}

    private static final class RawCatalog {
        int version;
        List<EchoDef> echoes;
        List<ExpeditionDef> expeditions;
        List<MysteryDef> mysteries;
        List<PuzzleDef> puzzles;
        List<StoryChapterDef> storyChapters;
        List<SpecialtyDef> specialties;
        List<RankDef> ranks;
        List<RelicDef> relics;
        List<RelicSetDef> relicSets;
        List<CustomizationDef> customizations;
    }

    private final List<EchoDef> echoes;
    private final Map<String, EchoDef> echoById;
    private final List<ExpeditionDef> expeditions;
    private final Map<String, ExpeditionDef> expeditionById;
    private final List<MysteryDef> mysteries;
    private final Map<String, MysteryDef> mysteryById;
    private final List<PuzzleDef> puzzles;
    private final Map<String, PuzzleDef> puzzleById;
    private final List<StoryChapterDef> storyChapters;
    private final List<SpecialtyDef> specialties;
    private final Map<String, SpecialtyDef> specialtyById;
    private final List<RankDef> ranks;
    private final List<RelicDef> relics;
    private final Map<String, RelicDef> relicById;
    private final List<RelicSetDef> relicSets;
    private final List<CustomizationDef> customizations;
    private final Map<String, CustomizationDef> customizationById;

    private EchoesCatalog(RawCatalog raw) {
        this.echoes = List.copyOf(raw.echoes);
        this.echoById = indexBy(raw.echoes, EchoDef::id);
        this.expeditions = List.copyOf(raw.expeditions);
        this.expeditionById = indexBy(raw.expeditions, ExpeditionDef::id);
        this.mysteries = List.copyOf(raw.mysteries);
        this.mysteryById = indexBy(raw.mysteries, MysteryDef::id);
        this.puzzles = List.copyOf(raw.puzzles);
        this.puzzleById = indexBy(raw.puzzles, PuzzleDef::id);
        this.storyChapters = List.copyOf(raw.storyChapters);
        this.specialties = List.copyOf(raw.specialties);
        this.specialtyById = indexBy(raw.specialties, SpecialtyDef::id);
        this.ranks = List.copyOf(raw.ranks);
        this.relics = List.copyOf(raw.relics);
        this.relicById = indexBy(raw.relics, RelicDef::id);
        this.relicSets = List.copyOf(raw.relicSets);
        this.customizations = List.copyOf(raw.customizations);
        this.customizationById = indexBy(raw.customizations, CustomizationDef::id);
    }

    private static <T> Map<String, T> indexBy(List<T> items, java.util.function.Function<T, String> keyFn) {
        Map<String, T> m = new LinkedHashMap<>();
        for (T item : items) m.put(keyFn.apply(item), item);
        return Collections.unmodifiableMap(m);
    }

    public static EchoesCatalog loadBundled() throws IOException {
        try (InputStream in = EchoesCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) throw new IOException("Missing bundled Echoes 1.4.0 catalog: " + RESOURCE_PATH);
            return load(in);
        }
    }

    public static EchoesCatalog load(InputStream input) throws IOException {
        try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            RawCatalog raw = GSON.fromJson(reader, RawCatalog.class);
            if (raw == null || raw.echoes == null || raw.expeditions == null || raw.mysteries == null
                || raw.puzzles == null || raw.storyChapters == null || raw.specialties == null
                || raw.ranks == null || raw.relics == null || raw.relicSets == null || raw.customizations == null) {
                throw new IOException("Incomplete Echoes 1.4.0 catalog JSON");
            }
            validate(raw);
            return new EchoesCatalog(raw);
        } catch (RuntimeException ex) {
            throw new IOException("Failed to parse Echoes 1.4.0 catalog", ex);
        }
    }

    private static void validate(RawCatalog raw) throws IOException {
        Set<String> seen = new HashSet<>();
        for (var e : raw.echoes) {
            if (e.id() == null || !seen.add(e.id()) || e.safeStages().isEmpty()) throw new IOException("Invalid echo: " + e.id());
        }
        for (var ex : raw.expeditions) {
            if (ex.id() == null || !seen.add(ex.id()) || ex.stagesFor("field").isEmpty()) throw new IOException("Invalid expedition: " + ex.id());
        }
        for (var m : raw.mysteries) {
            if (m.id() == null || !seen.add(m.id()) || m.safeStages().isEmpty()) throw new IOException("Invalid mystery: " + m.id());
        }
        for (var p : raw.puzzles) {
            if (p.id() == null || !seen.add(p.id()) || p.safeSolution().size() != 3 || p.safeHints().size() < 2) {
                throw new IOException("Invalid puzzle: " + p.id());
            }
            if (!p.safeOptions().containsAll(p.safeSolution())) {
                throw new IOException("Puzzle solution glyphs not in options: " + p.id());
            }
        }
        for (var r : raw.relics) {
            if (r.id() == null || !seen.add(r.id())) throw new IOException("Invalid relic: " + r.id());
        }
        for (var c : raw.customizations) {
            if (c.id() == null || !seen.add(c.id())) throw new IOException("Invalid customization: " + c.id());
        }
        if (raw.mysteries.size() != 10) throw new IOException("Expected 10 regional mysteries, got " + raw.mysteries.size());
        if (raw.ranks.size() < 8) throw new IOException("Expected >= 8 researcher ranks");
        if (raw.specialties.size() < 7) throw new IOException("Expected >= 7 specialties");
    }

    public List<EchoDef> echoes() { return echoes; }
    public EchoDef echo(String id) { return echoById.get(id); }
    public List<ExpeditionDef> expeditions() { return expeditions; }
    public ExpeditionDef expedition(String id) { return expeditionById.get(id); }
    public List<MysteryDef> mysteries() { return mysteries; }
    public MysteryDef mystery(String id) { return mysteryById.get(id); }
    public List<PuzzleDef> puzzles() { return puzzles; }
    public PuzzleDef puzzle(String id) { return puzzleById.get(id); }
    public List<StoryChapterDef> storyChapters() { return storyChapters; }
    public List<SpecialtyDef> specialties() { return specialties; }
    public SpecialtyDef specialty(String id) { return specialtyById.get(id); }
    public List<RankDef> ranks() { return ranks; }
    public RankDef rankForXp(int xp) {
        RankDef best = ranks.getFirst();
        for (RankDef r : ranks) {
            if (xp >= r.xpRequired()) best = r;
        }
        return best;
    }
    public RankDef nextRank(int currentRank) {
        for (RankDef r : ranks) {
            if (r.rank() == currentRank + 1) return r;
        }
        return null;
    }
    public List<RelicDef> relics() { return relics; }
    public RelicDef relic(String id) { return relicById.get(id); }
    public List<RelicSetDef> relicSets() { return relicSets; }
    public List<CustomizationDef> customizations() { return customizations; }
    public CustomizationDef customization(String id) { return customizationById.get(id); }
}

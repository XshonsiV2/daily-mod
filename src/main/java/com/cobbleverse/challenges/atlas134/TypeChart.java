package com.cobbleverse.challenges.atlas134;

import java.util.*;

/**
 * Pure 18x18 Pokémon elemental type effectiveness chart for server-side validation
 * (used by Sinnoh's reverse-path move validation, super-effective verification fallback,
 * and UI type pickers). Zero Minecraft runtime dependencies.
 */
public final class TypeChart {
    public static final List<String> ALL_TYPES = List.of(
        "normal", "fire", "water", "electric", "grass", "ice",
        "fighting", "poison", "ground", "flying", "psychic", "bug",
        "rock", "ghost", "dragon", "dark", "steel", "fairy"
    );

    private static final Map<String, Map<String, Double>> CHART = buildChart();

    private TypeChart() {}

    public static boolean isValidType(String type) {
        return type != null && CHART.containsKey(norm(type));
    }

    public static double multiplier(String attackType, Set<String> defenderTypes) {
        String atk = norm(attackType);
        Map<String, Double> row = CHART.get(atk);
        if (row == null || defenderTypes == null || defenderTypes.isEmpty()) return 1.0;
        double mult = 1.0;
        for (String def : defenderTypes) {
            if (def == null || def.isBlank()) continue;
            mult *= row.getOrDefault(norm(def), 1.0);
        }
        return mult;
    }

    public static boolean isSuperEffective(String attackType, Set<String> defenderTypes) {
        return multiplier(attackType, defenderTypes) > 1.01;
    }

    public static List<String> superEffectiveAgainst(Set<String> defenderTypes) {
        List<String> out = new ArrayList<>();
        for (String t : ALL_TYPES) {
            if (isSuperEffective(t, defenderTypes)) out.add(t);
        }
        return out;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static Map<String, Map<String, Double>> buildChart() {
        Map<String, Map<String, Double>> m = new LinkedHashMap<>();
        for (String t : ALL_TYPES) m.put(t, new HashMap<>());

        // Standard Gen 6+ 18-type effectiveness chart
        put(m, "normal", List.of(), List.of("rock", "steel"), List.of("ghost"));
        put(m, "fire", List.of("grass", "ice", "bug", "steel"), List.of("fire", "water", "rock", "dragon"), List.of());
        put(m, "water", List.of("fire", "ground", "rock"), List.of("water", "grass", "dragon"), List.of());
        put(m, "electric", List.of("water", "flying"), List.of("electric", "grass", "dragon"), List.of("ground"));
        put(m, "grass", List.of("water", "ground", "rock"), List.of("fire", "grass", "poison", "flying", "bug", "dragon", "steel"), List.of());
        put(m, "ice", List.of("grass", "ground", "flying", "dragon"), List.of("fire", "water", "ice", "steel"), List.of());
        put(m, "fighting", List.of("normal", "ice", "rock", "dark", "steel"), List.of("poison", "flying", "psychic", "bug", "fairy"), List.of("ghost"));
        put(m, "poison", List.of("grass", "fairy"), List.of("poison", "ground", "rock", "ghost"), List.of("steel"));
        put(m, "ground", List.of("fire", "electric", "poison", "rock", "steel"), List.of("grass", "bug"), List.of("flying"));
        put(m, "flying", List.of("grass", "fighting", "bug"), List.of("electric", "rock", "steel"), List.of());
        put(m, "psychic", List.of("fighting", "poison"), List.of("psychic", "steel"), List.of("dark"));
        put(m, "bug", List.of("grass", "psychic", "dark"), List.of("fire", "fighting", "poison", "flying", "ghost", "steel", "fairy"), List.of());
        put(m, "rock", List.of("fire", "ice", "flying", "bug"), List.of("fighting", "ground", "steel"), List.of());
        put(m, "ghost", List.of("psychic", "ghost"), List.of("dark"), List.of("normal"));
        put(m, "dragon", List.of("dragon"), List.of("steel"), List.of("fairy"));
        put(m, "dark", List.of("psychic", "ghost"), List.of("fighting", "dark", "fairy"), List.of());
        put(m, "steel", List.of("ice", "rock", "fairy"), List.of("fire", "water", "electric", "steel"), List.of());
        put(m, "fairy", List.of("fighting", "dragon", "dark"), List.of("fire", "poison", "steel"), List.of());

        Map<String, Map<String, Double>> frozen = new LinkedHashMap<>();
        m.forEach((k, v) -> frozen.put(k, Map.copyOf(v)));
        return Map.copyOf(frozen);
    }

    private static void put(Map<String, Map<String, Double>> m, String atk,
                            List<String> superEff, List<String> resist, List<String> immune) {
        Map<String, Double> row = m.get(atk);
        for (String d : superEff) row.put(d, 2.0);
        for (String d : resist) row.put(d, 0.5);
        for (String d : immune) row.put(d, 0.0);
    }
}

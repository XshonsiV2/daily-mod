package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.random.RandomGenerator;

/** Server & client static catalog reader for schema 1. Never executes commands or issues currency. */
public final class AtlasCatalog {
    public record Chapter(String id, String ftb, String es_es, String en_us, int order) {}
    public record Texts(String title, String objective, String hint) {}
    public record Label(String es_es, String en_us) {}
    public record Stack(String item, int count) {}
    public record Draw(String table, boolean excludeFromClaimAll) {}
    public record Reward(int cobbleDollars, List<Stack> items, List<Draw> draws) {}
    public record ItemRef(String id, int count) {}
    public record Entry(String id, ItemRef item, Integer count, Double weight) {}
    public record Table(String id, int loot_size, List<Entry> rewards) {}

    public record Row(String id, String ftb, String chapter, String mode, List<String> requires,
                      List<AtlasRules.Task> tasks, String relatedCampaign, String review, Label label,
                      Texts es_es, Texts en_us, boolean shiny, double x, double y, Reward reward) {
        public AtlasRules.Node node() {
            return new AtlasRules.Node(id, mode, requires, tasks, relatedCampaign, review);
        }

        public AtlasRules.Node nodeWithOverrides(Map<String, String> taskTargetOverrides) {
            if (taskTargetOverrides == null || taskTargetOverrides.isEmpty()) return node();
            List<AtlasRules.Task> adjusted = new ArrayList<>(tasks.size());
            boolean changed = false;
            for (AtlasRules.Task task : tasks) {
                String replacement = taskTargetOverrides.get(id);
                if (replacement != null && !replacement.isBlank() && task.kind().equals("structure")) {
                    adjusted.add(task.withTarget(replacement));
                    changed = true;
                } else {
                    adjusted.add(task);
                }
            }
            return changed ? new AtlasRules.Node(id, mode, requires, adjusted, relatedCampaign, review) : node();
        }
    }

    private record FileData(int schema, List<Chapter> chapters, List<Row> gates, List<Row> quests, Map<String, Table> tables) {}

    private final FileData file;
    private final Map<String, Row> rows;
    private final List<Row> orderedRows;
    private final List<String> orderedTaskIds;
    private final List<AtlasRules.Node> nodes;
    private final String hash;

    private AtlasCatalog(FileData f, String contentHash) throws IOException {
        if (f == null || f.schema != 1) throw new IOException("Unexpected Atlas schema");
        file = f;
        hash = contentHash;
        var map = new LinkedHashMap<String, Row>();
        var taskOrder = new ArrayList<String>();
        for (Row gate : f.gates) {
            if (!gate.id.startsWith("gate52_") || gate.reward != null || gate.label == null ||
                map.putIfAbsent(gate.id, gate) != null) {
                throw new IOException("Invalid gate");
            }
            for (var task : gate.tasks) taskOrder.add(task.sourceTask());
        }
        for (Row q : f.quests) {
            if (!q.id.startsWith("cv52_") || map.putIfAbsent(q.id, q) != null || q.reward == null ||
                q.es_es == null || q.en_us == null || q.reward.cobbleDollars < 0 ||
                q.reward.cobbleDollars > 1_000_000 || f.chapters.stream().noneMatch(c -> c.id.equals(q.chapter))) {
                throw new IOException("Invalid quest " + q.id);
            }
            for (Draw draw : q.reward.draws) {
                if (!f.tables.containsKey(draw.table)) throw new IOException("Unknown draw");
            }
            for (Stack stack : q.reward.items) check(stack);
            for (var task : q.tasks) taskOrder.add(task.sourceTask());
        }
        for (var pair : f.tables.entrySet()) {
            Table t = pair.getValue();
            if (!pair.getKey().equals(t.id) || t.loot_size != 1 || t.rewards.isEmpty()) {
                throw new IOException("Invalid table");
            }
            for (Entry entry : t.rewards) {
                if (entry.item.count != 1 || entry.weight != null && (!Double.isFinite(entry.weight) || entry.weight <= 0)) {
                    throw new IOException("Invalid entry");
                }
                check(stack(entry));
            }
        }
        rows = Collections.unmodifiableMap(map);
        orderedRows = List.copyOf(map.values());
        orderedTaskIds = List.copyOf(taskOrder);
        nodes = orderedRows.stream().map(Row::node).toList();
        new AtlasRules.Index(nodes, Set.of()); // Verify task IDs and graph before accepting the catalog.
    }

    private static Stack stack(Entry e) {
        return new Stack(e.item.id, e.count == null ? 1 : e.count);
    }

    private static void check(Stack s) throws IOException {
        if (s.item == null || !s.item.matches("[a-z0-9._-]+:[a-z0-9._/-]+") || s.count < 1 || s.count > 999) {
            throw new IOException("Invalid item");
        }
    }

    public static AtlasCatalog load(InputStream input) throws IOException {
        if (input == null) throw new FileNotFoundException("Missing Atlas catalog");
        byte[] bytes = input.readAllBytes();
        String digest = shortSha256(bytes);
        try (Reader r = new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            return new AtlasCatalog(new Gson().fromJson(r, FileData.class), digest);
        } catch (RuntimeException ex) {
            throw new IOException("Invalid Atlas content", ex);
        }
    }

    private static String shortSha256(byte[] bytes) {
        try {
            byte[] full = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(12);
            for (int i = 0; i < 6; i++) sb.append(String.format(Locale.ROOT, "%02x", full[i]));
            return sb.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public Collection<Row> rows() { return orderedRows; }
    public List<Row> orderedRows() { return orderedRows; }
    public List<Row> gates() { return List.copyOf(file.gates); }
    public List<Row> quests() { return List.copyOf(file.quests); }
    public Row row(String id) { return rows.get(id); }
    public List<String> orderedTaskIds() { return orderedTaskIds; }
    public List<Chapter> chapters() { return List.copyOf(file.chapters); }
    public Map<String, Table> tables() { return Collections.unmodifiableMap(file.tables); }
    public String hash() { return hash; }

    public AtlasRules.Index index(Set<String> approved) {
        return new AtlasRules.Index(nodes, approved);
    }

    public AtlasRules.Index index(Set<String> approved, Map<String, String> structureOverrides) {
        if (structureOverrides == null || structureOverrides.isEmpty()) return index(approved);
        List<AtlasRules.Node> effective = orderedRows.stream().map(r -> r.nodeWithOverrides(structureOverrides)).toList();
        return new AtlasRules.Index(effective, approved);
    }

    public Table table(String key) {
        return file.tables.get(key);
    }

    /** Roll each authorized draw only once inside claim preparation, then persist the result. */
    public Stack roll(Draw draw, RandomGenerator rng) {
        var entries = file.tables.get(draw.table).rewards;
        double[] weights = entries.stream().mapToDouble(e -> e.weight == null ? 1 : e.weight).toArray();
        return stack(entries.get(AtlasRules.choose(weights, rng)));
    }
}

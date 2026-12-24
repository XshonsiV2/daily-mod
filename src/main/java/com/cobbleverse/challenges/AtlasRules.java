package com.cobbleverse.challenges;

import java.util.*;
import java.util.random.RandomGenerator;

/**
 * Pure predicates for data/cobbleverse_challenges/atlas/atlas.json.
 * The caller owns server-side evidence, capability checks, per-player persistence
 * and transactional reward delivery. Never feed a C2S payload into Evidence.
 */
public final class AtlasRules {
    private AtlasRules() {}

    public record Task(String sourceTask, String kind, String target, int amount, boolean optional,
                       boolean shinyRequired, String form, List<String> typesAll) {
        public Task {
            if (sourceTask == null || target == null || amount < 1 ||
                !Set.of("start", "advancement", "structure", "item", "catch", "revive_fossil", "evolve_into").contains(kind)) {
                throw new IllegalArgumentException("Invalid Atlas predicate");
            }
            form = form == null ? "" : form;
            typesAll = typesAll == null ? List.of() : List.copyOf(typesAll);
        }

        public Task withTarget(String nextTarget) {
            return new Task(sourceTask, kind, nextTarget, amount, optional, shinyRequired, form, typesAll);
        }
    }

    public record Node(String id, String mode, List<String> requires, List<Task> tasks,
                       String relatedCampaign, String review) {
        public Node {
            requires = List.copyOf(requires);
            tasks = List.copyOf(tasks);
            if (id == null || !id.matches("(cv52|gate52)_[a-f0-9]{16}") ||
                !Set.of("any", "all").contains(mode) || tasks.stream().allMatch(Task::optional)) {
                throw new IllegalArgumentException("Invalid Atlas node");
            }
        }

        public boolean unlocked(Set<String> completed) {
            return requires.isEmpty() || (mode.equals("any")
                ? requires.stream().anyMatch(completed::contains) : completed.containsAll(requires));
        }

        /** Preserve Daily Quest's original entitlement for overlapping species. */
        public boolean separatePayout() {
            return id.startsWith("cv52_") && (relatedCampaign == null || relatedCampaign.isBlank());
        }
    }

    /** count is a verified inventory total for item, 1 for a single occurrence otherwise. */
    public record Evidence(String kind, String target, int count, boolean shiny, String form, Set<String> types) {
        public Evidence {
            form = form == null ? "" : form;
            types = types == null ? Set.of() : Set.copyOf(types);
        }
    }

    public static boolean matches(Task task, Evidence event) {
        return task.kind.equals(event.kind) && task.target.equals(event.target) && event.count >= task.amount
            && (!task.shinyRequired || event.shiny)
            && (task.form.isEmpty() || task.form.equals(event.form)) && event.types.containsAll(task.typesAll);
    }

    /** Keys are task IDs, not item counts. Immutable, per-player and JSON serializable. */
    public record Progress(Set<String> completed, Set<String> doneTasks) {
        public Progress {
            completed = Set.copyOf(completed);
            doneTasks = Set.copyOf(doneTasks);
        }

        public static Progress empty() {
            return new Progress(Set.of(), Set.of());
        }
    }

    private record Key(String kind, String target) {}
    private record Binding(Node node, Task task) {}

    public static final class Index {
        private final Map<Key, List<Binding>> byEvent = new HashMap<>();
        private final Map<String, Node> nodesById = new LinkedHashMap<>();
        private final Set<String> enabled;

        /** Only include explicitly resolved nodes. An unmapped requirement is not a free pass. */
        public Index(Collection<Node> catalog, Set<String> approved) {
            var ids = new HashSet<String>();
            var tasks = new HashSet<String>();
            for (Node node : catalog) {
                if (!ids.add(node.id)) throw new IllegalArgumentException("Duplicate " + node.id);
                nodesById.put(node.id, node);
                for (Task task : node.tasks) {
                    if (!tasks.add(task.sourceTask)) throw new IllegalArgumentException("Duplicate " + task.sourceTask);
                    byEvent.computeIfAbsent(new Key(task.kind, task.target), k -> new ArrayList<>())
                        .add(new Binding(node, task));
                }
            }
            if (!ids.containsAll(approved)) throw new IllegalArgumentException("Unknown approval");
            // This graph is acyclic, including any-of prerequisites.
            var unresolved = new ArrayList<>(catalog);
            var visited = new HashSet<String>();
            while (!unresolved.isEmpty()) {
                if (!unresolved.removeIf(n -> visited.containsAll(n.requires) && visited.add(n.id))) {
                    throw new IllegalArgumentException("Broken prerequisite graph");
                }
            }
            var allowed = new HashSet<String>();
            boolean changed;
            do {
                changed = false;
                for (Node n : catalog) {
                    if (approved.contains(n.id) && n.unlocked(allowed)) changed |= allowed.add(n.id);
                }
            } while (changed);
            enabled = Set.copyOf(allowed);
        }

        public boolean enabled(String id) {
            return enabled.contains(id);
        }

        public Set<String> enabledIds() {
            return enabled;
        }

        public Node node(String id) {
            return nodesById.get(id);
        }

        public Collection<Node> nodes() {
            return Collections.unmodifiableCollection(nodesById.values());
        }

        /** One server event. Recheck durable evidence (advancements/inventory) when a node unlocks. */
        public Progress apply(Progress before, Evidence event) {
            var candidates = byEvent.get(new Key(event.kind, event.target));
            if (candidates == null) return before;
            Set<String> tasks = null;
            Set<String> completed = null;
            for (Binding b : candidates) {
                var node = b.node;
                if (!enabled.contains(node.id) || before.completed.contains(node.id) ||
                    !node.unlocked(before.completed) || !matches(b.task, event) ||
                    before.doneTasks.contains(b.task.sourceTask)) continue;
                if (tasks == null) {
                    tasks = new HashSet<>(before.doneTasks);
                    completed = new HashSet<>(before.completed);
                }
                tasks.add(b.task.sourceTask);
                boolean done = true;
                for (Task t : node.tasks) {
                    if (!t.optional && !tasks.contains(t.sourceTask)) done = false;
                }
                if (done) completed.add(node.id);
            }
            return tasks == null ? before : new Progress(completed, tasks);
        }
    }

    /**
     * All referenced 5.2 tables draw one entry. Resolve missing weights as 1 before calling.
     * Persist the chosen entry before delivery and never reroll on retry.
     */
    public static int choose(double[] weights, RandomGenerator random) {
        double total = 0;
        for (double w : weights) {
            if (!Double.isFinite(w) || w <= 0) throw new IllegalArgumentException("Invalid weight");
            total += w;
        }
        if (total <= 0 || !Double.isFinite(total)) throw new IllegalArgumentException("Invalid table");
        double r = random.nextDouble(total);
        for (int i = 0; i < weights.length; i++) {
            if ((r -= weights[i]) < 0) return i;
        }
        return weights.length - 1;
    }
}

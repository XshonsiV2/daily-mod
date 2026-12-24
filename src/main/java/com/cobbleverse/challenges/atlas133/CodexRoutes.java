package com.cobbleverse.challenges.atlas133;

import java.util.*;

/** Server logic for Codex-only alternatives. Pass only verified events on the server thread. */
public final class CodexRoutes {
    private CodexRoutes() {}
    public enum Capability { VERIFIED, MISSING, UNKNOWN }
    public enum Route { ORIGINAL, FIELD, UNAVAILABLE, UNVERIFIED }
    public record Entry(String id, String sourceKind, String sourceTarget, String kind, String target,
                        int count, boolean shiny, String form, String es, String en) {
        public Entry {
            if (!id.matches("(cv52|gate52)_[0-9a-f]{16}") || es.isBlank() || en.isBlank()
                || target.isBlank() || sourceTarget.isBlank() || form==null)
                throw new IllegalArgumentException("Malformed entry "+id);
            boolean valid = switch (kind) {
                case "survey" -> id.startsWith("cv52_") && sourceKind.equals("structure") &&
                    count==3 && target.startsWith("minecraft:") && !shiny && form.isEmpty();
                case "species" -> id.startsWith("gate52_") && sourceKind.equals("structure") &&
                    (count==4 || count==6) && target.equals("wild_victory") && !shiny && form.isEmpty();
                case "catch", "revive_fossil" -> {
                    if (!target.matches("cobblemon:[a-z0-9]+")) yield false;
                    var name=target.substring("cobblemon:".length());
                    String expected="cobbleverse:pokemon/"+(kind.equals("catch")?"catch_":"revive_")+
                        name+(shiny?"_shiny":"");
                    String region=Set.of("articuno","zapdos","moltres").contains(name)?"kanto":"";
                    yield id.startsWith("cv52_") && sourceKind.equals("advancement") && count==1 &&
                        sourceTarget.equals(expected) && form.equals(region);
                }
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException("Invalid route "+id);
        }
    }
    public record Catalog(int schema, List<Entry> routes) {
        public Catalog {
            if (schema!=1) throw new IllegalArgumentException("Unsupported schema");
            routes=List.copyOf(routes);
            var unique=new HashSet<String>();
            for(Entry e:routes) if(!unique.add(e.id)) throw new IllegalArgumentException("Duplicate "+e.id);
        }
        public Map<String,Entry> index() {
            var result=new LinkedHashMap<String,Entry>();
            for(Entry e:routes) result.put(e.id,e);
            return Map.copyOf(result);
        }
    }
    /** Only call for original nodes with ONE required task and no changed semantics.
     * Capability includes actual access to encounters, dimensions, relevant events and reward delivery. */
    public static Route choose(String id, String kind, String target, Entry candidate,
                               Capability original, Capability alternative, boolean optIn) {
        if(original==Capability.VERIFIED) return Route.ORIGINAL;
        if(original!=Capability.MISSING) return Route.UNVERIFIED;
        if(!optIn || candidate==null || !candidate.id.equals(id) || !candidate.sourceKind.equals(kind)
            || !candidate.sourceTarget.equals(target)) return Route.UNAVAILABLE;
        if(alternative==Capability.VERIFIED) return Route.FIELD;
        return alternative==Capability.MISSING ? Route.UNAVAILABLE : Route.UNVERIFIED;
    }
    // Horizontal separation only. Never count repeated ticks, vertical movement or spectator flight.
    public record Point(String dimension,int x,int z) {
        public Point { if(dimension==null || dimension.isBlank()) throw new IllegalArgumentException(); }
        public boolean distinct(Point p){
            double dx=(double)x-p.x, dz=(double)z-p.z;
            return dimension.equals(p.dimension) && dx*dx+dz*dz>=4096;
        }
    }
    public record Event(String kind,String target,boolean shiny,String form,String defeatedSpecies,
                        Point point,boolean groundedOrSwimming) {}
    public record Partial(Set<String> species,List<Point> locations,boolean encounter) {
        public Partial { species=Set.copyOf(species); locations=List.copyOf(locations); }
        public static Partial empty(){ return new Partial(Set.of(),List.of(),false); }
        public int amount(Entry e){
            return switch(e.kind){
                case "survey" -> locations.size();
                case "species" -> species.size();
                default -> encounter ? 1 : 0;
            };
        }
        public boolean done(Entry e){return amount(e)>=e.count;}
    }
    /** Keep one Partial per (world, player, node, route revision), separate from native progress. */
    public static Partial apply(Entry e, Route mode, boolean unlocked, boolean completed,
                                Partial before, Event v) {
        if(mode!=Route.FIELD || !unlocked || completed || before.done(e)
            || !e.kind.equals(v.kind) || !e.target.equals(v.target)) return before;
        return switch(e.kind) {
            case "survey" -> {
                if(v.point==null || !v.groundedOrSwimming ||
                    !before.locations.stream().allMatch(p->p.distinct(v.point))) yield before;
                var points=new ArrayList<>(before.locations);
                points.add(v.point);
                yield new Partial(Set.of(),points,false);
            }
            case "species" -> {
                if(v.defeatedSpecies==null || v.defeatedSpecies.isBlank() ||
                    before.species.contains(v.defeatedSpecies)) yield before;
                var unique=new HashSet<>(before.species);
                unique.add(v.defeatedSpecies);
                yield new Partial(unique,List.of(),false);
            }
            case "catch","revive_fossil" -> {
                if((e.shiny && !v.shiny) || (!e.form.isEmpty() && !e.form.equals(v.form))) yield before;
                yield new Partial(Set.of(),List.of(),true);
            }
            default -> before;
        };
    }
}

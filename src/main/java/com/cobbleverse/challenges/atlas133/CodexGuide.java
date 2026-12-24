package com.cobbleverse.challenges.atlas133;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** Build the graph on reload. State and progress belong to a single player's snapshot. */
public final class CodexGuide {
    public record Node(String id, String region, boolean anyOf, List<String> parents, boolean shiny, boolean shared) {
        public Node { parents=List.copyOf(parents); }
        public boolean mission(){return id.startsWith("cv52_");}
        public boolean met(Set<String> ids){
            return parents.isEmpty() || (anyOf ? parents.stream().anyMatch(ids::contains) : ids.containsAll(parents));
        }
    }
    public record Slot(String id,int column,int row,List<String> incoming,boolean anyOf) {}
    public record Labels(String title,String species,String tier) {}
    public enum State { DONE, UNAVAILABLE, LOCKED, ACTIVE }
    public record Totals(int all,int accessible,int completed,int active,int shiny,int shinyCompleted) {
        public int percent(){return all==0 ? 0 : 100*completed/all;}
    }
    private static final Pattern MARKS=Pattern.compile("\\p{M}+");
    private static String fold(String s) {
        return MARKS.matcher(Normalizer.normalize(s,Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
    private final List<Node> ordered;
    private final Map<String,Node> byId;
    public CodexGuide(Collection<Node> nodes) {
        var index=new LinkedHashMap<String,Node>();
        for (Node n:nodes) if(!n.id.matches("(cv52|gate52)_[0-9a-f]{16}") || index.putIfAbsent(n.id,n)!=null)
            throw new IllegalArgumentException("Unexpected Codex ID "+n.id);
        var pending=new ArrayList<>(nodes);
        var sorted=new ArrayList<Node>();
        var seen=new HashSet<String>();
        while(!pending.isEmpty()) {
            boolean added=false;
            for(var it=pending.iterator(); it.hasNext();){
                var n=it.next();
                if(seen.containsAll(n.parents)) {
                    seen.add(n.id); sorted.add(n); it.remove(); added=true;
                }
            }
            if(!added) throw new IllegalArgumentException("Broken prerequisites");
        }
        ordered=List.copyOf(sorted);
        byId=Map.copyOf(index);
    }
    public Map<String,State> states(Set<String> capable,Set<String> completed){
        var reachable=new HashSet<String>();
        var result=new HashMap<String,State>();
        for(var n:ordered){
            State status;
            if(completed.contains(n.id)) status=State.DONE;
            else if(!capable.contains(n.id)||!n.met(reachable)) status=State.UNAVAILABLE;
            else status=n.met(completed)?State.ACTIVE:State.LOCKED;
            if(status!=State.UNAVAILABLE)reachable.add(n.id);
            result.put(n.id,status);
        }
        return Map.copyOf(result);
    }
    /** Incoming references to other regions and hidden prerequisites remain navigable. */
    public List<Slot> layout(String region){
        var depths=new HashMap<String,Integer>();
        var counts=new HashMap<Integer,Integer>();
        var out=new ArrayList<Slot>();
        for(var n:ordered){
            if(!n.mission()||!n.region.equals(region))continue;
            int depth=0;
            for(String parent:n.parents)depth=Math.max(depth,depths.getOrDefault(parent,-1)+1);
            depths.put(n.id,depth);
            out.add(new Slot(n.id,depth,counts.merge(depth,1,Integer::sum)-1,n.parents,n.anyOf));
        }
        return List.copyOf(out);
    }
    public Totals totals(String region,Map<String,State> states){
        int count=0,access=0,done=0,active=0,shiny=0,variants=0;
        for(var n:ordered){
            if(!n.mission() || (!region.isBlank()&&!region.equals(n.region)))continue;
            count++;
            var s=states.getOrDefault(n.id,State.UNAVAILABLE);
            if(s!=State.UNAVAILABLE)access++;
            if(s==State.DONE)done++;
            if(s==State.ACTIVE)active++;
            if(n.shiny){shiny++;if(s==State.DONE)variants++;}
        }
        return new Totals(count,access,done,active,shiny,variants);
    }
    public List<String> search(Map<String,Labels> text,Map<String,State> states,String query,
                             String region,String tier,State state,boolean onlyShiny){
        String q=fold(query.strip());
        var results=new ArrayList<String>();
        for(var n:ordered){
            if(!n.mission() || onlyShiny&&!n.shiny || !region.isBlank()&&!n.region.equals(region)
                || state!=null && states.getOrDefault(n.id,State.UNAVAILABLE)!=state) continue;
            Labels label=text.getOrDefault(n.id,new Labels(n.id,"",""));
            if(!tier.isBlank() && !tier.equals(label.tier))continue;
            if(fold(label.title+" "+label.species+" "+n.id).contains(q))results.add(n.id);
        }
        return List.copyOf(results);
    }
    // A display-only measure of complexity. Never affects XP, board difficulty or payouts.
    public String tier(String id,int requiredTasks){
        Node n=Objects.requireNonNull(byId.get(id));
        int k=n.anyOf?1:n.parents.size();
        if(n.shiny || k>=8)return "elite";
        if(k>=3 || requiredTasks>=3)return "hard";
        return (k>0 || requiredTasks>1)?"normal":"easy";
    }
    /** Eased reveal plus a subtle bob. Respect reduced motion and never modify a live entity. */
    public record Pose(float scale,float offsetY,float yawDegrees) {}
    public static Pose portrait(long elapsedMs,boolean reducedMotion){
        if(reducedMotion)return new Pose(1f,0f,0f);
        double t=Math.max(0L,elapsedMs),f=1-Math.pow(1-Math.min(1,t/210),3);
        return new Pose((float)(0.90+0.10*f),(float)(Math.sin(t/710)*1.3*f),(float)(Math.sin(t/1250)*7*f));
    }
}

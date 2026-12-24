package com.cobbleverse.challenges.atlas134;

import com.cobbleverse.challenges.atlas133.CodexGuide;
import java.util.*;

/**
 * Spatial map layout, per-region artistic compositions, cursor-anchored zoom, fit-to-screen,
 * per-region/per-tab viewport memory, orthogonal connector routing strictly behind medallions,
 * viewport culling, minimap projection, and multi-resolution overlap verifier.
 * Pure Java — zero Minecraft client dependencies, fast and unit-testable.
 */
public final class CodexMapLayout {
    public static final float MIN_ZOOM = 0.50f;
    public static final float MAX_ZOOM = 2.40f;
    public static final int NODE_W = 46;
    public static final int MEDALLION_H = 44;
    public static final int LABEL_H = 14;
    public static final int NODE_H = MEDALLION_H + LABEL_H; // 44px octagonal medallion + 14px dark name pill below
    public static final int COL_STRIDE = 84;
    public static final int ROW_STRIDE = 72;
    public static final int MARGIN = 22;

    public record MapNode(String id, int col, int row, int x, int y, int w, int h, List<String> parents) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public int centerX() { return x + w / 2; }
        public int centerY() { return y + MEDALLION_H / 2; }
    }

    /** Orthogonal polyline segment (always horizontal or vertical) drawn strictly behind medallions and labels. */
    public record Segment(int x1, int y1, int x2, int y2) {}

    public record OrthogonalEdge(String fromId, String toId, List<Segment> segments) {}

    public record RegionPlan(
        String regionId,
        List<MapNode> nodes,
        Map<String, MapNode> byId,
        List<OrthogonalEdge> edges,
        int contentWidth,
        int contentHeight
    ) {}

    public static final class ViewportState {
        public float panX = 0f;
        public float panY = 0f;
        public float zoom = 1.0f;
        public boolean initialized = false;

        public void reset() {
            panX = 0f;
            panY = 0f;
            zoom = 1.0f;
            initialized = true;
        }

        /** Zoom anchored to cursor position (mouseX, mouseY) relative to viewport top-left (vpX, vpY). */
        public void zoomAt(float factor, double mouseX, double mouseY, int vpX, int vpY,
                           int vpW, int vpH, int contentW, int contentH) {
            initialized = true;
            float oldZoom = zoom;
            float nextZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, oldZoom * factor));
            if (Math.abs(nextZoom - oldZoom) < 1e-4f) return;
            double localX = mouseX - vpX;
            double localY = mouseY - vpY;
            double worldX = (localX + panX) / oldZoom;
            double worldY = (localY + panY) / oldZoom;
            zoom = nextZoom;
            panX = (float) (worldX * nextZoom - localX);
            panY = (float) (worldY * nextZoom - localY);
            clamp(vpW, vpH, contentW, contentH);
        }

        public void panBy(float dx, float dy, int vpW, int vpH, int contentW, int contentH) {
            initialized = true;
            panX -= dx;
            panY -= dy;
            clamp(vpW, vpH, contentW, contentH);
        }

        public void centerOn(MapNode node, int vpW, int vpH, int contentW, int contentH) {
            if (node == null) return;
            initialized = true;
            panX = node.centerX() * zoom - vpW * 0.5f;
            panY = node.centerY() * zoom - vpH * 0.5f;
            clamp(vpW, vpH, contentW, contentH);
        }

        /** Adjusts zoom and pan so the entire regional map fits comfortably inside the viewport. */
        public void fitToViewport(int vpW, int vpH, int contentW, int contentH) {
            initialized = true;
            if (vpW <= 8 || vpH <= 8 || contentW <= 0 || contentH <= 0) {
                reset();
                return;
            }
            float zx = (vpW - 12f) / contentW;
            float zy = (vpH - 12f) / contentH;
            zoom = Math.max(MIN_ZOOM, Math.min(1.15f, Math.min(zx, zy)));
            float scaledW = contentW * zoom;
            float scaledH = contentH * zoom;
            panX = scaledW <= vpW ? -(vpW - scaledW) * 0.5f : 0f;
            panY = scaledH <= vpH ? -(vpH - scaledH) * 0.5f : 0f;
            clamp(vpW, vpH, contentW, contentH);
        }

        public void clamp(int vpW, int vpH, int contentW, int contentH) {
            float scaledW = contentW * zoom;
            float scaledH = contentH * zoom;
            if (scaledW <= vpW) {
                panX = -(vpW - scaledW) * 0.5f;
            } else {
                float maxX = scaledW - vpW;
                if (panX < 0f) panX = 0f;
                if (panX > maxX) panX = maxX;
            }
            if (scaledH <= vpH) {
                panY = -(vpH - scaledH) * 0.5f;
            } else {
                float maxY = scaledH - vpH;
                if (panY < 0f) panY = 0f;
                if (panY > maxY) panY = maxY;
            }
        }
    }

    public record ScreenRect(int x, int y, int w, int h) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Map<String, ViewportState> memoryByRegion = new LinkedHashMap<>();

    public ViewportState viewport(String key) {
        return memoryByRegion.computeIfAbsent(key == null ? "" : key, k -> new ViewportState());
    }

    /**
     * Deterministic per-region vertical column silhouette offset so every region has an organic
     * cartographic rhythm (never 10 identical rectangular grids), while preserving 0 overlaps.
     */
    static int regionColumnOffsetY(String regionId, int col) {
        String r = regionId == null ? "" : regionId.toLowerCase(Locale.ROOT);
        int c = Math.max(0, col);
        return switch (r) {
            case "legendaries", "kanto" -> (c % 2 == 1) ? 18 : 4;                         // Kanto alternating ridge
            case "johto_legenderies", "johto" -> (c % 3 == 1) ? 22 : (c % 3 == 2 ? 10 : 0); // Twin towers step
            case "hoenn_legenderies", "hoenn" -> (int) Math.round(12 + 12 * Math.sin(c * 1.1)); // Archipelago wave
            case "legendaries_6187957a8895dbf9", "sinnoh" -> Math.abs((c % 4) - 2) * 11;  // Mt. Coronet peak
            case "generation_v", "unova" -> (c % 2 == 0) ? 16 : 2;                        // Bridge span
            case "generation_vi", "kalos" -> (c % 3 == 0) ? 18 : (c % 3 == 1 ? 4 : 24);   // Kalos star crest
            case "generation_vii", "alola" -> (c % 4) * 9;                                // Four-island cascade
            case "generation_viii", "galar" -> (c == 1 || c == 3) ? 24 : (c % 2 == 0 ? 6 : 16); // Galar highlands flow
            case "generation_ix", "paldea" -> (c == 1 || c == 2) ? 22 : 4;                // Great Crater basin
            case "paradox" -> (c % 2 == 0) ? 0 : 26;                                      // Past vs Future split
            default -> (c % 2 == 1) ? 14 : 0;
        };
    }

    /** Compute deterministic, collision-free node composition and orthogonal edges for a Chronicle region. */
    public static RegionPlan buildForChronicles(String regionId, List<ChronicleCatalog.Entry> entries) {
        Set<Long> occupied = new HashSet<>();
        List<MapNode> nodes = new ArrayList<>(entries.size());
        Map<String, MapNode> byId = new LinkedHashMap<>();
        int maxRight = 0;
        int maxBottom = 0;

        for (ChronicleCatalog.Entry e : entries) {
            int col = Math.max(0, e.col());
            int row = Math.max(0, e.row());
            while (!occupied.add((((long) col) << 32) | (row & 0xFFFFFFFFL))) {
                row++;
            }
            int x = MARGIN + col * COL_STRIDE;
            int y = MARGIN + row * ROW_STRIDE + regionColumnOffsetY(regionId, col);
            MapNode node = new MapNode(e.id(), col, row, x, y, NODE_W, NODE_H, e.safeRequires());
            nodes.add(node);
            byId.put(e.id(), node);
            maxRight = Math.max(maxRight, node.right() + MARGIN);
            maxBottom = Math.max(maxBottom, node.bottom() + MARGIN);
        }

        List<OrthogonalEdge> edges = buildOrthogonalEdges(nodes, byId);
        return new RegionPlan(regionId, List.copyOf(nodes), Collections.unmodifiableMap(byId),
            List.copyOf(edges), Math.max(maxRight, 260), Math.max(maxBottom, 180));
    }

    /** Compute deterministic, collision-free node composition and orthogonal edges for a Legendary Codex region (294). */
    public static RegionPlan buildForCodex(String regionId, List<CodexGuide.Slot> slots) {
        Set<Long> occupied = new HashSet<>();
        List<MapNode> nodes = new ArrayList<>(slots.size());
        Map<String, MapNode> byId = new LinkedHashMap<>();
        int maxRight = 0;
        int maxBottom = 0;

        for (CodexGuide.Slot s : slots) {
            int col = Math.max(0, s.column());
            int row = Math.max(0, s.row());
            while (!occupied.add((((long) col) << 32) | (row & 0xFFFFFFFFL))) {
                row++;
            }
            int x = MARGIN + col * COL_STRIDE;
            int y = MARGIN + row * ROW_STRIDE + regionColumnOffsetY(regionId, col);
            MapNode node = new MapNode(s.id(), col, row, x, y, NODE_W, NODE_H, s.incoming());
            nodes.add(node);
            byId.put(s.id(), node);
            maxRight = Math.max(maxRight, node.right() + MARGIN);
            maxBottom = Math.max(maxBottom, node.bottom() + MARGIN);
        }

        List<OrthogonalEdge> edges = buildOrthogonalEdges(nodes, byId);
        return new RegionPlan(regionId, List.copyOf(nodes), Collections.unmodifiableMap(byId),
            List.copyOf(edges), Math.max(maxRight, 260), Math.max(maxBottom, 180));
    }

    /**
     * Build orthogonal (horizontal/vertical) elbow connectors routed strictly in the 38px vertical
     * gutter between columns and aligned with the medallion center (never crossing portraits or labels).
     */
    public static List<OrthogonalEdge> buildOrthogonalEdges(List<MapNode> nodes, Map<String, MapNode> byId) {
        List<OrthogonalEdge> edges = new ArrayList<>();
        for (MapNode child : nodes) {
            int idx = 0;
            for (String parentId : child.parents()) {
                MapNode parent = byId.get(parentId);
                if (parent == null) continue;
                int sx = parent.right();
                int sy = parent.centerY();
                int tx = child.x();
                int ty = child.centerY();
                List<Segment> segs = new ArrayList<>(3);
                if (sx < tx) {
                    // Route via vertical gutter strictly between parent.right() and child.x()
                    int span = tx - sx;
                    int gutter = sx + Math.max(8, span / 2) + ((idx % 3) - 1) * 3;
                    gutter = Math.max(sx + 4, Math.min(tx - 4, gutter));
                    segs.add(new Segment(sx, sy, gutter, sy));
                    if (sy != ty) segs.add(new Segment(gutter, sy, gutter, ty));
                    segs.add(new Segment(gutter, ty, tx, ty));
                } else {
                    // Same-column or backward edge: route strictly outside medallion + label bounding box
                    int midY = sy < ty ? parent.bottom() + 7 : parent.y() - 7;
                    int outX = parent.right() + 7;
                    int inX = Math.max(4, child.x() - 7);
                    segs.add(new Segment(sx, sy, outX, sy));
                    segs.add(new Segment(outX, sy, outX, midY));
                    segs.add(new Segment(outX, midY, inX, midY));
                    segs.add(new Segment(inX, midY, inX, ty));
                    segs.add(new Segment(inX, ty, tx, ty));
                }
                edges.add(new OrthogonalEdge(parentId, child.id(), List.copyOf(segs)));
                idx++;
            }
        }
        return edges;
    }

    /** Computes all upstream prerequisites and downstream unlocked nodes connected to focusId inside plan. */
    public static Set<String> connectedChain(RegionPlan plan, String focusId) {
        if (plan == null || focusId == null || !plan.byId().containsKey(focusId)) return Set.of();
        Set<String> chain = new HashSet<>();
        chain.add(focusId);

        // Upstream BFS
        Deque<String> up = new ArrayDeque<>();
        up.add(focusId);
        while (!up.isEmpty()) {
            MapNode cur = plan.byId().get(up.poll());
            if (cur == null) continue;
            for (String p : cur.parents()) {
                if (plan.byId().containsKey(p) && chain.add(p)) up.add(p);
            }
        }

        // Downstream BFS
        Map<String, List<String>> children = new HashMap<>();
        for (OrthogonalEdge e : plan.edges()) {
            children.computeIfAbsent(e.fromId(), k -> new ArrayList<>()).add(e.toId());
        }
        Deque<String> down = new ArrayDeque<>();
        down.add(focusId);
        while (!down.isEmpty()) {
            for (String ch : children.getOrDefault(down.poll(), List.of())) {
                if (chain.add(ch)) down.add(ch);
            }
        }
        return Set.copyOf(chain);
    }

    /** Viewport culling: return only nodes intersecting the current screen viewport. */
    public static List<MapNode> visibleNodes(RegionPlan plan, ViewportState vp, int vpW, int vpH) {
        float minX = (vp.panX) / vp.zoom - 6f;
        float minY = (vp.panY) / vp.zoom - 6f;
        float maxX = (vp.panX + vpW) / vp.zoom + 6f;
        float maxY = (vp.panY + vpH) / vp.zoom + 6f;
        List<MapNode> out = new ArrayList<>();
        for (MapNode n : plan.nodes()) {
            if (n.right() >= minX && n.x() <= maxX && n.bottom() >= minY && n.y() <= maxY) {
                out.add(n);
            }
        }
        return out;
    }

    public static ScreenRect toScreen(MapNode node, ViewportState vp, int vpX, int vpY) {
        int sx = vpX + Math.round(node.x() * vp.zoom - vp.panX);
        int sy = vpY + Math.round(node.y() * vp.zoom - vp.panY);
        int sw = Math.max(20, Math.round(node.w() * vp.zoom));
        int sh = Math.max(24, Math.round(node.h() * vp.zoom));
        return new ScreenRect(sx, sy, sw, sh);
    }

    /** Project the current viewport rectangle into a minimap box of size (mmW, mmH). */
    public static ScreenRect minimapViewportRect(RegionPlan plan, ViewportState vp, int vpW, int vpH,
                                                 int mmX, int mmY, int mmW, int mmH) {
        float scaleX = mmW / (float) Math.max(1, plan.contentWidth());
        float scaleY = mmH / (float) Math.max(1, plan.contentHeight());
        int rx = mmX + Math.round(Math.max(0f, vp.panX / vp.zoom) * scaleX);
        int ry = mmY + Math.round(Math.max(0f, vp.panY / vp.zoom) * scaleY);
        int rw = Math.max(6, Math.min(mmW, Math.round((vpW / vp.zoom) * scaleX)));
        int rh = Math.max(4, Math.min(mmH, Math.round((vpH / vp.zoom) * scaleY)));
        rx = Math.max(mmX, Math.min(mmX + mmW - rw, rx));
        ry = Math.max(mmY, Math.min(mmY + mmH - rh, ry));
        return new ScreenRect(rx, ry, rw, rh);
    }

    /** Count overlapping node pairs in world space (must always be 0). */
    public static int countNodeOverlaps(RegionPlan plan) {
        List<MapNode> nodes = plan.nodes();
        int overlaps = 0;
        for (int i = 0; i < nodes.size(); i++) {
            MapNode a = nodes.get(i);
            for (int j = i + 1; j < nodes.size(); j++) {
                MapNode b = nodes.get(j);
                boolean hit = a.x() < b.right() && a.right() > b.x() && a.y() < b.bottom() && a.bottom() > b.y();
                if (hit) overlaps++;
            }
        }
        return overlaps;
    }

    /**
     * Count overlaps at a given desktop resolution and GUI scale (e.g. 1280x720@2, 1920x1080@2-3,
     * 2560x1440@2-4, 3840x2160@3-4) at default 1.0x zoom.
     */
    public static int countScreenOverlaps(RegionPlan plan, int pixelW, int pixelH, int guiScale) {
        int scaledW = Math.max(320, pixelW / Math.max(1, guiScale));
        int scaledH = Math.max(240, pixelH / Math.max(1, guiScale));
        ViewportState vp = new ViewportState();
        vp.clamp(scaledW, scaledH, plan.contentWidth(), plan.contentHeight());
        List<ScreenRect> rects = new ArrayList<>(plan.nodes().size());
        for (MapNode n : plan.nodes()) rects.add(toScreen(n, vp, 0, 0));
        int overlaps = 0;
        for (int i = 0; i < rects.size(); i++) {
            ScreenRect a = rects.get(i);
            for (int j = i + 1; j < rects.size(); j++) {
                ScreenRect b = rects.get(j);
                if (a.x() < b.x() + b.w() && a.x() + a.w() > b.x()
                        && a.y() < b.y() + b.h() && a.y() + a.h() > b.y()) {
                    overlaps++;
                }
            }
        }
        return overlaps;
    }

    /** Pure layout metrics for validating the dedicated Living Atlas viewport across desktop resolutions. */
    public record ViewportMetrics(int scaledW, int scaledH, int interiorW, int interiorH,
                                  int mapW, int mapH, int inspectorW, double mapHeightRatio, double mapWidthRatio) {}

    public static ViewportMetrics computeDedicatedCodexMetrics(int pixelW, int pixelH, int guiScale) {
        int sw = Math.max(320, pixelW / Math.max(1, guiScale));
        int sh = Math.max(200, pixelH / Math.max(1, guiScale));
        int margin = sw < 220 || sh < 200 ? 4 : 8;
        int shellW = Math.max(0, Math.min(sw - margin * 2, 500));
        int shellH = Math.max(0, Math.min(sh - margin * 2, 320));
        int inset = shellW < 260 ? 19 : 23;
        int interiorW = Math.max(1, shellW - inset * 2);
        int interiorH = Math.max(1, shellH - 35); // top +20, bottom -15
        int chromeH = 44; // Row 1 (21px) + gap (3px) + Row 2 (17px) + gap (3px)
        int mainH = Math.max(1, interiorH - chromeH);
        int inspectorW = interiorW < 250 ? 0 : Math.min(148, Math.max(106, interiorW * 28 / 100));
        int mapW = inspectorW > 0 ? interiorW - inspectorW - 4 : interiorW;
        return new ViewportMetrics(sw, sh, interiorW, interiorH, mapW, mainH, inspectorW,
            (double) mainH / interiorH, (double) mapW / interiorW);
    }
}

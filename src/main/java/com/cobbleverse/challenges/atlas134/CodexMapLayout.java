package com.cobbleverse.challenges.atlas134;

import java.util.*;

/**
 * Spatial map layout, cursor-anchored zoom, per-region viewport memory, orthogonal connector
 * routing behind nodes, viewport culling, minimap projection, and multi-resolution overlap verifier.
 * Pure Java — zero Minecraft client dependencies, fast and unit-testable.
 */
public final class CodexMapLayout {
    public static final float MIN_ZOOM = 0.60f;
    public static final float MAX_ZOOM = 2.40f;
    public static final int NODE_W = 92;
    public static final int NODE_H = 38;
    public static final int COL_STRIDE = 116;
    public static final int ROW_STRIDE = 56;
    public static final int MARGIN = 18;

    public record MapNode(String id, int col, int row, int x, int y, int w, int h, List<String> parents) {
        public int right() { return x + w; }
        public int bottom() { return y + h; }
        public int centerX() { return x + w / 2; }
        public int centerY() { return y + h / 2; }
    }

    /** Orthogonal polyline segment (always horizontal or vertical) drawn strictly behind nodes. */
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

        public void reset() {
            panX = 0f;
            panY = 0f;
            zoom = 1.0f;
        }

        /** Zoom anchored to cursor position (mouseX, mouseY) relative to viewport top-left (vpX, vpY). */
        public void zoomAt(float factor, double mouseX, double mouseY, int vpX, int vpY,
                           int vpW, int vpH, int contentW, int contentH) {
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
            panX -= dx;
            panY -= dy;
            clamp(vpW, vpH, contentW, contentH);
        }

        public void centerOn(MapNode node, int vpW, int vpH, int contentW, int contentH) {
            if (node == null) return;
            panX = node.centerX() * zoom - vpW * 0.5f;
            panY = node.centerY() * zoom - vpH * 0.5f;
            clamp(vpW, vpH, contentW, contentH);
        }

        public void clamp(int vpW, int vpH, int contentW, int contentH) {
            float maxX = Math.max(0f, contentW * zoom - vpW);
            float maxY = Math.max(0f, contentH * zoom - vpH);
            if (panX < 0f) panX = 0f;
            if (panX > maxX) panX = maxX;
            if (panY < 0f) panY = 0f;
            if (panY > maxY) panY = maxY;
        }
    }

    public record ScreenRect(int x, int y, int w, int h) {
        public boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Map<String, ViewportState> memoryByRegion = new LinkedHashMap<>();

    public ViewportState viewport(String regionId) {
        return memoryByRegion.computeIfAbsent(regionId == null ? "" : regionId, k -> new ViewportState());
    }

    /** Compute deterministic, collision-free node grid and orthogonal edges for a Chronicle region. */
    public static RegionPlan buildForChronicles(String regionId, List<ChronicleCatalog.Entry> entries) {
        // Resolve any duplicate (col, row) slots defensively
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
            int y = MARGIN + row * ROW_STRIDE;
            MapNode node = new MapNode(e.id(), col, row, x, y, NODE_W, NODE_H, e.safeRequires());
            nodes.add(node);
            byId.put(e.id(), node);
            maxRight = Math.max(maxRight, node.right() + MARGIN);
            maxBottom = Math.max(maxBottom, node.bottom() + MARGIN);
        }

        List<OrthogonalEdge> edges = buildOrthogonalEdges(nodes, byId);
        return new RegionPlan(regionId, List.copyOf(nodes), Collections.unmodifiableMap(byId),
            List.copyOf(edges), Math.max(maxRight, 240), Math.max(maxBottom, 160));
    }

    /**
     * Build orthogonal (horizontal/vertical) elbow connectors routed in the gutter between columns
     * so lines stay behind nodes and NEVER cross portrait regions (left 30px of each node).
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
                    // Route via vertical gutter midway between parent right and child left
                    int gutter = sx + Math.max(6, (tx - sx) / 2) + ((idx % 3) - 1) * 2;
                    segs.add(new Segment(sx, sy, gutter, sy));
                    if (sy != ty) segs.add(new Segment(gutter, sy, gutter, ty));
                    segs.add(new Segment(gutter, ty, tx, ty));
                } else {
                    // Same-column or backward edge: route through horizontal gutter below/above nodes
                    int midY = sy < ty ? parent.bottom() + 8 : parent.y() - 8;
                    int outX = parent.right() + 6;
                    int inX = Math.max(4, child.x() - 6);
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

    /** Viewport culling: return only nodes intersecting the current screen viewport. */
    public static List<MapNode> visibleNodes(RegionPlan plan, ViewportState vp, int vpW, int vpH) {
        float minX = (vp.panX) / vp.zoom - 4f;
        float minY = (vp.panY) / vp.zoom - 4f;
        float maxX = (vp.panX + vpW) / vp.zoom + 4f;
        float maxY = (vp.panY + vpH) / vp.zoom + 4f;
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
        int sh = Math.max(14, Math.round(node.h() * vp.zoom));
        return new ScreenRect(sx, sy, sw, sh);
    }

    /** Project the current viewport rectangle into a minimap box of size (mmW, mmH). */
    public static ScreenRect minimapViewportRect(RegionPlan plan, ViewportState vp, int vpW, int vpH,
                                                 int mmX, int mmY, int mmW, int mmH) {
        float scaleX = mmW / (float) Math.max(1, plan.contentWidth());
        float scaleY = mmH / (float) Math.max(1, plan.contentHeight());
        int rx = mmX + Math.round((vp.panX / vp.zoom) * scaleX);
        int ry = mmY + Math.round((vp.panY / vp.zoom) * scaleY);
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
}

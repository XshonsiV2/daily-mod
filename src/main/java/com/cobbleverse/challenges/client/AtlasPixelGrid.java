package com.cobbleverse.challenges.client;

/** Device-pixel placement for square pixel-art atlas assets (16..128 px). */
final class AtlasPixelGrid {
    private AtlasPixelGrid() {}

    static int side(int available, double scale) {
        return side(available, scale, 64);
    }

    static int side(int available, double scale, int texSide) {
        int pixels = (int) Math.floor(available * scale);
        if (texSide <= 0 || pixels <= 0) return Math.max(1, pixels);
        int aligned = (pixels / texSide) * texSide;
        // On small panels, filling the slot matters more than integer scaling.
        return aligned * 5 >= pixels * 4 ? aligned : pixels;
    }

    static double origin(int start, int size, double scale, int pixels, float offset) {
        return Math.round((start + size * 0.5 + offset) * scale - pixels * 0.5) / scale;
    }
}

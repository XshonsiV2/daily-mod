package com.cobbleverse.challenges.client;

/** Device-pixel placement for the 64 px atlas specimens. */
final class AtlasPixelGrid {
    private AtlasPixelGrid() {}

    static int side(int available, double scale) {
        int pixels = (int) Math.floor(available * scale);
        int aligned = pixels / 64 * 64;
        // On small panels, filling the slot matters more than integer scaling.
        return aligned * 5 >= pixels * 4 ? aligned : pixels;
    }

    static double origin(int start, int size, double scale, int pixels, float offset) {
        return Math.round((start + size * 0.5 + offset) * scale - pixels * 0.5) / scale;
    }
}

package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class AtlasPixelGridTest {
    @Test
    void nativeScaleWhereItFitsAndFullSizeOnSmallDisplays() {
        assertEquals(192, AtlasPixelGrid.side(68, 3));
        assertEquals(128, AtlasPixelGrid.side(48, 3));
        assertEquals(128, AtlasPixelGrid.side(68, 2));
        assertEquals(96, AtlasPixelGrid.side(48, 2));
        assertEquals(48, AtlasPixelGrid.side(48, 1));
    }

    @Test
    void movingSpritesStayWithinTheirFrameAndStartOnDevicePixels() {
        for (double scale : new double[]{1, 1.5, 2, 3, 4, 5, 6}) {
            for (int size = 16; size <= 96; size++) {
                int side = AtlasPixelGrid.side(size - 4, scale);
                assertTrue(side > 0 && side <= (size - 4) * scale);
                for (float offset : new float[]{-1.3F, 0F, 0.58F, 1.3F}) {
                    double top = AtlasPixelGrid.origin(7, size, scale, side, offset) * scale;
                    assertEquals(Math.rint(top), top, 0.00001);
                    assertTrue(top >= 7 * scale && top + side <= (7 + size) * scale);
                }
            }
        }
    }
}

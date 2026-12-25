package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.Identifier;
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

    @Test
    void supportsNativeAlignmentForAllPixelArtSizes() {
        assertEquals(64, AtlasPixelGrid.side(24, 3, 32));
        assertEquals(96, AtlasPixelGrid.side(34, 3, 32));
        assertEquals(144, AtlasPixelGrid.side(48, 3, 48));
        assertEquals(128, AtlasPixelGrid.side(68, 2, 128));
        assertEquals(192, AtlasPixelGrid.side(68, 3, 96));
    }

    @Test
    void nativeTexSideDetectsEveryBundledAssetBucket() {
        assertEquals(64, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/atlas135/species/zacian.png")));
        assertEquals(64, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/atlas135/structures/struct_sol_henge.png")));
        assertEquals(64, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/atlas/icons/capture.png")));
        assertEquals(32, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/atlas135/gates/boulder_badge.png")));
        assertEquals(32, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/atlas135/items/item_gs_ball.png")));
        assertEquals(48, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/chronicles/relics/relic_hoenn_meteor.png")));
        assertEquals(96, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/chronicles/portraits/portrait_hoenn_rayquaza.png")));
        assertEquals(128, AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", "textures/gui/chronicles/illustrations/scene_kanto_storm.png")));
    }
}

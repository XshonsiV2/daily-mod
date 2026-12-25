package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * Pure JUnit verification that AtlasIcons 3D framing math matches Cobblemon 1.8.4's
 * Summary ModelWidget (66x66: offsetY=-10, z=0, SUMMARY) and PartySlotWidget (25x25: offsetY=-3, z=0, PROFILE).
 */
final class AtlasIconsTransformTest {

    @Test
    void showcaseFramingMatchesCobblemonSummaryWidgetGeometry() {
        var tf = AtlasIcons.computeModelTransform(100, 50, 68, 2, 1.0F, 0.0F, true);
        assertEquals(134.0, tf.tx(), 0.01);
        assertTrue(tf.ty() < 50.0, "Y origin must be negative relative to box top (Summary uses y - 10) because drawProfilePokemon offsets downward by +1.5*scale");
        assertEquals(50.0 - 64.0 * 0.14, tf.ty(), 0.01);
        assertEquals(0.0, tf.tz(), 0.001, "Z translate must be 0.0 matching Cobblemon ModelWidget");
        assertTrue(tf.scale() >= 34.0F && tf.scale() <= 40.0F, "Expected Summary-proportional scale ~35.8, got " + tf.scale());
        assertTrue(tf.useSummaryTransform());
        assertEquals(325.0F, tf.yawBaseDeg(), 0.01F);
    }

    @Test
    void medallionFramingMatchesCobblemonPartySlotGeometry() {
        var tf = AtlasIcons.computeModelTransform(20, 40, 28, 1, 1.0F, 0.0F, false);
        assertEquals(34.0, tf.tx(), 0.01);
        assertTrue(tf.ty() < 40.0, "Medallion Y origin must be slightly above top edge (PartySlotWidget uses y - 3)");
        assertEquals(40.0 - 26.0 * 0.12, tf.ty(), 0.01);
        assertEquals(0.0, tf.tz(), 0.001);
        assertTrue(tf.scale() >= 10.0F && tf.scale() <= 14.0F, "Expected PartySlot-proportional scale ~11.7, got " + tf.scale());
        assertFalse(tf.useSummaryTransform());
        assertEquals(35.0F, tf.yawBaseDeg(), 0.01F);
    }
}

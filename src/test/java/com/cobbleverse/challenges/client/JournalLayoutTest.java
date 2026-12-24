package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class JournalLayoutTest {
    @Test
    void supportsWindowedThroughUhdAndOddWidths() {
        for (int width : new int[]{1280, 1366, 1600, 1920, 2560, 3840}) {
            for (int scale = 1; scale <= width * 9 / 16 / 240; scale++) {
                var layout = ChallengeScreen.Layout.create(Math.ceilDiv(width, scale), Math.ceilDiv(width * 9 / 16, scale));
                assertTrue(layout.list().height() >= 130);
                assertTrue(layout.textWidth() >= 210);
                assertEquals(layout.header().right(), layout.tabs()[4].right());
                assertEquals(layout.list().right() - 7, layout.buttonLeft() + layout.buttonWidth());
                assertTrue(layout.shell().bottom() <= Math.ceilDiv(width * 9 / 16, scale));
            }
        }
    }

    @Test
    void trainerJourneyPaletteIncludesOriginalAlphaAndHoverStates() {
        assertEquals(0xAE10242E, QuestTheme.SCRIM);
        assertEquals(0xFF2F6877, QuestTheme.DISPLAY);
        assertEquals(0xFF396B7B, QuestTheme.TAB_HOVER);
        assertEquals(0xFFE3F6EF, QuestTheme.CARD_HOVER);
        assertEquals(0xFF215768, QuestTheme.CLAIM_HOVER);
    }

    @Test
    void fiveTabsAndDetailControlsFitAtAllSupportedScales() {
        for (int scale : new int[]{2, 3, 4}) {
            int width = 1920 / scale;
            int height = 1080 / scale;
            var layout = ChallengeScreen.Layout.create(width, height);
            assertEquals(5, layout.tabs().length);
            int right = 0;
            for (var tab : layout.tabs()) {
                assertTrue(tab.left() >= right && tab.width() > 60);
                assertTrue(tab.top() >= layout.header().bottom() && tab.bottom() <= layout.list().top());
                right = tab.right();
            }
            assertTrue(right <= width);
            assertTrue(layout.list().bottom() < height);
            assertTrue(layout.list().height() - 22 - 24 >= 90);
            assertTrue(layout.scrollbar().left() > layout.list().right());
        }
    }

    @Test
    void legendsCodexControlsFitAt720pAnd1080pAcrossScales() {
        int[][] sizes = {{1280, 720}, {1920, 1080}, {2560, 1440}};
        for (int[] res : sizes) {
            for (int scale : new int[]{2, 3, 4}) {
                int w = Math.ceilDiv(res[0], scale);
                int h = Math.ceilDiv(res[1], scale);
                if (w < 300 || h < 200) continue;
                var layout = ChallengeScreen.Layout.create(w, h);
                var area = layout.list();
                // Verify LegendsCodexView top controls (2 rows = 42px, or 64px with charter banner) leave usable viewport
                assertTrue(area.width() >= 200, "Usable width at " + res[0] + "x" + res[1] + " scale " + scale);
                assertTrue(area.height() - 64 >= 60, "Usable list height with charter banner at " + res[0] + "x" + res[1] + " scale " + scale);
                assertTrue(area.height() - 21 - 23 >= 80, "Usable detail viewport at " + res[0] + "x" + res[1] + " scale " + scale);
            }
        }
    }
}

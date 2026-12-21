package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class JournalLayoutTest {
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
}

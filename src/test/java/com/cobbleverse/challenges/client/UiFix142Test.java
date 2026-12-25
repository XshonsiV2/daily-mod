package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class UiFix142Test {
    private static JsonObject readLang(String locale) throws IOException {
        try (var in = UiFix142Test.class.getResourceAsStream("/assets/cobbleverse_challenges/lang/" + locale + ".json")) {
            assertNotNull(in, locale);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static int approxMcWidth(String s) {
        // Conservative Minecraft font pixel width estimate (6px per character average, narrower for spaces/punctuation).
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            w += switch (c) {
                case 'i', 'l', '!', '.', ',', ':', ';', '|' -> 2;
                case ' ', '(', ')', 'I', 't' -> 4;
                default -> 6;
            };
        }
        return w;
    }

    @Test
    void atlasManagerLogHasNoHardcodedOldVersion() throws IOException {
        String src = Files.readString(Path.of("src/main/java/com/cobbleverse/challenges/AtlasManager.java"));
        assertFalse(src.contains("Legendary Codex 1.4.1"), "AtlasManager log must not hardcode 1.4.1");
        assertTrue(src.contains("Legendary Codex — Regional Chronicles loaded"));
    }

    @Test
    void echoesIntroTitleHasNoHardcodedVersionInEitherLanguage() throws IOException {
        for (String loc : new String[]{"es_es", "en_us"}) {
            String title = readLang(loc).get("screen.cobbleverse_challenges.echoes140_intro_title").getAsString();
            assertFalse(title.contains("1.4.0"), loc + " intro title still contains 1.4.0: " + title);
            assertFalse(title.isBlank(), loc);
        }
    }

    @Test
    void echoesIntroBannerFitsDismissButtonAndAllWrappedLinesInBothLanguages() throws IOException {
        for (String loc : new String[]{"es_es", "en_us"}) {
            JsonObject lang = readLang(loc);
            String dismiss = lang.get("screen.cobbleverse_challenges.echoes140_intro_dismiss").getAsString();
            String body = lang.get("screen.cobbleverse_challenges.echoes140_intro_body").getAsString();
            int btnTextW = approxMcWidth(dismiss);
            // Logical workspace widths for 1920x1080 at GUI scales 2, 3, and 4
            for (int areaW : new int[]{860, 560, 420}) {
                EchoesView.IntroBannerLayout probe = EchoesView.computeIntroBanner(areaW, btnTextW, 1);
                assertTrue(probe.btnWidth() >= btnTextW + 10, loc + " button too narrow at " + areaW);
                int lines = Math.max(1, (int) Math.ceil((double) approxMcWidth(body) / Math.max(1, probe.textWidth())));
                EchoesView.IntroBannerLayout layout = EchoesView.computeIntroBanner(areaW, btnTextW, lines);
                int lastLineBottom = 15 + (lines - 1) * 9 + 9;
                assertTrue(layout.height() >= lastLineBottom + 4,
                    loc + " banner height " + layout.height() + " clips line bottom " + lastLineBottom + " at " + areaW);
            }
        }
    }

    @Test
    void topCodexTabsFitFullNamesAndCountsAcrossScales2To4InBothLanguages() throws IOException {
        for (String loc : new String[]{"es_es", "en_us"}) {
            JsonObject lang = readLang(loc);
            String[] labels = {
                lang.get("screen.cobbleverse_challenges.chronicle_tab_codex").getAsString(),
                lang.get("screen.cobbleverse_challenges.chronicle_tab_chronicles").getAsString(),
                lang.get("screen.cobbleverse_challenges.echoes140_tab_echoes").getAsString(),
                lang.get("screen.cobbleverse_challenges.chronicle_tab_archive").getAsString()
            };
            int[] lw = new int[4];
            for (int i = 0; i < 4; i++) lw[i] = approxMcWidth(labels[i]);
            // Available header width after book icon (26px) and close button (23px) at 1920x1080 GUI scales 2, 3, 4
            for (int maxTabsW : new int[]{810, 510, 390}) {
                int[] w = LegendsCodexView.computeTopTabWidths(maxTabsW, lw);
                int sum = 6; // 3 * 2px gaps
                for (int i = 0; i < 4; i++) {
                    assertTrue(w[i] >= lw[i] + 4,
                        loc + " tab[" + i + "] '" + labels[i] + "' needs " + (lw[i] + 4) + "px, got " + w[i] + " at maxTabsW=" + maxTabsW);
                    sum += w[i];
                }
                assertTrue(sum <= maxTabsW, loc + " total tab width " + sum + " exceeds " + maxTabsW);
            }
        }
    }

    @Test
    void sideInspectorClipsHalfLinesAndScrollsToRevealEntireBottomContent() {
        int viewTop = 100;
        int viewBottom = 185; // 85px height (not a multiple of 10px)
        // Line at y=170 (170..179) fits completely; line at y=180 (180..189) must NOT be drawn half-cut
        assertTrue(LegendsCodexView.lineFitsVertically(170, 9, viewTop, viewBottom));
        assertFalse(LegendsCodexView.lineFitsVertically(180, 9, viewTop, viewBottom));
        assertFalse(LegendsCodexView.lineFitsVertically(95, 9, viewTop, viewBottom));

        // Scrolling to maxScroll must bring the last line completely inside [viewTop, viewBottom]
        // both at spacious scales (85px) and ultra-tight GUI scale 4 (22px).
        int totalLines = 14;
        int lastLineOffset = 1 + (totalLines - 1) * 10; // relative to viewTop
        int contentH = lastLineOffset + 10 + 2; // matches curY + 2 bottom clearance
        for (int vh : new int[]{85, 22}) {
            int maxSc = LegendsCodexView.computeInspectorMaxScroll(contentH, vh);
            int scrolledLastLineY = viewTop + lastLineOffset - maxSc;
            assertTrue(LegendsCodexView.lineFitsVertically(scrolledLastLineY, 9, viewTop, viewTop + vh),
                "Last line must be completely visible at maxScroll (vh=" + vh + "): y=" + scrolledLastLineY);
        }
    }
}

package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStream;
import org.junit.jupiter.api.Test;

class CodexClaimLanguageTest {
    @Test
    void codexClaimTitleRespectsPlayerLanguage() throws Exception {
        AtlasCatalog catalog;
        try (InputStream in = CodexClaimLanguageTest.class.getResourceAsStream("/data/cobbleverse_challenges/atlas/atlas.json")) {
            assertNotNull(in);
            catalog = AtlasCatalog.load(in);
        }
        AtlasCatalog.Row localizedRow = catalog.quests().stream()
            .filter(r -> !r.es_es().title().equals(r.en_us().title()))
            .findFirst()
            .orElseThrow();

        assertEquals(localizedRow.es_es().title(), ChallengeManager.localizedAtlasTitle(localizedRow, "es_es"));
        assertEquals(localizedRow.es_es().title(), ChallengeManager.localizedAtlasTitle(localizedRow, "es_mx"));
        assertEquals(localizedRow.es_es().title(), ChallengeManager.localizedAtlasTitle(localizedRow, "ES_AR"));
        assertEquals(localizedRow.en_us().title(), ChallengeManager.localizedAtlasTitle(localizedRow, "en_us"));
        assertEquals(localizedRow.en_us().title(), ChallengeManager.localizedAtlasTitle(localizedRow, "fr_fr"));
        assertEquals(localizedRow.en_us().title(), ChallengeManager.localizedAtlasTitle(localizedRow, null));
    }
}

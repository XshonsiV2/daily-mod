package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class AtlasArtTest {
    private static final String ROOT = "/assets/cobbleverse_challenges/";

    private static JsonObject read(String path) throws IOException {
        try (var in = AtlasArtTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void atlasArtIsLocalVisibleAndPreservesTheRequestedVariant() throws IOException {
        var icons = read(ROOT + "atlas/icons.json");
        var species = new HashSet<String>();
        var seen = new HashSet<String>();
        for (var entry : icons.entrySet()) {
            var row = entry.getValue().getAsJsonObject();
            for (var field : new String[]{"sprite", "fallback"}) {
                if (!row.has(field)) continue;
                var id = row.get(field).getAsString();
                assertTrue(id.startsWith("cobbleverse_challenges:textures/"), entry.getKey());
                if (field.equals("sprite")) {
                    species.add(id);
                    assertEquals(row.has("shinyBadge") && row.get("shinyBadge").getAsBoolean(),
                        id.contains("shiny"), entry.getKey() + " " + id);
                }
                if (!seen.add(id)) continue;
                try (var in = getClass().getResourceAsStream(ROOT + id.substring(id.indexOf(':') + 1))) {
                    assertNotNull(in, id);
                    var png = ImageIO.read(in);
                    int side = 64;
                    assertEquals(side, png.getWidth(), id);
                    assertEquals(side, png.getHeight(), id);
                    int opaque = 0;
                    for (int y = 0; y < side; y++) {
                        for (int x = 0; x < side; x++) {
                            int alpha = png.getRGB(x, y) >>> 24;
                            assertTrue(alpha == 0 || alpha == 255, id);
                            if (alpha == 255) opaque++;
                        }
                    }
                    assertTrue(opaque > 0 && opaque < side * side, id);
                }
            }
        }
        assertTrue(species.size() >= 154);
    }

    @Test
    void everyQuestAndLinkedChronicleHasAnIndexedVisual() throws IOException {
        var icons = read(ROOT + "atlas/icons.json");
        for (var item : read("/data/cobbleverse_challenges/atlas/atlas.json").getAsJsonArray("quests")) {
            var row = item.getAsJsonObject();
            var id = row.get("id").getAsString();
            assertTrue(icons.has(id), id);
            assertEquals(row.get("shiny").getAsBoolean(), icons.getAsJsonObject(id).get("shinyBadge").getAsBoolean(), id);
        }
        for (var item : read("/data/cobbleverse_challenges/atlas134/chronicles.json").getAsJsonArray("chronicles")) {
            var link = item.getAsJsonObject().get("linkedCodexId");
            if (link != null && !link.isJsonNull() && !link.getAsString().isBlank()) {
                assertTrue(icons.has(link.getAsString()), link.getAsString());
            }
        }
    }

    @Test
    void gymBadgesAndGalacticTrainersHaveTheirOwnArtWithoutAddonItems() throws IOException {
        var paths = new HashSet<String>();
        for (var gate : read("/data/cobbleverse_challenges/atlas/atlas.json").getAsJsonArray("gates")) {
            var row = gate.getAsJsonObject();
            for (var task : row.getAsJsonArray("tasks")) {
                var t = task.getAsJsonObject();
                if (!t.has("target")) continue;
                var target = t.get("target").getAsString();
                String name;
                if (target.startsWith("cobbleversebadges:")) {
                    name = target.substring(target.indexOf(':') + 1);
                } else if ("team_galactic".equals(row.get("chapter").getAsString())) {
                    name = target.substring(target.lastIndexOf('_') + 1);
                } else continue;
                String id = row.get("id").getAsString();
                String path = ROOT + "textures/gui/atlas135/gates/" + name + ".png";
                assertTrue(paths.add(path), id);
                try (var stream = getClass().getResourceAsStream(path)) {
                    assertNotNull(stream, id);
                    var image = ImageIO.read(stream);
                    assertEquals(32, image.getWidth(), id);
                    assertEquals(32, image.getHeight(), id);
                    assertTrue(image.getColorModel().hasAlpha(), id);
                }
            }
        }
        assertEquals(36, paths.size());
    }

    @Test
    void shinyFormsShareTheBaseSilhouetteAndLeaveTheStarToTheUi() throws IOException {
        var checked = new HashSet<String>();
        for (var entry : read(ROOT + "atlas/icons.json").entrySet()) {
            var row = entry.getValue().getAsJsonObject();
            if (!row.has("sprite") || !row.has("shinyBadge") || !row.get("shinyBadge").getAsBoolean()) continue;
            String sprite = row.get("sprite").getAsString();
            if (!checked.add(sprite)) continue;
            String shiny = ROOT + sprite.substring(sprite.indexOf(':') + 1);
            String base = shiny.replace("shiny-", "").replace("-shiny", "");
            try (var a = getClass().getResourceAsStream(base);
                 var b = getClass().getResourceAsStream(shiny)) {
                assertNotNull(a, base);
                assertNotNull(b, shiny);
                var normal = ImageIO.read(a);
                var variant = ImageIO.read(b);
                boolean changed = false;
                for (int y = 0; y < normal.getHeight(); y++) {
                    for (int x = 0; x < normal.getWidth(); x++) {
                        int color = normal.getRGB(x, y);
                        int other = variant.getRGB(x, y);
                        assertEquals(color >>> 24, other >>> 24, shiny);
                        if ((color >>> 24) != 0 && color != other) changed = true;
                    }
                }
                assertTrue(changed, shiny);
            }
        }
        assertEquals(35, checked.size());
    }

    @Test
    void kantoIllustrationsLoadAtNativeSize() throws IOException {
        for (var scene : new String[]{"frost_1", "frost_2", "frost_3", "storm", "magma", "lab"}) {
            var file = ROOT + "textures/gui/chronicles/illustrations/scene_kanto_" + scene + ".png";
            try (var stream = getClass().getResourceAsStream(file)) {
                assertNotNull(stream, file);
                var image = ImageIO.read(stream);
                assertEquals(128, image.getWidth(), file);
                assertEquals(128, image.getHeight(), file);
            }
        }
    }
}

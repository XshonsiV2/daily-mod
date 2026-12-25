package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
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

    @Test
    void nativeTexSideMatchesEveryBundledSquareTexture() throws IOException {
        Path root = Path.of("src/main/resources/assets/cobbleverse_challenges");
        List<String> wrong = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root.resolve("textures"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".png")).toList()) {
                String path = root.relativize(file).toString().replace('\\', '/');
                BufferedImage image = ImageIO.read(file.toFile());
                // Sheets, frames and maps are not square and use their own draw calls.
                if (image.getWidth() != image.getHeight() || path.endsWith("/quest_icons.png")) continue;
                int side = AtlasIcons.nativeTexSide(Identifier.of("cobbleverse_challenges", path));
                if (side != image.getWidth()) wrong.add(path + " is " + image.getWidth() + ", got " + side);
            }
        }
        assertEquals(List.of(), wrong);
    }
}

package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RewardCheckpointTest {
    @TempDir Path world;

    @Test
    void abruptlyStoppingAfterReservationKeepsThePayoutAndBlocksASecondReservation() throws Exception {
        Path state = world.resolve("trainer.json");
        String classes = String.join(File.pathSeparator, List.of(
            location(InterruptedClaim.class), location(TrainerProgress.class), location(Gson.class)));
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classes, InterruptedClaim.class.getName(), state.toString()).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS));
            assertEquals(41, process.exitValue());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        var restored = AtomicStateFile.read(state, new Gson(), TrainerProgress.class);
        assertEquals(900, restored.xp);
        assertEquals(java.util.Set.of(3), restored.claimedMilestones);
        assertEquals(new TrainerProgress.Config().milestones.getFirst(), restored.pendingMilestones.get(3));
        assertNull(restored.reserveMilestone(new TrainerProgress.Config(), 3));
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    public static final class InterruptedClaim {
        public static void main(String[] args) throws Exception {
            var trainer = new TrainerProgress();
            trainer.xp = 900;
            var payout = trainer.reserveMilestone(new TrainerProgress.Config(), 3);
            if (payout == null) throw new IllegalStateException();
            trainer.pendingMilestones.put(3, payout);
            AtomicStateFile.write(Path.of(args[0]), new Gson(), trainer);
            Runtime.getRuntime().halt(41);
        }
    }
}

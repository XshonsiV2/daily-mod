package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AtomicStateFileTest {
    private static final Gson GSON = new Gson();

    private static final class State {
        String cycle;
        int progress;

        State() {
        }

        State(String cycle, int progress) {
            this.cycle = cycle;
            this.progress = progress;
        }
    }

    @TempDir
    Path temporaryDirectory;

    @Test
    void writeReplacesStateAndLeavesNoTemporaryFile() throws Exception {
        Path stateFile = temporaryDirectory.resolve("state/state.json");
        AtomicStateFile.write(stateFile, GSON, new State("daily-1", 2));
        AtomicStateFile.write(stateFile, GSON, new State("daily-2", 5));

        State saved = AtomicStateFile.read(stateFile, GSON, State.class);
        assertEquals("daily-2", saved.cycle);
        assertEquals(5, saved.progress);
        assertFalse(Files.exists(stateFile.resolveSibling("state.json.new")));
    }

    @Test
    void keepsExistingFileWhenReplacementExceedsOutputLimit() throws Exception {
        Path stateFile = temporaryDirectory.resolve("state.json");
        AtomicStateFile.write(stateFile, GSON, new State("daily-1", 2));

        assertThrows(IOException.class, () ->
            AtomicStateFile.write(stateFile, GSON, new State("daily-2", 5), 4)
        );
        assertEquals("daily-1", AtomicStateFile.read(stateFile, GSON, State.class).cycle);
        assertFalse(Files.exists(stateFile.resolveSibling("state.json.new")));
    }
}

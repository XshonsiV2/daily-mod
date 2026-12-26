package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.WritableByteChannel;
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

    @Test
    void writeFullyDrainsBufferAcrossPartialChannelWrites() throws Exception {
        byte[] payload = new byte[100];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 3 + 1);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int[] writeCalls = {0};
        WritableByteChannel partialChannel = new WritableByteChannel() {
            private boolean open = true;
            @Override
            public int write(ByteBuffer src) {
                writeCalls[0]++;
                int chunk = Math.min(7, src.remaining());
                byte[] tmp = new byte[chunk];
                src.get(tmp);
                out.writeBytes(tmp);
                return chunk;
            }
            @Override public boolean isOpen() { return open; }
            @Override public void close() { open = false; }
        };

        AtomicStateFile.writeFully(partialChannel, ByteBuffer.wrap(payload));
        assertArrayEquals(payload, out.toByteArray());
        assertTrue(writeCalls[0] >= 15, "Expected multiple partial writes to drain buffer");
    }

    @Test
    void copyAtomicProducesExactCopyWithoutTemporaryFile() throws Exception {
        Path source = temporaryDirectory.resolve("state.json");
        Path backup = temporaryDirectory.resolve("state.pre-v2.json");
        byte[] raw = "{\"dailyCycle\":\"2026-12-25\",\"players\":{}}".repeat(128).getBytes();
        Files.write(source, raw);

        AtomicStateFile.copyAtomic(source, backup);
        assertArrayEquals(raw, Files.readAllBytes(backup));
        assertFalse(Files.exists(backup.resolveSibling("state.pre-v2.json.new")));
    }
}

package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

final class AtomicStateFile {
    private static final long MAX_STATE_BYTES = 64L * 1024 * 1024;

    private AtomicStateFile() {
    }

    static <T> T read(Path path, Gson gson, Class<T> type) throws IOException {
        long size = Files.size(path);
        if (size > MAX_STATE_BYTES) {
            throw new IOException("Challenge state exceeds the 64 MiB safety limit");
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return gson.fromJson(reader, type);
        }
    }

    static void write(Path path, Gson gson, Object state) throws IOException {
        write(path, gson, state, MAX_STATE_BYTES);
    }

    static void write(Path path, Gson gson, Object state, long maxBytes) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = path.resolveSibling(path.getFileName() + ".new");
        try {
            try (FileChannel channel = FileChannel.open(
                temporary,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
            )) {
                Writer writer = Channels.newWriter(channel, StandardCharsets.UTF_8);
                gson.toJson(state, writer);
                writer.flush();
                if (channel.size() > maxBytes) {
                    throw new IOException("Output exceeds the " + maxBytes + " byte limit for " + path);
                }
                channel.force(true);
            }
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void copyAtomic(Path source, Path destination) throws IOException {
        long size = Files.size(source);
        if (size > MAX_STATE_BYTES) {
            throw new IOException("Backup source exceeds the 64 MiB safety limit");
        }
        Files.createDirectories(destination.getParent());
        Path temporary = destination.resolveSibling(destination.getFileName() + ".new");
        try {
            byte[] raw = Files.readAllBytes(source);
            try (FileChannel channel = FileChannel.open(
                temporary,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
            )) {
                writeFully(channel, ByteBuffer.wrap(raw));
                channel.force(true);
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static void writeFully(WritableByteChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) {
            int written = channel.write(buffer);
            if (written < 0) {
                throw new IOException("Channel closed before writing all bytes");
            }
            if (written == 0) {
                throw new IOException("Zero-byte write while draining backup buffer");
            }
        }
    }
}

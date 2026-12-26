package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.CobbleverseChallenges;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Client-side persistence for Adventure HUD visibility and corner placement.
 * Stored under the Fabric config directory so choices survive restarts.
 */
final class QuestHudConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_BYTES = 16L * 1024;

    record Settings(boolean hudVisible, QuestHud.Corner hudPosition) {
        static final Settings DEFAULT = new Settings(true, QuestHud.Corner.TOP_RIGHT);
    }

    private static final class RawConfig {
        Boolean hudVisible;
        String hudPosition;
    }

    private QuestHudConfig() {}

    static Path defaultPath() {
        return FabricLoader.getInstance().getConfigDir()
            .resolve(CobbleverseChallenges.MOD_ID)
            .resolve("client.json");
    }

    static Settings load(Path path) {
        if (path == null || !Files.exists(path)) return Settings.DEFAULT;
        try {
            if (Files.size(path) > MAX_BYTES) {
                CobbleverseChallenges.LOGGER.warn("Client HUD config {} exceeds safety limit; using defaults.", path);
                return Settings.DEFAULT;
            }
            RawConfig raw;
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                raw = GSON.fromJson(reader, RawConfig.class);
            }
            if (raw == null) return Settings.DEFAULT;
            boolean visible = raw.hudVisible == null ? Settings.DEFAULT.hudVisible() : raw.hudVisible;
            QuestHud.Corner corner = parseCorner(raw.hudPosition);
            return new Settings(visible, corner);
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.warn("Could not read client HUD config {}; using defaults.", path, exception);
            return Settings.DEFAULT;
        }
    }

    static boolean save(Path path, Settings settings) {
        if (path == null || settings == null) return false;
        Path temp = path.resolveSibling(path.getFileName() + ".new");
        try {
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            RawConfig raw = new RawConfig();
            raw.hudVisible = settings.hudVisible();
            raw.hudPosition = (settings.hudPosition() == null ? QuestHud.Corner.TOP_RIGHT : settings.hudPosition()).name();
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(raw, writer);
            }
            try {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            CobbleverseChallenges.LOGGER.warn("Could not save client HUD config to {}.", path, exception);
            return false;
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {}
        }
    }

    static QuestHud.Corner parseCorner(String value) {
        if (value == null || value.isBlank()) return Settings.DEFAULT.hudPosition();
        try {
            return QuestHud.Corner.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return Settings.DEFAULT.hudPosition();
        }
    }
}

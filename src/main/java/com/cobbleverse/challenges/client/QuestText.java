package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.client.ClientChallengeState.Details;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import net.minecraft.text.Text;

/** Server-authored descriptions take precedence over translations for the bundled catalog. */
final class QuestText {
    static final String UI = "screen.cobbleverse_challenges.";
    private static final JsonObject ENGLISH = loadBundledEnglish();

    private QuestText() {}

    static String translate(String key, Object... values) {
        return Text.translatable(UI + key, values).getString();
    }

    private static boolean original(String key, String value) {
        return ENGLISH.has(key) && ENGLISH.get(key).getAsString().equals(value);
    }

    static String localize(String key, String text) {
        return original(key, text) ? Text.translatableWithFallback(key, text).getString() : text;
    }

    static String title(Details mission) {
        return localize("challenge." + mission.id() + ".title", mission.title());
    }

    static String description(Details mission, boolean history) {
        String prefix = "challenge." + mission.id();
        if (history && mission.objective().isEmpty() && original(prefix + ".title", mission.title())
            && ENGLISH.has(prefix + ".description")) {
            return Text.translatable(prefix + ".description").getString();
        }
        return localize(prefix + ".description", history ? mission.objective() : mission.description());
    }

    static String stage(Details mission, int index) {
        String prefix = "challenge." + mission.id();
        String key = prefix + ".stage." + index;
        if (original(prefix + ".description", mission.description()) && ENGLISH.has(key)) {
            return Text.translatable(key).getString();
        }
        return "";
    }

    private static JsonObject loadBundledEnglish() {
        String path = "/assets/cobbleverse_challenges/lang/en_us.json";
        try (var input = QuestText.class.getResourceAsStream(path)) {
            if (input == null) return new JsonObject();
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException exception) {
            return new JsonObject();
        }
    }
}

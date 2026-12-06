package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.ChallengeNetworking;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.TrainerProgress.View;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;

final class ClientChallengeState {
    private static final Pattern CHALLENGE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Gson GSON = new Gson();
    private static final String SYNC_PREFIX = "sync:";
    private static final String RARE_CANDY = "cobblemon:rare_candy";

    private static Snapshot snapshot = Snapshot.EMPTY;

    private ClientChallengeState() {
    }

    static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
            client.execute(() -> update(client, Snapshot.EMPTY)));
        ClientPlayNetworking.registerGlobalReceiver(ChallengeNetworking.STATE_ID, (payload, context) ->
            context.client().execute(() -> {
                if (!payload.data().startsWith(SYNC_PREFIX)) return;
                try {
                    JsonObject json = JsonParser.parseString(payload.data().substring(SYNC_PREFIX.length())).getAsJsonObject();
                    update(context.client(), Snapshot.read(json));
                } catch (RuntimeException exception) {
                    CobbleverseChallenges.LOGGER.warn("Ignoring malformed Daily Quest state snapshot.", exception);
                }
            }));
    }

    static Snapshot snapshot() {
        return snapshot;
    }

    private static void update(MinecraftClient client, Snapshot next) {
        if (next.equals(snapshot)) return;
        snapshot = next;
        if (client.currentScreen instanceof ChallengeScreen screen) {
            screen.update(next);
        }
    }

    static void requestClaim(String id, boolean weekly) {
        if (id == null || !CHALLENGE_ID.matcher(id).matches()) return;
        String cycle = weekly ? snapshot.weeklyCycle() : snapshot.dailyCycle();
        if (!cycle.isEmpty()) sendRequest("claim:" + cycle + ":" + id);
    }

    static void requestMilestone(int level) {
        if (level >= 1 && level <= 100) sendRequest("milestone:" + level);
    }

    static void requestSync() {
        sendRequest("sync");
    }

    private static void sendRequest(String request) {
        if (ClientPlayNetworking.canSend(ChallengeNetworking.REQUEST_ID)) {
            ClientPlayNetworking.send(new ChallengeNetworking.RequestPayload(request));
        } else {
            CobbleverseChallenges.LOGGER.warn("The server does not support Daily Quest requests.");
        }
    }

    record Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                    List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer) {
        private static final Snapshot EMPTY = new Snapshot(0, 0, "", "", List.of(), List.of(), List.of(), null);

        private static Snapshot read(JsonObject json) {
            return new Snapshot(number(json.get("dailyReset")), number(json.get("weeklyReset")),
                string(json, "dailyCycle"), string(json, "weeklyCycle"),
                readMissions(json.get("daily"), false), readMissions(json.get("weekly"), false),
                readMissions(json.get("history"), true), GSON.fromJson(json.get("trainer"), View.class));
        }
    }

    record Mission(Details details, int progress, boolean claimed, List<String> stages) {
        boolean ready() {
            return !claimed && details.amount() > 0 && progress >= details.amount();
        }
    }

    record Details(String id, String title, String description, String objective, String difficulty, String action,
                   int amount, int dollars, int trainerXp, boolean optional, List<Reward> rewards) {
    }

    record Reward(String itemId, int count) {
    }

    private static List<Mission> readMissions(JsonElement array, boolean history) {
        if (array == null || !array.isJsonArray()) return List.of();
        List<Mission> missions = new ArrayList<>();
        for (JsonElement element : array.getAsJsonArray()) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            JsonElement claimedElement = row.get("claimed");
            boolean claimed = claimedElement != null && claimedElement.isJsonPrimitive() && claimedElement.getAsBoolean();
            if (history && !claimed) continue;
            String id = string(row, "id");
            if (!CHALLENGE_ID.matcher(id).matches()) continue;
            int amount = positiveInt(row.get("amount"));
            Details details = new Details(id, string(row, "title"), string(row, "description"), string(row, "objective"),
                string(row, "difficulty"),
                string(row, "action"), amount, positiveInt(row.get("cobbleDollars")), positiveInt(row.get("trainerXp")),
                row.has("optional") && row.get("optional").getAsBoolean(), readRewards(row));
            List<String> stages = new ArrayList<>();
            JsonElement stageData = row.get("stages");
            if (stageData != null && stageData.isJsonArray()) {
                for (JsonElement entry : stageData.getAsJsonArray()) {
                    if (stages.size() >= 4 || !entry.isJsonObject()) break;
                    var stage = entry.getAsJsonObject();
                    int needed = positiveInt(stage.get("amount"));
                    stages.add(Math.min(needed, positiveInt(stage.get("progress"))) + "/" + needed);
                }
            }
            missions.add(new Mission(details, Math.min(amount, positiveInt(row.get("progress"))), claimed, List.copyOf(stages)));
        }
        return List.copyOf(missions);
    }

    private static List<Reward> readRewards(JsonObject row) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int candy = positiveInt(row.get("rareCandy"));
        if (candy > 0) counts.put(RARE_CANDY, candy);
        JsonElement items = row.get("items");
        if (items != null && items.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : items.getAsJsonObject().entrySet()) {
                int count = positiveInt(entry.getValue());
                if (count > 0) {
                    counts.merge(entry.getKey(), count, (left, right) -> (int) Math.min(Integer.MAX_VALUE, (long) left + right));
                }
            }
        }
        return counts.entrySet().stream().map(entry -> new Reward(entry.getKey(), entry.getValue())).toList();
    }

    private static String string(JsonObject row, String key) {
        JsonElement element = row.get(key);
        return element != null && element.isJsonPrimitive() ? element.getAsString() : "";
    }

    private static int positiveInt(JsonElement element) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, number(element)));
    }

    private static long number(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) return 0;
        try {
            return element.getAsLong();
        } catch (NumberFormatException malformedNumber) {
            return 0;
        }
    }
}

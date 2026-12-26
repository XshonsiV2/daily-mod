package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.ChallengeNetworking;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.DailyChest;
import com.cobbleverse.challenges.MasterCircuit;
import com.cobbleverse.challenges.PokemonOfTheDay;
import com.cobbleverse.challenges.TrainerJournal;
import com.cobbleverse.challenges.TrainerProgress.View;
import com.cobbleverse.challenges.VoluntaryChallenges;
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
            client.execute(() -> {
                QuestHud.clear();
                ChallengeScreen.resetSessionState();
                update(client, Snapshot.EMPTY);
            }));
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
        if (snapshot != Snapshot.EMPTY && next != Snapshot.EMPTY) {
            QuestHud.update(snapshot, next);
            String notice = QuestHud.notice(snapshot, next);
            if (notice != null && client.player != null) client.player.sendMessage(net.minecraft.text.Text.literal(notice), true);
        }
        snapshot = next;
        if (client.currentScreen instanceof ChallengeScreen screen) {
            screen.update(next);
        }
    }

    static void requestClaim(String id, String tab) {
        if (id == null || !CHALLENGE_ID.matcher(id).matches()) return;
        String cycle = snapshot.cycle(tab);
        if (!cycle.isEmpty()) sendRequest("claim:" + cycle + ":" + id);
    }

    static void requestMilestone(int level) {
        if (level >= 1 && level <= 100) sendRequest("milestone:" + level);
    }

    static void requestDailyChestOpen() {
        String cycle = snapshot.dailyCycle();
        if (cycle != null && !cycle.isEmpty()) sendRequest("daily_chest:" + cycle);
    }

    static void requestVoluntaryStart(String id, String type) {
        if (!VoluntaryChallenges.isValidId(id)) return;
        if (VoluntaryChallenges.MONOTYPE.equals(id)) {
            if (!VoluntaryChallenges.isValidType(type)) return;
            sendRequest("voluntary:start:" + id + ":" + type.toLowerCase(java.util.Locale.ROOT));
        } else {
            sendRequest("voluntary:start:" + id);
        }
    }

    static void requestVoluntaryAbandon() {
        sendRequest("voluntary:abandon");
    }

    static void requestVoluntaryClaim(String id) {
        String cycle = snapshot.weeklyCycle();
        if (VoluntaryChallenges.isValidId(id) && cycle != null && !cycle.isEmpty()) {
            sendRequest("voluntary:claim:" + cycle + ":" + id);
        }
    }

    static void requestCircuitPin(int lineIndex) {
        if (lineIndex < 0) sendRequest("circuit:pin:none");
        else if (lineIndex < MasterCircuit.LINES.length) sendRequest("circuit:pin:" + lineIndex);
    }

    static void requestCircuitFinaleStart(String finaleId) {
        if (MasterCircuit.isValidFinale(finaleId)) {
            sendRequest("circuit:finale:start:" + finaleId);
        }
    }

    static void requestCircuitFinaleRestart() {
        sendRequest("circuit:finale:restart");
    }

    static void requestCircuitFeaturePostcard(String postcardId) {
        if (postcardId != null && postcardId.length() <= 64) {
            sendRequest("circuit:feature:" + postcardId);
        }
    }

    static void requestAtlasAccept() {
        sendRequest("atlas:accept");
    }

    static void requestAtlasClaim(String id) {
        if (id != null && id.matches("cv52_[a-f0-9]{16}")) sendRequest("atlas:claim:" + id);
    }

    static void requestChronicleClaim(String id) {
        if (id != null && id.matches("chr_[a-z0-9_]{3,64}")) sendRequest("chronicle:claim:" + id);
    }

    static void requestChronicleTitle(String titleId) {
        if (titleId != null && titleId.matches("(?:title|dist)_[a-z0-9_]{3,44}")) sendRequest("chronicle:title:" + titleId);
    }

    static void requestChronicleAction(String chronicleId, String action, String arg) {
        if (action == null || !action.matches("[a-z0-9_]{2,28}")) return;
        String cid = chronicleId == null ? "" : chronicleId;
        if (!cid.isEmpty() && !cid.matches("chr_[a-z0-9_]{3,64}")) return;
        String safeArg = arg == null ? "" : arg;
        String payload = safeArg.isEmpty() ? (cid + ":" + action) : (cid + ":" + action + ":" + safeArg);
        if (payload.length() <= 110) sendRequest("chronicle:action:" + payload);
    }

    static void requestEchoes(String subcommand) {
        if (subcommand != null && !subcommand.isBlank() && subcommand.length() <= 118) {
            sendRequest("echoes:" + subcommand);
        }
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
                    List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                    ClientAtlasState atlas, TrainerJournal.View journal, DailyChest.View dailyChest,
                    VoluntaryChallenges.View voluntary, PokemonOfTheDay.View dailyPokemon,
                    MasterCircuit.View circuit) {
        private static final Snapshot EMPTY = new Snapshot(0, 0, "", "", List.of(), List.of(), List.of(), List.of(), null, ClientAtlasState.EMPTY, null, null, null, null, null);

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, ClientAtlasState.EMPTY, null, null, null, null, null);
        }

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                 ClientAtlasState atlas) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, atlas, null, null, null, null, null);
        }

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                 ClientAtlasState atlas, TrainerJournal.View journal) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, atlas, journal, null, null, null, null);
        }

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                 ClientAtlasState atlas, TrainerJournal.View journal, DailyChest.View dailyChest) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, atlas, journal, dailyChest, null, null, null);
        }

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                 ClientAtlasState atlas, TrainerJournal.View journal, DailyChest.View dailyChest,
                 VoluntaryChallenges.View voluntary) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, atlas, journal, dailyChest, voluntary, null, null);
        }

        Snapshot(long dailyReset, long weeklyReset, String dailyCycle, String weeklyCycle,
                 List<Mission> main, List<Mission> daily, List<Mission> weekly, List<Mission> history, View trainer,
                 ClientAtlasState atlas, TrainerJournal.View journal, DailyChest.View dailyChest,
                 VoluntaryChallenges.View voluntary, PokemonOfTheDay.View dailyPokemon) {
            this(dailyReset, weeklyReset, dailyCycle, weeklyCycle, main, daily, weekly, history, trainer, atlas, journal, dailyChest, voluntary, dailyPokemon, null);
        }

        String cycle(String tab) {
            return switch (tab) {
                case "main" -> "main";
                case "weekly" -> weeklyCycle;
                case "daily" -> dailyCycle;
                default -> "";
            };
        }

        static Snapshot read(JsonObject json) {
            TrainerJournal.View journal = json.has("journal") && json.get("journal").isJsonObject()
                ? GSON.fromJson(json.get("journal"), TrainerJournal.View.class) : null;
            DailyChest.View dailyChest = json.has("dailyChest") && json.get("dailyChest").isJsonObject()
                ? GSON.fromJson(json.get("dailyChest"), DailyChest.View.class) : null;
            VoluntaryChallenges.View voluntary = json.has("voluntary") && json.get("voluntary").isJsonObject()
                ? GSON.fromJson(json.get("voluntary"), VoluntaryChallenges.View.class) : null;
            PokemonOfTheDay.View dailyPokemon = json.has("dailyPokemon") && json.get("dailyPokemon").isJsonObject()
                ? GSON.fromJson(json.get("dailyPokemon"), PokemonOfTheDay.View.class) : null;
            MasterCircuit.View circuit = json.has("circuit") && json.get("circuit").isJsonObject()
                ? GSON.fromJson(json.get("circuit"), MasterCircuit.View.class) : null;
            return new Snapshot(number(json.get("dailyReset")), number(json.get("weeklyReset")),
                string(json, "dailyCycle"), string(json, "weeklyCycle"),
                readMissions(json.get("main"), false), readMissions(json.get("daily"), false), readMissions(json.get("weekly"), false),
                readMissions(json.get("history"), true), GSON.fromJson(json.get("trainer"), View.class),
                ClientAtlasState.read(json.get("atlas")), journal, dailyChest, voluntary, dailyPokemon, circuit);
        }
    }

    record Stage(int progress, int amount) {
        String counter() {
            return progress + "/" + amount;
        }

        boolean complete() {
            return amount > 0 && progress >= amount;
        }
    }

    record Mission(Details details, int progress, boolean claimed, boolean locked, boolean pending, List<Stage> stages) {
        boolean ready() {
            return !locked && !claimed && details.amount() > 0 && progress >= details.amount();
        }

        boolean finished() {
            return claimed || ready();
        }
    }

    record Details(String id, String title, String description, String objective, String difficulty, String action,
                   int amount, int dollars, int trainerXp, boolean optional, List<Reward> rewards,
                   String chapter, String chapterTitle, List<String> requires, String story, String ending) {
    }

    record Reward(String itemId, int count) {
    }

    private static List<Mission> readMissions(JsonElement array, boolean history) {
        if (array == null || !array.isJsonArray()) return List.of();
        List<Mission> missions = new ArrayList<>();
        for (JsonElement element : array.getAsJsonArray()) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            boolean claimed = flag(row, "claimed");
            if (history && !claimed) continue;
            String id = string(row, "id");
            if (!CHALLENGE_ID.matcher(id).matches()) continue;
            int amount = positiveInt(row.get("amount"));
            Details details = new Details(id, string(row, "title"), string(row, "description"), string(row, "objective"),
                string(row, "difficulty"),
                string(row, "action"), amount, positiveInt(row.get("cobbleDollars")), positiveInt(row.get("trainerXp")),
                flag(row, "optional"), readRewards(row), string(row, "chapter"), string(row, "chapterTitle"),
                prerequisites(row), string(row, "story"), string(row, "ending"));
            List<Stage> stages = new ArrayList<>();
            JsonElement stageData = row.get("stages");
            if (stageData != null && stageData.isJsonArray()) {
                for (JsonElement entry : stageData.getAsJsonArray()) {
                    if (stages.size() >= 4 || !entry.isJsonObject()) break;
                    var stage = entry.getAsJsonObject();
                    int needed = positiveInt(stage.get("amount"));
                    stages.add(new Stage(Math.min(needed, positiveInt(stage.get("progress"))), needed));
                }
            }
            missions.add(new Mission(details, Math.min(amount, positiveInt(row.get("progress"))), claimed,
                flag(row, "locked"), claimed && flag(row, "pending"), List.copyOf(stages)));
        }
        return List.copyOf(missions);
    }

    private static boolean flag(JsonObject object, String key) {
        JsonElement element = object.get(key);
        return element != null && element.isJsonPrimitive() && element.getAsBoolean();
    }

    private static List<String> prerequisites(JsonObject row) {
        if (!(row.get("requires") instanceof com.google.gson.JsonArray array)) return List.of();
        List<String> ids = new ArrayList<>();
        for (JsonElement element : array) {
            if (element.isJsonPrimitive() && CHALLENGE_ID.matcher(element.getAsString()).matches()) {
                ids.add(element.getAsString());
            }
        }
        return List.copyOf(ids);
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

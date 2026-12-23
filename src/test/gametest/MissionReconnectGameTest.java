package com.cobbleverse.challenges;

import com.google.gson.JsonParser;
import fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.net.InetAddress;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class MissionReconnectGameTest implements FabricGameTest {
    // Manually driven by the Modrinth QA client. The test listens only on loopback.
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE, tickLimit = 4800)
    public void reconnectWithPendingMissionReward(TestContext context) throws Exception {
        var server = context.getWorld().getServer();
        var manager = CobbleverseChallenges.manager();
        var spawn = context.getAbsolutePos(new BlockPos(0, 5, 0));
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                context.getWorld().setBlockState(spawn.add(dx, -1, dz), Blocks.STONE.getDefaultState());
            }
        }
        server.setOnlineMode(false);
        server.getNetworkIo().bind(InetAddress.getLoopbackAddress(), 25586);
        CobbleverseChallenges.LOGGER.info("QA_LISTENING on loopback port 25586");
        var phases = new Session();
        context.runAtEveryTick(() -> {
            // GameTest advances faster than wall time. Pace this manually driven fixture.
            java.util.concurrent.locks.LockSupport.parkNanos(45_000_000L);
            var player = server.getPlayerManager().getPlayerList().stream().findFirst().orElse(null);
            if (player == null) {
                if (phases.credited) phases.disconnected = true;
                return;
            }
            var wallet = (CobbleDollarsPlayer) player;
            var snapshot = JsonParser.parseString(manager.snapshot(player)).getAsJsonObject();
            if (phases.mission == null) {
                player.teleport(context.getWorld(), spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
                var inventory = player.getInventory();
                for (int slot = 0; slot < inventory.main.size(); slot++) inventory.setStack(slot, new ItemStack(Items.STONE, 64));
                var mission = snapshot.getAsJsonArray("daily").asList().stream().map(row -> row.getAsJsonObject())
                    .filter(row -> row.getAsJsonObject("items").size() == 1
                        && row.get("rareCandy").getAsInt() == 0 && row.get("cobbleDollars").getAsInt() > 0)
                    .findFirst().orElseThrow();
                phases.mission = mission.get("id").getAsString();
                var item = mission.getAsJsonObject("items").entrySet().iterator().next();
                phases.item = Registries.ITEM.get(Identifier.of(item.getKey()));
                phases.amount = item.getValue().getAsInt();
                phases.balance = wallet.cobbleDollars$getCobbleDollars().add(mission.get("cobbleDollars").getAsBigInteger());
                seedCompletedMission(manager, player.getUuid(), phases.mission, mission.get("amount").getAsInt());
                manager.sync(player);
                CobbleverseChallenges.LOGGER.info("QA_READY mission {}", phases.mission);
                return;
            }
            if (!phases.credited) {
                var mission = snapshot.getAsJsonArray("daily").asList().stream().map(row -> row.getAsJsonObject())
                    .filter(row -> row.get("id").getAsString().equals(phases.mission)).findFirst().orElseThrow();
                if (!mission.get("claimed").getAsBoolean()) return;
                context.assertEquals(phases.balance, wallet.cobbleDollars$getCobbleDollars(), "Cash credited once");
                context.assertEquals(0, player.getInventory().count(phases.item), "Full inventory defers the item reward");
                context.assertTrue(mission.get("pending").getAsBoolean(), "Deferred status reaches journal");
                phases.credited = true;
                CobbleverseChallenges.LOGGER.info("QA_PENDING mission {}", phases.mission);
            } else if (phases.disconnected) {
                context.assertEquals(phases.balance, wallet.cobbleDollars$getCobbleDollars(), "Cash persisted after TCP reconnect");
                player.getInventory().setStack(0, ItemStack.EMPTY);
                player.getInventory().setStack(1, ItemStack.EMPTY);
                phases.disconnected = false;
                context.waitAndRun(50, () -> {
                    context.assertEquals(phases.balance, wallet.cobbleDollars$getCobbleDollars(), "No duplicate cash on retry");
                    context.assertEquals(phases.amount, player.getInventory().count(phases.item), "Pending items delivered once after reconnect");
                    var updated = JsonParser.parseString(manager.snapshot(player)).getAsJsonObject();
                    context.assertFalse(updated.getAsJsonArray("daily").asList().stream()
                        .anyMatch(row -> row.getAsJsonObject().has("pending")), "Delivery clears pending status");
                    CobbleverseChallenges.LOGGER.info("QA_RECOVERED mission {}", phases.mission);
                    context.complete();
                });
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void seedCompletedMission(ChallengeManager manager, java.util.UUID uuid, String id, int amount) {
        try {
            Field players = ChallengeManager.class.getDeclaredField("players");
            players.setAccessible(true);
            Object state = ((Map<?, ?>) players.get(manager)).get(uuid);
            Field progress = state.getClass().getDeclaredField("dailyProgress");
            progress.setAccessible(true);
            ((Map<String, Integer>) progress.get(state)).put(id, amount);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static final class Session {
        String mission;
        Item item;
        int amount;
        BigInteger balance;
        boolean credited;
        boolean disconnected;
    }
}

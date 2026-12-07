package com.cobbleverse.challenges;

import fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.registry.Registries;

public final class MilestonePayoutGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void fullAndPartialInventorySurviveReload(TestContext context) throws Exception {
        var server = context.getWorld().getServer();
        var player = context.createMockCreativeServerPlayerInWorld();
        var config = new TrainerProgress.Config();
        for (var reward : config.milestones) {
            for (var item : reward.items()) {
                context.assertTrue(Registries.ITEM.containsId(Identifier.of(item.item())), "Unregistered " + item.item());
            }
        }
        var milestone = config.milestones.getFirst();
        var ball = Registries.ITEM.get(Identifier.of("cobblemon", "great_ball"));
        var candy = Registries.ITEM.get(Identifier.of("cobblemon", "exp_candy_s"));
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.main.size(); slot++) inventory.setStack(slot, new ItemStack(Items.STONE, 64));
        inventory.setStack(0, new ItemStack(ball, ball.getMaxCount()));
        var wallet = (CobbleDollarsPlayer) player;
        var startingBalance = wallet.cobbleDollars$getCobbleDollars();
        var save = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(player.getUuidAsString() + ".dat");
        String restartPhase = System.getProperty("dailyquest.gametest.restart");
        Path restartFixture = Path.of("payout-restart.dat");
        if ("resume".equals(restartPhase)) {
            player.readNbt(NbtIo.readCompressed(restartFixture, NbtSizeTracker.ofUnlimitedBytes()));
            inventory.setStack(1, ItemStack.EMPTY);
            inventory.setStack(2, ItemStack.EMPTY);
            context.assertTrue(MilestonePayout.deliver(server, player, milestone), "Restart delivers outstanding items");
            context.assertEquals(BigInteger.valueOf(5000), wallet.cobbleDollars$getCobbleDollars(), "Restart preserves exactly one cash payment");
            context.assertEquals(ball.getMaxCount() + 10, inventory.count(ball), "Restart delivers the ten outstanding Balls");
            context.assertEquals(5, inventory.count(candy), "Restart delivers the five outstanding Candies");
            context.complete();
            return;
        }
        if ("halt".equals(restartPhase)) wallet.cobbleDollars$setCobbleDollars(BigInteger.ZERO);

        context.assertFalse(MilestonePayout.deliver(server, player, milestone), "Full inventory should defer all items");
        if ("halt".equals(restartPhase)) {
            MilestonePayout.writeCheckpoint(restartFixture.toAbsolutePath(), NbtIo.readCompressed(save, NbtSizeTracker.ofUnlimitedBytes()));
            Runtime.getRuntime().halt(42);
        }
        player.readNbt(NbtIo.readCompressed(save, NbtSizeTracker.ofUnlimitedBytes()));
        context.assertEquals(startingBalance.add(BigInteger.valueOf(5000)), wallet.cobbleDollars$getCobbleDollars(),
            "Cash persisted before any items");
        inventory.getStack(0).decrement(2);
        context.assertFalse(MilestonePayout.deliver(server, player, milestone), "Only two Balls fit");
        player.readNbt(NbtIo.readCompressed(save, NbtSizeTracker.ofUnlimitedBytes()));
        context.assertEquals(ball.getMaxCount(), inventory.getStack(0).getCount(), "Two Balls were inserted before reload");

        inventory.setStack(1, ItemStack.EMPTY);
        inventory.setStack(2, ItemStack.EMPTY);
        context.assertTrue(MilestonePayout.deliver(server, player, milestone), "All remaining items fit after reloading");
        player.readNbt(NbtIo.readCompressed(save, NbtSizeTracker.ofUnlimitedBytes()));
        context.assertTrue(MilestonePayout.deliver(server, player, milestone), "Repeated delivery returns the persisted receipt");
        context.assertEquals(startingBalance.add(BigInteger.valueOf(5000)), wallet.cobbleDollars$getCobbleDollars(),
            "Cash was not credited twice");
        context.assertEquals(8, inventory.count(ball) - ball.getMaxCount(), "Only the eight remaining Balls were delivered");
        context.assertEquals(5, inventory.count(candy), "Candy was delivered once");

        var second = config.milestones.get(1);
        var ultra = Registries.ITEM.get(Identifier.of("cobblemon", "ultra_ball"));
        inventory.setStack(3, new ItemStack(ultra, 55));
        inventory.setStack(4, ItemStack.EMPTY);
        inventory.setStack(5, ItemStack.EMPTY);
        var priorSave = save.resolveSibling(save.getFileName() + ".test-backup");
        Files.move(save, priorSave);
        Files.createDirectory(save);
        try {
            MilestonePayout.deliver(server, player, second);
            context.assertTrue(false, "Writing over a directory should fail");
        } catch (IOException expected) {
            context.assertEquals(startingBalance.add(BigInteger.valueOf(5000)), wallet.cobbleDollars$getCobbleDollars(),
                "Failed checkpoint restores the original balance");
            context.assertEquals(55, inventory.count(ultra), "Failed checkpoint restores the modified stack and empty slots");
        } finally {
            Files.delete(save);
            Files.move(priorSave, save);
        }
        context.assertTrue(MilestonePayout.deliver(server, player, second), "Retry persists the second reward");
        context.assertEquals(startingBalance.add(BigInteger.valueOf(15000)), wallet.cobbleDollars$getCobbleDollars(),
            "Retry credits exactly the second reward");
        context.assertEquals(65, inventory.count(ultra), "Retry delivers each remaining item once");
        context.complete();
    }
}

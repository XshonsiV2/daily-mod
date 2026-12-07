package com.cobbleverse.challenges;

import com.cobbleverse.challenges.TrainerProgress.Milestone;
import com.cobbleverse.challenges.TrainerProgress.MilestoneItem;
import fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;

final class MilestonePayout {
    private static final Identifier RECEIPT_ID = Identifier.of("cobbleverse_challenges", "milestone_payouts");
    private static AttachmentType<NbtCompound> receiptsAttachment;

    private MilestonePayout() {
    }

    static void register() {
        // Register before any player data is loaded, including when the first login has a pending payout.
        receiptsAttachment = AttachmentRegistry.<NbtCompound>builder().persistent(NbtCompound.CODEC).copyOnDeath()
            .buildAndRegister(RECEIPT_ID);
    }

    static boolean deliver(MinecraftServer server, ServerPlayerEntity player, Milestone milestone) throws IOException {
        return deliver(server, player, Integer.toString(milestone.level()), milestone.cobbleDollars(), milestone.items());
    }

    static boolean deliver(MinecraftServer server, ServerPlayerEntity player, String key, int dollars,
                           List<MilestoneItem> items) throws IOException {
        NbtCompound before = player.getAttached(receiptsAttachment);
        NbtCompound receipts = before == null ? new NbtCompound() : before.copy();
        NbtCompound receipt = receipts.getCompound(key);
        if (receipt.getBoolean("Complete")) return true;

        PlayerInventory inventory = player.getInventory();
        var backup = new ArrayList<ItemStack>(inventory.size());
        for (int i = 0; i < inventory.size(); i++) backup.add(inventory.getStack(i).copy());
        var wallet = (CobbleDollarsPlayer) player;
        BigInteger previousBalance = null;
        try {
            if (!receipt.getBoolean("Currency") && dollars > 0) {
                previousBalance = wallet.cobbleDollars$getCobbleDollars();
                wallet.cobbleDollars$setCobbleDollars(previousBalance.add(BigInteger.valueOf(dollars)));
                receipt.putBoolean("Currency", true);
            }

            int[] delivered = receipt.getIntArray("Items");
            if (delivered.length != items.size()) delivered = new int[items.size()];
            boolean changed = previousBalance != null;
            boolean complete = true;
            for (int i = 0; i < delivered.length; i++) {
                var reward = items.get(i);
                int remaining = reward.count() - delivered[i];
                if (remaining <= 0) continue;
                var id = Identifier.tryParse(reward.item());
                var item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
                if (item == null) {
                    complete = false;
                    continue;
                }
                int inserted = insert(inventory, new ItemStack(item, remaining));
                delivered[i] += inserted;
                changed |= inserted > 0;
                complete &= inserted == remaining;
            }
            if (!changed) return complete;
            receipt.putIntArray("Items", delivered);
            receipt.putBoolean("Complete", complete);
            receipts.put(key, receipt);
            player.setAttached(receiptsAttachment, receipts);
            checkpoint(server, player, receipts);
            return complete;
        } catch (IOException | RuntimeException exception) {
            for (int i = 0; i < backup.size(); i++) inventory.setStack(i, backup.get(i));
            player.setAttached(receiptsAttachment, before);
            if (previousBalance != null) wallet.cobbleDollars$setCobbleDollars(previousBalance);
            throw exception;
        }
    }

    static void forgetReceipt(ServerPlayerEntity player, String key) {
        NbtCompound saved = player.getAttached(receiptsAttachment);
        if (saved == null || !saved.contains(key)) return;
        NbtCompound updated = saved.copy();
        updated.remove(key);
        player.setAttached(receiptsAttachment, updated);
    }

    // Leave uninserted items in the durable payout instead of spawning independent entities.
    private static int insert(PlayerInventory inventory, ItemStack reward) {
        int original = reward.getCount();
        while (!reward.isEmpty()) {
            int slot = inventory.getOccupiedSlotWithRoomForStack(reward);
            if (slot == -1) {
                slot = inventory.getEmptySlot();
                if (slot == -1) break;
            }
            ItemStack existing = inventory.getStack(slot);
            if (existing.isEmpty()) {
                int count = Math.min(reward.getCount(), reward.getMaxCount());
                inventory.setStack(slot, reward.split(count));
            } else {
                int count = Math.min(reward.getCount(), existing.getMaxCount() - existing.getCount());
                if (count <= 0) break;
                existing.increment(count);
                reward.decrement(count);
            }
        }
        return original - reward.getCount();
    }

    private static void checkpoint(MinecraftServer server, ServerPlayerEntity player, NbtCompound receipts) throws IOException {
        NbtCompound playerData = player.writeNbt(new NbtCompound());
        if (!receipts.equals(playerData.getCompound(AttachmentTarget.NBT_ATTACHMENT_KEY).getCompound(RECEIPT_ID.toString()))) {
            throw new IOException("Missing milestone payout receipt in player data");
        }
        if (server.isHost(player.getGameProfile())) {
            // The integrated host loads Data.Player from level.dat before consulting playerdata.
            Path path = server.getSavePath(WorldSavePath.LEVEL_DAT);
            NbtCompound world = NbtIo.readCompressed(path, NbtSizeTracker.of(64L * 1024 * 1024));
            if (!world.contains("Data", NbtElement.COMPOUND_TYPE)) throw new IOException("Missing level.dat Data");
            world.getCompound("Data").put("Player", playerData);
            writeCheckpoint(path, world);
        } else {
            Path path = server.getSavePath(WorldSavePath.PLAYERDATA).resolve(player.getUuidAsString() + ".dat");
            writeCheckpoint(path, playerData);
        }
    }

    static void writeCheckpoint(Path path, NbtCompound data) throws IOException {
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), "milestone-", ".tmp");
        boolean committed = false;
        try {
            NbtIo.writeCompressed(data, temporary);
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            committed = true;
        } finally {
            if (!committed) Files.deleteIfExists(temporary);
        }
    }
}

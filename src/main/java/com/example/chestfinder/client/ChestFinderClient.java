package com.example.chestfinder.client;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public class ChestFinderClient implements ClientModInitializer {
    record Entry(int x, int y, int z, long time, Map<String, Integer> items) {}

    private static final Gson GSON = new Gson();
    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("chestfinder.json");
    private Map<String, Map<String, Entry>> data = new HashMap<>();
    private boolean canSave = true;
    private BlockPos clicked;
    private long clickedAt;

    @Override
    public void onInitializeClient() {
        load();
        StructureFinder.register();

        var openKey = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.registerKeyMapping(
                new net.minecraft.client.KeyMapping("key.chestfinder.open",
                        com.mojang.blaze3d.platform.InputConstants.KEY_G,
                        net.minecraft.client.KeyMapping.Category.MISC));
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.consumeClick()) {
                if (client.player == null) continue;
                client.gui.setScreen(new ItemScreen(id -> search(id,
                        line -> client.player.sendSystemMessage(Component.literal(line)))));
            }
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide()) {
                BlockPos pos = hit.getBlockPos();
                clicked = level.getBlockEntity(pos) instanceof Container ? pos.immutable() : null;
                clickedAt = System.currentTimeMillis();
            }
            return InteractionResult.PASS;
        });

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> gui) || screen instanceof InventoryScreen) return;
            if (clicked == null || System.currentTimeMillis() - clickedAt > 2000) return;
            BlockPos pos = mainPos(client, clicked);
            // Запоминаем содержимое в момент закрытия окна
            ScreenEvents.remove(screen).register(closed -> remember(client, gui, pos));
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) ->
            dispatcher.register(ClientCommands.literal("chestfind")
                .then(ClientCommands.argument("item", ItemArgument.item(registry)).executes(ctx -> {
                    var item = ctx.getArgument("item", net.minecraft.commands.arguments.item.ItemInput.class)
                            .item().value();
                    search(BuiltInRegistries.ITEM.getKey(item).toString(),
                            line -> ctx.getSource().sendFeedback(Component.literal(line)));
                    return 1;
                }))));
    }

    // У двойного сундука всегда берём одну и ту же половину
    private BlockPos mainPos(Minecraft client, BlockPos pos) {
        BlockState state = client.level.getBlockState(pos);
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
            if (other.asLong() < pos.asLong()) return other;
        }
        return pos;
    }

    private String worldKey(Minecraft client) {
        String world = client.getSingleplayerServer() != null
                ? client.getSingleplayerServer().getWorldData().getLevelName()
                : client.getCurrentServer() != null ? client.getCurrentServer().ip : "unknown";
        return world + "|" + client.level.dimension().identifier();
    }

    private void remember(Minecraft client, AbstractContainerScreen<?> gui, BlockPos pos) {
        if (client.level == null) return;
        Map<String, Integer> items = new HashMap<>();
        for (Slot slot : gui.getMenu().slots) {
            if (slot.container instanceof Inventory || slot.getItem().isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).toString();
            items.merge(id, slot.getItem().getCount(), Integer::sum);
        }
        data.computeIfAbsent(worldKey(client), k -> new HashMap<>()).put(pos.toShortString(),
                new Entry(pos.getX(), pos.getY(), pos.getZ(), System.currentTimeMillis(), items));
        save();
    }

    private void search(String id, java.util.function.Consumer<String> out) {
        Minecraft client = Minecraft.getInstance();
        BlockPos me = client.player.blockPosition();
        var found = data.getOrDefault(worldKey(client), Map.of()).values().stream()
                .filter(e -> e.items().containsKey(id))
                .sorted(java.util.Comparator.comparingDouble(e -> me.distSqr(new BlockPos(e.x(), e.y(), e.z()))))
                .toList();
        for (Entry e : found) {
            long minutes = (System.currentTimeMillis() - e.time()) / 60000;
            int distance = (int) Math.sqrt(me.distSqr(new BlockPos(e.x(), e.y(), e.z())));
            out.accept(e.x() + " " + e.y() + " " + e.z() + ": " + e.items().get(id) + " шт., "
                    + distance + " бл., видел " + minutes + " мин. назад");
        }
        if (found.isEmpty()) out.accept("В открытых тобой сундуках этого нет.");
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            var type = new TypeToken<Map<String, Map<String, Entry>>>() {}.getType();
            Map<String, Map<String, Entry>> loaded = GSON.fromJson(Files.readString(file), type);
            if (loaded != null) data = loaded;
        } catch (Exception e) {
            canSave = false; // не затираем файл, который не смогли прочитать
            System.err.println("[ChestFinder] Не удалось прочитать базу: " + e);
        }
    }

    private void save() {
        if (!canSave) return;
        try {
            Files.writeString(file, GSON.toJson(data));
        } catch (Exception e) {
            System.err.println("[ChestFinder] Не удалось сохранить базу: " + e);
        }
    }
}

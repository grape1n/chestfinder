package com.example.chestfinder.client;

import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

public final class StructureFinder {
    // spacing/separation в чанках; triangular - тип разброса; freq - частота появления
    record S(String name, String dim, int spacing, int separation, int salt,
             boolean triangular, float freq, boolean outpost) {}

    private static S s(String name, String dim, int sp, int sep, int salt) {
        return new S(name, dim, sp, sep, salt, false, 1f, false);
    }

    private static S mod(String name, int sp, int sep, int salt, float freq) {
        return new S(name, "overworld", sp, sep, salt, false, freq, false);
    }

    private static final List<S> ALL = List.of(
            mod("onigashima", 44, 18, 1745203917, 0.02f),
            mod("sky_island", 40, 14, 1741201923, 0.333f),
            mod("marineford", 64, 28, 1630947512, 0.12f),
            mod("coliseum", 48, 20, 1268411735, 0.05f),
            mod("heat_and_cold", 56, 24, 394185226, 0.15f),
            mod("coral_island", 56, 20, 530771946, 0.1f),
            mod("hermit_island", 48, 18, 1588402731, 0.1f),
            mod("mink_camp", 44, 16, 771249503, 0.1f),
            mod("restaurant_island", 52, 20, 907316254, 0.1f),
            mod("ship_wreck", 68, 24, 1966413187, 0.1f),
            s("village", "overworld", 34, 8, 10387312),
            s("desert_pyramid", "overworld", 32, 8, 14357617),
            s("igloo", "overworld", 32, 8, 14357618),
            s("jungle_temple", "overworld", 32, 8, 14357619),
            s("swamp_hut", "overworld", 32, 8, 14357620),
            new S("pillager_outpost", "overworld", 32, 8, 165745296, false, 0.2f, true),
            s("ancient_city", "overworld", 24, 8, 20083232),
            s("shipwreck", "overworld", 24, 4, 165745295),
            s("ocean_ruin", "overworld", 20, 8, 14357621),
            s("ruined_portal", "overworld", 40, 15, 34222645),
            s("trail_ruins", "overworld", 34, 8, 83469867),
            s("trial_chambers", "overworld", 34, 12, 94251327),
            new S("monument", "overworld", 32, 5, 10387313, true, 1f, false),
            new S("mansion", "overworld", 80, 20, 10387319, true, 1f, false),
            s("fortress_or_bastion", "the_nether", 27, 4, 30084232),
            new S("end_city", "the_end", 20, 11, 10387313, true, 1f, false));

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("lootfind_seed.txt");
    private static Long seed;

    static void register() {
        try {
            seed = Long.parseLong(Files.readString(FILE).trim());
        } catch (Exception ignored) {
            // сид ещё не задан
        }
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var root = ClientCommands.literal("lootfind");
            root.then(ClientCommands.literal("seed")
                    .then(ClientCommands.argument("value", LongArgumentType.longArg()).executes(ctx -> {
                        seed = LongArgumentType.getLong(ctx, "value");
                        try {
                            Files.writeString(FILE, Long.toString(seed));
                        } catch (Exception e) {
                            say(ctx.getSource(), "Сид не сохранился: " + e.getMessage());
                        }
                        say(ctx.getSource(), "Сид принят: " + seed);
                        return 1;
                    })));
            for (S st : ALL) {
                root.then(ClientCommands.literal(st.name())
                        .executes(ctx -> find(ctx.getSource(), st)));
            }
            dispatcher.register(root);
        });
    }

    private static void say(FabricClientCommandSource source, String text) {
        source.sendFeedback(Component.literal(text));
    }

    private static int find(FabricClientCommandSource source, S st) {
        if (seed == null) {
            say(source, "Сначала задай сид: /lootfind seed <число>");
            return 0;
        }
        var mc = Minecraft.getInstance();
        if (!mc.level.dimension().identifier().getPath().equals(st.dim())) {
            say(source, "Эта структура в другом измерении: " + st.dim());
            return 0;
        }
        BlockPos me = mc.player.blockPosition();
        int myX = Math.floorDiv(me.getX() >> 4, st.spacing());
        int myZ = Math.floorDiv(me.getZ() >> 4, st.spacing());
        // редким структурам нужна большая область поиска
        int reach = st.freq() < 0.1f ? 40 : 15;

        List<BlockPos> found = new ArrayList<>();
        for (int rx = myX - reach; rx <= myX + reach; rx++) {
            for (int rz = myZ - reach; rz <= myZ + reach; rz++) {
                Random r = new Random(rx * 341873128712L + rz * 132897987541L + seed + st.salt());
                int limit = st.spacing() - st.separation();
                int x = rx * st.spacing() + offset(r, limit, st.triangular());
                int z = rz * st.spacing() + offset(r, limit, st.triangular());
                if (passes(st, x, z)) found.add(new BlockPos(x * 16 + 8, me.getY(), z * 16 + 8));
            }
        }
        found.sort(Comparator.comparingDouble(me::distSqr));
        say(source, st.name() + ", ближайшие точки (биом не проверен):");
        found.stream().limit(8).forEach(p -> say(source,
                "X " + p.getX() + "  Z " + p.getZ() + "  (" + (int) Math.sqrt(me.distSqr(p)) + " бл.)"));
        return found.size();
    }

    private static int offset(Random r, int limit, boolean triangular) {
        return triangular ? (r.nextInt(limit) + r.nextInt(limit)) / 2 : r.nextInt(limit);
    }

    private static boolean passes(S st, int x, int z) {
        if (st.freq() >= 1f) return true;
        if (st.outpost()) {
            Random r = new Random((long) ((x >> 4) ^ (z >> 4) << 4) ^ seed);
            r.nextInt();
            return r.nextInt((int) (1f / st.freq())) == 0;
        }
        Random r = new Random(st.salt() * 341873128712L + x * 132897987541L + seed + z);
        return r.nextFloat() < st.freq();
    }
}

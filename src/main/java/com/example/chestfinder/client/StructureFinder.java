package com.example.chestfinder.client;

import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BiomeTags;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;

public final class StructureFinder {
    // spacing/separation в чанках; triangular - тип разброса; freq - частота появления
    record S(String name, String dim, int spacing, int separation, int salt,
             boolean triangular, float freq, boolean outpost, boolean ocean) {}

    private static S s(String name, String dim, int sp, int sep, int salt) {
        return new S(name, dim, sp, sep, salt, false, 1f, false, false);
    }

    private static S mod(String name, int sp, int sep, int salt, float freq) {
        return new S(name, "overworld", sp, sep, salt, false, freq, false, false);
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
            new S("ship_wreck", "overworld", 68, 24, 1966413187, false, 0.1f, false, true),
            s("village", "overworld", 34, 8, 10387312),
            s("desert_pyramid", "overworld", 32, 8, 14357617),
            s("igloo", "overworld", 32, 8, 14357618),
            s("jungle_temple", "overworld", 32, 8, 14357619),
            s("swamp_hut", "overworld", 32, 8, 14357620),
            new S("pillager_outpost", "overworld", 32, 8, 165745296, false, 0.2f, true, false),
            s("ancient_city", "overworld", 24, 8, 20083232),
            new S("shipwreck", "overworld", 24, 4, 165745295, false, 1f, false, true),
            new S("ocean_ruin", "overworld", 20, 8, 14357621, false, 1f, false, true),
            s("ruined_portal", "overworld", 40, 15, 34222645),
            s("trail_ruins", "overworld", 34, 8, 83469867),
            s("trial_chambers", "overworld", 34, 12, 94251327),
            new S("monument", "overworld", 32, 5, 10387313, true, 1f, false, true),
            new S("mansion", "overworld", 80, 20, 10387319, true, 1f, false, false),
            s("fortress_or_bastion", "the_nether", 27, 4, 30084232),
            new S("end_city", "the_end", 20, 11, 10387313, true, 1f, false, false));

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("lootfind_seed.txt");
    private static final Path LOOTED_FILE = FabricLoader.getInstance().getConfigDir().resolve("lootfind_looted.txt");
    private static final Set<String> looted = new LinkedHashSet<>();
    private static Long seed;

    static void register() {
        try {
            seed = Long.parseLong(Files.readString(FILE).trim());
        } catch (Exception ignored) {
            // сид ещё не задан
        }
        try {
            looted.addAll(Files.readAllLines(LOOTED_FILE));
        } catch (Exception ignored) {
            // обчищенных пока нет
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
            root.then(ClientCommands.literal("looted").executes(ctx -> markLooted(ctx.getSource(), true)));
            root.then(ClientCommands.literal("unlooted").executes(ctx -> markLooted(ctx.getSource(), false)));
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

    private static String worldKey(Minecraft mc) {
        String world = mc.getSingleplayerServer() != null
                ? mc.getSingleplayerServer().getWorldData().getLevelName()
                : mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "unknown";
        return world + "|" + mc.level.dimension().identifier().getPath();
    }

    private static String lootKey(Minecraft mc, S st, BlockPos p) {
        return worldKey(mc) + "|" + st.name() + "|" + p.getX() + "|" + p.getZ();
    }

    private static List<BlockPos> candidates(S st, BlockPos me, int reach) {
        int myX = Math.floorDiv(me.getX() >> 4, st.spacing());
        int myZ = Math.floorDiv(me.getZ() >> 4, st.spacing());
        List<BlockPos> list = new ArrayList<>();
        for (int rx = myX - reach; rx <= myX + reach; rx++) {
            for (int rz = myZ - reach; rz <= myZ + reach; rz++) {
                Random r = new Random(rx * 341873128712L + rz * 132897987541L + seed + st.salt());
                int limit = st.spacing() - st.separation();
                int x = rx * st.spacing() + offset(r, limit, st.triangular());
                int z = rz * st.spacing() + offset(r, limit, st.triangular());
                if (passes(st, x, z)) list.add(new BlockPos(x * 16 + 8, me.getY(), z * 16 + 8));
            }
        }
        list.sort(Comparator.comparingDouble(me::distSqr));
        return list;
    }

    // 1 - океан, 0 - точно не океан, -1 - чанк не загружен, неизвестно
    private static int oceanState(Minecraft mc, BlockPos p) {
        if (mc.level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) == null) return -1;
        return mc.level.getBiome(new BlockPos(p.getX(), 62, p.getZ())).is(BiomeTags.IS_OCEAN) ? 1 : 0;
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
        List<BlockPos> shown = new ArrayList<>();
        int hidden = 0;
        for (BlockPos p : candidates(st, me, st.freq() < 0.1f ? 40 : 15)) {
            if (looted.contains(lootKey(mc, st, p))) { hidden++; continue; }
            if (st.ocean() && oceanState(mc, p) == 0) continue;
            shown.add(p);
        }
        say(source, st.name() + ", ближайшие точки" + (st.ocean()
                ? " (только океан; ? = биом пока неизвестен, лети и смотри):" : " (биом не проверен):"));
        shown.stream().limit(8).forEach(p -> {
            String mark = st.ocean() ? (oceanState(mc, p) == 1 ? "  [океан]" : "  [?]") : "";
            say(source, "X " + p.getX() + "  Z " + p.getZ() + "  (" + (int) Math.sqrt(me.distSqr(p)) + " бл.)" + mark);
        });
        if (hidden > 0) say(source, "Скрыто обчищенных: " + hidden);
        return shown.size();
    }

    private static int markLooted(FabricClientCommandSource source, boolean add) {
        if (seed == null) {
            say(source, "Сначала задай сид: /lootfind seed <число>");
            return 0;
        }
        var mc = Minecraft.getInstance();
        BlockPos me = mc.player.blockPosition();
        String best = null;
        double bestDist = 100 * 100;
        for (S st : ALL) {
            if (!mc.level.dimension().identifier().getPath().equals(st.dim())) continue;
            for (BlockPos p : candidates(st, me, 4)) {
                String key = lootKey(mc, st, p);
                if (add == looted.contains(key)) continue;
                double d = me.distSqr(p);
                if (d < bestDist) { bestDist = d; best = key; }
            }
        }
        if (best == null) {
            say(source, "В радиусе 100 блоков нет подходящей постройки.");
            return 0;
        }
        if (add) looted.add(best); else looted.remove(best);
        try {
            Files.write(LOOTED_FILE, looted);
        } catch (Exception e) {
            say(source, "Не удалось сохранить: " + e.getMessage());
        }
        say(source, (add ? "Отмечено как обчищенное: " : "Отметка снята: ") + best.substring(best.indexOf('|') + 1));
        return 1;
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

package com.example.chess;

import java.util.*;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtFloat;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

final class Game {
    private static final List<Game> GAMES = new ArrayList<>();
    private static final int HEIGHT = 30, FLIGHT = 100;

    final ServerWorld world;
    final BlockPos table, origin;
    boolean bot;
    private final ServerPlayerEntity[] players = new ServerPlayerEntity[2]; // 0 белые, 1 чёрные
    private final Vec3d[] home = new Vec3d[2];
    private final Map<Entity, Vec3d> chunk = new HashMap<>();
    private final List<Entity> pieces = new ArrayList<>();
    private final List<BlockPos> built = new ArrayList<>();
    private Board board;
    private int ticks = -1, selected = -1, botDelay;
    private boolean over;

    private Game(ServerWorld world, BlockPos table) {
        this.world = world;
        this.table = table.toImmutable();
        this.origin = table.add(-8, HEIGHT, -8);
    }

    static Game at(ServerWorld w, BlockPos pos) {
        for (Game g : GAMES) if (g.world == w && g.table.equals(pos)) return g;
        Game g = new Game(w, pos);
        GAMES.add(g);
        return g;
    }

    static Game of(ServerPlayerEntity p) {
        for (Game g : GAMES)
            for (ServerPlayerEntity other : g.players)
                if (other != null && other.getUuid().equals(p.getUuid())) return g;
        return null;
    }

    private boolean running() { return ticks >= 0; }

    String name(boolean white) {
        ServerPlayerEntity p = players[white ? 0 : 1];
        return p != null ? p.getName().getString() : bot ? "бот" : "свободно";
    }

    void join(ServerPlayerEntity p, boolean white) {
        int i = white ? 0 : 1;
        if (running() || players[i] != null) return;
        Game old = of(p);
        if (old != null) {
            if (old.running()) return;
            old.remove(p);
        }
        players[i] = p;
    }

    private void remove(ServerPlayerEntity p) {
        for (int i = 0; i < 2; i++)
            if (players[i] != null && players[i].getUuid().equals(p.getUuid())) players[i] = null;
    }

    void toggleBot() { if (!running()) bot = !bot; }

    void leave(ServerPlayerEntity p) {
        if (of(p) != this) return;
        if (running()) end(p.getName().getString() + " сдаётся");
        else remove(p);
    }

    void start(ServerPlayerEntity who) {
        if (running() || of(who) != this) return;
        if (!bot && (players[0] == null || players[1] == null)) {
            who.sendMessage(Text.literal("Нужен второй игрок или включите бота"));
            return;
        }
        for (BlockPos pos : BlockPos.iterate(origin.add(0, 0, -5), origin.add(15, 12, 20))) {
            if (!world.isInBuildLimit(pos) || !world.getBlockState(pos).isAir()) {
                who.sendMessage(Text.literal("Над столом нет места: нужно открытое небо"));
                return;
            }
        }
        for (Game g : GAMES) {
            if (g != this && g.running() && g.world == world
                    && Math.abs(g.table.getX() - table.getX()) < 20 && Math.abs(g.table.getZ() - table.getZ()) < 30) {
                who.sendMessage(Text.literal("Рядом уже идёт партия"));
                return;
            }
        }
        // визуальная копия участка 16x16, сама земля не меняется
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int wx = origin.getX() + x, wz = origin.getZ() + z;
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, wx, wz) - 1;
                BlockState state = world.getBlockState(new BlockPos(wx, y, wz));
                if (state.isAir()) continue;
                Vec3d from = new Vec3d(wx, y + 0.05, wz);
                chunk.put(display(state, from, 0, 0, 0, 1, 1, 1), from);
            }
        }
        for (int i = 0; i < 2; i++) {
            if (players[i] == null) continue;
            players[i].closeHandledScreen();
            home[i] = players[i].getPos();
        }
        board = Board.start();
        over = false;
        selected = -1;
        botDelay = 30;
        ticks = 0;
        sneak = 0;
    }

    static void tickAll() {
        for (Game g : new ArrayList<>(GAMES)) if (g.running()) g.tick();
    }

    private void tick() {
        for (ServerPlayerEntity p : players) {
            if (p != null && (!p.isAlive() || p.getServerWorld() != world)) {
                end("Партия прервана");
                return;
            }
        }
        ticks++;
        if (ticks > FLIGHT && over) {
            boolean holding = Arrays.stream(players).anyMatch(p -> p != null && p.isSneaking());
            sneak = holding ? sneak + 1 : 0;
            if (sneak >= 40) {
                end("Возвращаемся");
                return;
            }
        }
        if (ticks <= FLIGHT) {
            double t = ticks / (double) FLIGHT, rise = HEIGHT * t * t * (3 - 2 * t);
            chunk.forEach((e, from) -> e.requestTeleport(from.x, from.y + rise, from.z));
            for (int i = 0; i < 2; i++) {
                ServerPlayerEntity p = players[i];
                if (p == null) continue;
                p.requestTeleport(home[i].x, home[i].y + rise, home[i].z);
                p.setVelocity(Vec3d.ZERO);
                p.fallDistance = 0;
            }
            if (ticks == FLIGHT) build();
            return;
        }
        if (!over && players[board.white ? 0 : 1] == null && --botDelay <= 0) move(board.best());
    }

    private void build() {
        chunk.keySet().forEach(Entity::discard);
        chunk.clear();
        for (int x = 0; x < 16; x++)
            for (int z = 0; z < 16; z++) {
                boolean dark = (x / 2 + (7 - z / 2)) % 2 == 0;
                set(origin.add(x, 0, z), (dark ? Blocks.BLACK_CONCRETE : Blocks.WHITE_CONCRETE).getDefaultState());
            }
        box(18);
        box(-3);
        for (int i = 0; i < 2; i++) {
            ServerPlayerEntity p = players[i];
            if (p == null) continue;
            p.teleport(world, origin.getX() + 8.5, origin.getY() + 8, origin.getZ() + (i == 0 ? 18.5 : -2.5),
                    i == 0 ? 180 : 0, 45);
            p.getInventory().offerOrDrop(new ItemStack(Items.STICK));
            p.sendMessage(Text.literal("Возьмите палку и кликните ПКМ по своей фигуре, затем по клетке. Белые ходят первыми. Сдаться: держите Shift и кликните палкой."));
        }
        drawPieces();
    }

    private void box(int cz) {
        BlockPos c = origin.add(8, 7, cz);
        for (int x = -2; x <= 2; x++)
            for (int y = 0; y <= 3; y++)
                for (int z = -2; z <= 2; z++)
                    if (Math.abs(x) == 2 || Math.abs(z) == 2 || y == 0 || y == 3)
                        set(c.add(x, y, z), Blocks.GLASS.getDefaultState());
    }

    private void set(BlockPos pos, BlockState state) {
        world.setBlockState(pos, state);
        built.add(pos);
    }

    /** Фигуры: набор кубоидов {ширина, низ, высота, глубина}. */
    private static final float[][][] SHAPES = {
        {{1f, 0, .25f, 1f}, {.5f, .25f, .7f, .5f}, {.7f, .95f, .5f, .7f}},                              // пешка
        {{1.2f, 0, .3f, 1.2f}, {.6f, .3f, 1.1f, .6f}, {.6f, 1.4f, .6f, 1.3f}},                          // конь
        {{1.2f, 0, .3f, 1.2f}, {.6f, .3f, 1.5f, .6f}, {.8f, 1.8f, .5f, .8f}, {.2f, 2.3f, .4f, .2f}},   // слон
        {{1.3f, 0, .3f, 1.3f}, {.9f, .3f, 1.3f, .9f}, {1.3f, 1.6f, .4f, 1.3f}},                         // ладья
        {{1.3f, 0, .3f, 1.3f}, {.7f, .3f, 2f, .7f}, {1.2f, 2.3f, .3f, 1.2f}, {.4f, 2.6f, .4f, .4f}},   // ферзь
        {{1.3f, 0, .3f, 1.3f}, {.8f, .3f, 2.3f, .8f}, {.25f, 2.6f, .9f, .25f}, {.8f, 3f, .25f, .25f}}  // король
    };

    private void drawPieces() {
        pieces.forEach(Entity::discard);
        pieces.clear();
        for (int sq = 0; sq < 64; sq++) {
            int p = board.s[sq];
            if (p == 0) continue;
            BlockState state = (p > 0 ? Blocks.SMOOTH_QUARTZ : Blocks.POLISHED_BLACKSTONE).getDefaultState();
            if (sq == selected) state = Blocks.EMERALD_BLOCK.getDefaultState();
            Vec3d center = center(sq);
            for (float[] c : SHAPES[Math.abs(p) - 1])
                pieces.add(display(state, center, -c[0] / 2, c[1], -c[3] / 2, c[0], c[2], c[3]));
        }
        if (selected < 0) return;
        for (Board.Move m : board.legalMoves())
            if (m.from() == selected)
                pieces.add(display(Blocks.LIME_STAINED_GLASS.getDefaultState(), center(m.to()), -.9f, .01f, -.9f, 1.8f, .08f, 1.8f));
    }

    private Vec3d center(int sq) {
        return new Vec3d(origin.getX() + sq % 8 * 2 + 1, origin.getY() + 1, origin.getZ() + (7 - sq / 8) * 2 + 1);
    }

    private Entity display(BlockState state, Vec3d pos, float tx, float ty, float tz, float sx, float sy, float sz) {
        DisplayEntity.BlockDisplayEntity e = EntityType.BLOCK_DISPLAY.create(world);
        NbtCompound nbt = e.writeNbt(new NbtCompound());
        nbt.put("block_state", NbtHelper.fromBlockState(state));
        nbt.putInt("teleport_duration", 2);
        NbtCompound t = new NbtCompound();
        t.put("translation", floats(tx, ty, tz));
        t.put("scale", floats(sx, sy, sz));
        t.put("left_rotation", floats(0, 0, 0, 1));
        t.put("right_rotation", floats(0, 0, 0, 1));
        nbt.put("transformation", t);
        e.readNbt(nbt);
        e.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 0);
        e.addCommandTag("sky_chess");
        world.spawnEntity(e);
        return e;
    }

    private static NbtList floats(float... values) {
        NbtList list = new NbtList();
        for (float v : values) list.add(NbtFloat.of(v));
        return list;
    }

    static boolean click(ServerPlayerEntity p) {
        Game g = of(p);
        if (g == null || g.ticks <= FLIGHT) return false;
        if (p.isSneaking() && !g.over) g.end(p.getName().getString() + " сдаётся");
        else g.handleClick(p);
        return true;
    }

    private void handleClick(ServerPlayerEntity p) {
        if (over || players[board.white ? 0 : 1] != p) {
            p.sendMessage(Text.literal(over ? "Партия окончена: держите Shift, чтобы вернуться" : "Сейчас не ваш ход"), true);
            return;
        }
        Vec3d eye = p.getEyePos(), look = p.getRotationVec(1);
        if (look.y >= -0.01) return;
        Vec3d hit = eye.add(look.multiply((origin.getY() + 1 - eye.y) / look.y));
        int file = (int) Math.floor((hit.x - origin.getX()) / 2);
        int rank = 7 - (int) Math.floor((hit.z - origin.getZ()) / 2);
        if (file < 0 || file > 7 || rank < 0 || rank > 7) return;
        int sq = rank * 8 + file;
        Board.Move move = new Board.Move(selected, sq);
        if (selected >= 0 && board.legalMoves().contains(move)) {
            move(move);
        } else {
            selected = board.s[sq] * (board.white ? 1 : -1) > 0 ? sq : -1;
            drawPieces();
        }
    }

    private void move(Board.Move m) {
        board.make(m);
        selected = -1;
        botDelay = 20;
        drawPieces();
        String result = null;
        if (board.legalMoves().isEmpty())
            result = board.inCheck() ? "Мат! Победили " + (board.white ? "чёрные" : "белые") : "Пат, ничья";
        else if (board.half >= 100) result = "Ничья по правилу 50 ходов";
        if (result != null) {
            over = true;
            say(result + ". Чтобы вернуться, присядьте (Shift) на 2 секунды.");
        } else if (board.inCheck()) say("Шах!");
    }

    private int sneak;

    private void say(String text) {
        for (ServerPlayerEntity p : players) if (p != null) p.sendMessage(Text.literal(text));
    }

    void end(String reason) {
        say(reason);
        chunk.keySet().forEach(Entity::discard);
        pieces.forEach(Entity::discard);
        built.forEach(pos -> world.setBlockState(pos, Blocks.AIR.getDefaultState()));
        for (int i = 0; i < 2; i++) {
            ServerPlayerEntity p = players[i];
            if (p == null || home[i] == null) continue;
            p.fallDistance = 0;
            p.teleport(world, home[i].x, home[i].y, home[i].z, p.getYaw(), p.getPitch());
            p.getInventory().remove(s -> s.isOf(Items.STICK), 1, p.playerScreenHandler.getCraftingInput());
        }
        GAMES.remove(this);
    }

    static void endAll() {
        for (Game g : new ArrayList<>(GAMES)) if (g.running()) g.end("Сервер остановлен");
        GAMES.clear();
    }

    static boolean isArena(World w, BlockPos pos) {
        for (Game g : GAMES) if (g.world == w && g.built.contains(pos)) return true;
        return false;
    }
}

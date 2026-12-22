package com.example.chess;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.TypedActionResult;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public class ChessMod implements ModInitializer {
    public static final Block TABLE = new Block(AbstractBlock.Settings.create().strength(2.5f)) {
        @Override
        protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
            if (player instanceof ServerPlayerEntity p) Menu.open(p, Game.at(p.getServerWorld(), pos));
            return ActionResult.SUCCESS;
        }
    };

    /** Блоки-модели фигур: [белые/чёрные][тип-1]. Предметов у них нет. */
    public static final Block[][] PIECES = new Block[2][6];

    @Override
    public void onInitialize() {
        String[] names = {"pawn", "knight", "bishop", "rook", "queen", "king"};
        for (int c = 0; c < 2; c++)
            for (int i = 0; i < 6; i++)
                PIECES[c][i] = Registry.register(Registries.BLOCK,
                        Identifier.of("chess", names[i] + (c == 0 ? "_white" : "_black")),
                        new Block(AbstractBlock.Settings.create().nonOpaque()));
        Identifier id = Identifier.of("chess", "chess_table");
        Registry.register(Registries.BLOCK, id, TABLE);
        Item item = Registry.register(Registries.ITEM, id, new BlockItem(TABLE, new Item.Settings()));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(e -> e.add(item));

        ServerTickEvents.END_SERVER_TICK.register(server -> Game.tickAll());
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Game.endAll());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Game g = Game.of(handler.player);
            if (g != null) g.end("Игрок вышел, партия окончена");
        });
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, be) -> !Game.isArena(world, pos));

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (hand == Hand.MAIN_HAND && player instanceof ServerPlayerEntity p
                    && p.getStackInHand(hand).isOf(Items.STICK) && Game.click(p))
                return TypedActionResult.success(p.getStackInHand(hand));
            return TypedActionResult.pass(player.getStackInHand(hand));
        });
    }
}

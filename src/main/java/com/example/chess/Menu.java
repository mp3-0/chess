package com.example.chess;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandlerType;
import net.minecraft.screen.SimpleNamedScreenHandlerFactory;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** Меню на обычном окне сундука: клиентский код не нужен. */
final class Menu {
    static void open(ServerPlayerEntity player, Game game) {
        SimpleInventory inv = new SimpleInventory(27);
        fill(inv, game);
        player.openHandledScreen(new SimpleNamedScreenHandlerFactory((sync, playerInv, p) ->
            new GenericContainerScreenHandler(ScreenHandlerType.GENERIC_9X3, sync, playerInv, inv, 3) {
                @Override
                public void onSlotClick(int slot, int button, SlotActionType type, PlayerEntity who) {
                    ServerPlayerEntity sp = (ServerPlayerEntity) who;
                    Game g = Game.at(game.world, game.table);
                    if (slot == 10) g.join(sp, true);
                    else if (slot == 12) g.join(sp, false);
                    else if (slot == 14) g.toggleBot();
                    else if (slot == 16) g.start(sp);
                    else if (slot == 22) g.leave(sp);
                    fill(inv, Game.at(g.world, g.table));
                    syncState();
                }

                @Override
                public ItemStack quickMove(PlayerEntity who, int slot) { return ItemStack.EMPTY; }
            }, Text.literal("Шахматы")));
    }

    private static void fill(SimpleInventory inv, Game g) {
        inv.setStack(10, icon(Items.WHITE_WOOL, "Играть белыми: " + g.name(true)));
        inv.setStack(12, icon(Items.BLACK_WOOL, "Играть чёрными: " + g.name(false)));
        inv.setStack(14, icon(Items.COMPARATOR, "Бот на свободной стороне: " + (g.bot ? "ВКЛ" : "ВЫКЛ")));
        inv.setStack(16, icon(Items.LIME_DYE, "Начать партию"));
        inv.setStack(22, icon(Items.BARRIER, "Выйти / сдаться"));
    }

    private static ItemStack icon(Item item, String name) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponentTypes.CUSTOM_NAME, Text.literal(name));
        return stack;
    }
}

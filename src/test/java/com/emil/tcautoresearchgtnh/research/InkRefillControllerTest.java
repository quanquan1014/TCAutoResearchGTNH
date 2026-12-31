package com.emil.tcautoresearchgtnh.research;

import static org.junit.Assert.*;

import org.junit.Test;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import thaumcraft.common.config.ConfigItems;

public class InkRefillControllerTest {

    @Test
    public void fullHotbarCanBorrowThePenWithoutChangingSelection() {
        Item previous = ConfigItems.itemInkwell;
        try {
            ConfigItems.itemInkwell = new Item();
            InventoryPlayer inventory = new InventoryPlayer(null);
            ItemStack[] stacks = inventory.mainInventory;
            for (int i = 0; i < stacks.length; i++) stacks[i] = new ItemStack(new Item(), i + 1);
            stacks[35] = new ItemStack(ConfigItems.itemInkwell);
            for (int selected = 0; selected < 9; selected++) {
                inventory.currentItem = selected;
                assertEquals(-1, InkRefillController.safeHotbar(inventory));
                InkRefillController.HotbarSwap swap = new InkRefillController.HotbarSwap(inventory, 35);
                assertNotEquals(selected, swap.bar);
                assertTrue(swap.matches(inventory, false));

                // 换窗口后服务端下发的是新物品栈，不能靠引用判断。
                exchange(stacks, swap.bar, 35);
                assertEquals(swap.bar, InkRefillController.safeHotbar(inventory));
                assertTrue(swap.matches(inventory, true));
                stacks[35].stackSize++;
                assertFalse(swap.matches(inventory, true));
                stacks[35].stackSize--;
                exchange(stacks, swap.bar, 35);
                assertTrue(swap.matches(inventory, false));
                assertEquals(selected, inventory.currentItem);
                assertNull(inventory.getItemStack());
            }
            inventory.currentItem = 0;
            stacks[1].setStackDisplayName("Tool");
            assertEquals(2, new InkRefillController.HotbarSwap(inventory, 35).bar);
        } finally {
            ConfigItems.itemInkwell = previous;
        }
    }

    private static void exchange(ItemStack[] stacks, int left, int right) {
        ItemStack held = stacks[left].copy();
        stacks[left] = stacks[right].copy();
        stacks[right] = held;
    }
}

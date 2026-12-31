package com.emil.tcautoresearchgtnh.research;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerPlayer;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.CraftingManager;

import thaumcraft.common.config.ConfigItems;
import thaumcraft.common.lib.research.ResearchManager;

/** 仅在研究任务需要时合成一支笔。数字键换位和 Shift 转移都不会操作鼠标物品。 */
final class InkCrafting {

    interface Clicks {
        void swap(int slot, int hotbar);
        boolean takeResult(int slot);
    }

    private final EntityPlayer player;
    private final ContainerPlayer container;
    private final Ingredient pen;
    private final Ingredient dye;
    private final Slot result;

    private InkCrafting(EntityPlayer player, ContainerPlayer container, Ingredient pen, Ingredient dye, Slot result) {
        this.player = player;
        this.container = container;
        this.pen = pen;
        this.dye = dye;
        this.result = result;
    }

    static boolean spent(ItemStack stack) {
        return stack != null && stack.stackSize == 1 && stack.getItem() == ConfigItems.itemInkwell
            && stack.getMaxDamage() > 0 && stack.getItemDamage() >= stack.getMaxDamage();
    }

    private static boolean filled(ItemStack stack) {
        return stack != null && stack.stackSize == 1 && stack.getItem() == ConfigItems.itemInkwell
            && ResearchManager.consumeInkFromTable(stack, false);
    }

    private static int ingredient(EntityPlayer player, boolean inkSac) {
        ItemStack[] inventory = player.inventory.mainInventory;
        for (int i = 0; i < inventory.length; i++) {
            ItemStack stack = inventory[i];
            if (stack == null || stack.stackSize <= 0) continue;
            if (inkSac ? stack.getItem() == Items.dye && stack.getItemDamage() == 0 : spent(stack)) return i;
        }
        return -1;
    }

    static boolean hasMaterials(EntityPlayer player, ItemStack tablePen) {
        return ingredient(player, true) >= 0 && (spent(tablePen) || ingredient(player, false) >= 0);
    }

    private static boolean emptyGrid(ContainerPlayer container) {
        if (container.craftMatrix.getSizeInventory() != 4 || container.craftResult.getStackInSlot(0) != null) {
            return false;
        }
        for (int i = 0; i < 4; i++) {
            if (container.craftMatrix.getStackInSlot(i) != null) return false;
        }
        return true;
    }

    /** 用副本检查整合包实际注册的配方。检查通过前不关台、不挪材料。 */
    static boolean recipeAvailable(EntityPlayer player, ItemStack tablePen) {
        if (!(player.inventoryContainer instanceof ContainerPlayer)
            || !emptyGrid((ContainerPlayer) player.inventoryContainer)) return false;
        int dye = ingredient(player, true);
        int pen = ingredient(player, false);
        if (dye < 0 || (pen < 0 && !spent(tablePen))) return false;
        InventoryCrafting preview = new InventoryCrafting(new Container() {
            @Override
            public boolean canInteractWith(EntityPlayer p) {
                return false;
            }
        }, 2, 2);
        preview.setInventorySlotContents(0, (pen < 0 ? tablePen : player.inventory.mainInventory[pen]).copy());
        preview.setInventorySlotContents(1, player.inventory.mainInventory[dye].copy());
        return filled(CraftingManager.getInstance().findMatchingRecipe(preview, player.worldObj));
    }

    static InkCrafting prepare(EntityPlayer player) {
        if (player.openContainer != player.inventoryContainer || !(player.openContainer instanceof ContainerPlayer)
            || player.inventory.getItemStack() != null || ResearchManager.consumeInkFromPlayer(player, false)) return null;
        ContainerPlayer container = (ContainerPlayer) player.openContainer;
        int pen = ingredient(player, false);
        int dye = ingredient(player, true);
        if (pen < 0 || dye < 0 || !emptyGrid(container)) return null;
        int penBar = hotbar(player, pen, dye);
        int dyeBar = hotbar(player, dye, penBar);
        Slot result = container.getSlotFromInventory(container.craftResult, 0);
        Ingredient a = ingredientSlots(player, container, pen, penBar, 0);
        Ingredient b = ingredientSlots(player, container, dye, dyeBar, 1);
        return result == null || a == null || b == null ? null : new InkCrafting(player, container, a, b, result);
    }

    private static int hotbar(EntityPlayer player, int index, int excluded) {
        if (index < 9) return index;
        int fallback = -1;
        for (int i = 0; i < 9; i++) {
            if (i == excluded || i == player.inventory.currentItem) continue;
            if (player.inventory.mainInventory[i] == null) return i;
            fallback = i;
        }
        return fallback;
    }

    private static Ingredient ingredientSlots(EntityPlayer player, ContainerPlayer container, int index, int bar,
        int gridIndex) {
        Slot source = container.getSlotFromInventory(player.inventory, index);
        Slot grid = container.getSlotFromInventory(container.craftMatrix, gridIndex);
        if (source == null || grid == null || !source.canTakeStack(player) || !grid.isItemValid(source.getStack())) {
            return null;
        }
        return new Ingredient(source, grid, bar, player.inventory.mainInventory[bar]);
    }

    /** 同一个客户端 tick 内收好余料并还原快捷栏。取成品走有服务端确认的 Shift 点击。 */
    boolean craft(Clicks clicks) {
        if (!ready() || !emptyGrid(container) || !pen.unchanged(player) || !dye.unchanged(player)) return false;
        pen.put(clicks);
        dye.put(clicks);
        boolean taken = filled(result.getStack()) && clicks.takeResult(result.slotNumber);
        if (taken) {
            // Shift 点击的落点由容器决定，先把新笔归到笔对应的快捷栏格，再按原路还位。
            for (int i = 0; i < player.inventory.mainInventory.length; i++) {
                if (!filled(player.inventory.mainInventory[i])) continue;
                if (i != pen.bar) clicks.swap(container.getSlotFromInventory(player.inventory, i).slotNumber, pen.bar);
                break;
            }
        }
        dye.restore(clicks);
        pen.restore(clicks);
        return taken && completed();
    }

    boolean completed() {
        return ready() && emptyGrid(container) && filled(pen.source.getStack())
            && ItemStack.areItemStacksEqual(dye.remainder(), dye.source.getStack())
            && pen.barRestored(player) && dye.barRestored(player);
    }

    /** 合成确认后，新笔已归位。换窗口时只能保留背包下标，不能复用容器槽号。 */
    int penInventoryIndex() {
        return pen.source.getSlotIndex();
    }

    /** 服务器拒绝成品转移并全量同步后，只回收仍完全匹配本次操作的两份材料。 */
    void recover(Clicks clicks) {
        if (ready() && pen.staged(player) && dye.staged(player)) {
            dye.restore(clicks);
            pen.restore(clicks);
        }
    }

    private boolean ready() {
        return player.openContainer == container && player.inventory.getItemStack() == null;
    }

    private static final class Ingredient {
        final Slot source;
        final Slot grid;
        final int bar;
        final ItemStack original;
        final ItemStack displaced;

        Ingredient(Slot source, Slot grid, int bar, ItemStack displaced) {
            this.source = source;
            this.grid = grid;
            this.bar = bar;
            this.original = source.getStack().copy();
            this.displaced = ItemStack.copyItemStack(displaced);
        }

        boolean unchanged(EntityPlayer player) {
            return ItemStack.areItemStacksEqual(original, source.getStack()) && barRestored(player);
        }

        boolean barRestored(EntityPlayer player) {
            return source.getSlotIndex() == bar || ItemStack.areItemStacksEqual(displaced, player.inventory.mainInventory[bar]);
        }

        boolean staged(EntityPlayer player) {
            return player.inventory.mainInventory[bar] == null && ItemStack.areItemStacksEqual(original, grid.getStack())
                && (source.getSlotIndex() == bar || ItemStack.areItemStacksEqual(displaced, source.getStack()));
        }

        ItemStack remainder() {
            if (original.stackSize == 1) return null;
            ItemStack remaining = original.copy();
            remaining.stackSize--;
            return remaining;
        }

        void put(Clicks clicks) {
            if (source.getSlotIndex() != bar) clicks.swap(source.slotNumber, bar);
            clicks.swap(grid.slotNumber, bar);
        }

        void restore(Clicks clicks) {
            if (grid.getHasStack()) clicks.swap(grid.slotNumber, bar);
            if (source.getSlotIndex() != bar) clicks.swap(source.slotNumber, bar);
        }
    }
}

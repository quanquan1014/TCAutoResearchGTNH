package com.emil.tcautoresearchgtnh.research;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Items;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import net.minecraft.util.Vec3;

import thaumcraft.api.IScribeTools;
import thaumcraft.client.lib.PlayerNotifications;
import thaumcraft.common.config.ConfigItems;
import thaumcraft.common.lib.research.ResearchManager;
import thaumcraft.common.tiles.TileResearchTable;

import com.emil.tcautoresearchgtnh.Config;
import com.emil.tcautoresearchgtnh.client.GuiInkRefill;
import com.emil.tcautoresearchgtnh.client.GuiPrerequisiteConfirmation;
import com.emil.tcautoresearchgtnh.client.GuiResearchQueue;

/**
 * 由缺墨的研究任务发起。生成笔记需要背包中的笔，放置和修复需要研究台中的笔。
 * 每个等待者各持有一个实例，失败后在同一窗口内不重复操作。空闲时绝不检查或修改背包。
 */
final class InkRefillController implements InkCrafting.Clicks {

    private static final int TIMEOUT_TICKS = 100;
    private static InkRefillController active;

    private enum Phase {
        TAKE_PEN, INSERT_PEN, CRAFT, BORROW_HOTBAR, REOPEN, RESTORE_HOTBAR
    }

    private Container failedWindow;
    private Minecraft mc;
    private EntityPlayer player;
    private GuiResearchTableHelperInterface helper;
    private TileResearchTable table;
    private Container window;
    private boolean forGeneration;
    private boolean needsSpace;
    private Phase phase;
    private int remaining;
    private GuiInkRefill progress;
    private InkCrafting crafting;
    private HotbarSwap borrowed;

    static boolean canAutoCraftInk(EntityPlayer player) {
        return Config.autoRefillInk && player != null
            && InkCrafting.hasMaterials(player, ResearchTableAccess.scribingToolsStack());
    }

    static boolean isRunning() {
        return active != null;
    }

    boolean startForTable(GuiResearchTableHelperInterface helper, EntityPlayer player, Minecraft mc) {
        return start(helper, player, mc, false);
    }

    boolean startForGeneration(GuiResearchTableHelperInterface helper, EntityPlayer player, Minecraft mc) {
        return start(helper, player, mc, true);
    }

    String waitMessage(String fallbackKey) {
        return StatCollector.translateToLocal(needsSpace ? "tcautores.ink_need_slot" : fallbackKey);
    }

    private boolean start(GuiResearchTableHelperInterface helper, EntityPlayer player, Minecraft mc, boolean generation) {
        needsSpace = false;
        if (!Config.autoRefillInk) {
            failedWindow = null;
            return false;
        }
        if (active != null) return true;
        if (player == null || mc == null || mc.thePlayer != player || mc.getNetHandler() == null
            || player.inventory.getItemStack() != null || player.openContainer == failedWindow
            || ContainerTransferController.status() != ContainerTransferController.Status.IDLE) return false;
        TileResearchTable openTable = ResearchTableAccess.table();
        if (openTable == null || !researchScreen(mc, generation)) return false;
        boolean spare = ResearchManager.consumeInkFromPlayer(player, false);
        if (generation ? spare : helper.hasInk()) return false;
        ItemStack pen = helper.scribingToolsStack();
        if (pen != null && !(pen.getItem() instanceof IScribeTools)) return false;
        if (pen != null && player.inventory.getFirstEmptyStack() < 0) {
            needsSpace = spare || helper.hasInk() || InkCrafting.hasMaterials(player, pen);
            return false;
        }
        if (!spare && !helper.hasInk()) {
            if (!InkCrafting.hasMaterials(player, pen)) return false;
            if (!InkCrafting.recipeAvailable(player, pen)) {
                failedWindow = player.openContainer;
                return false;
            }
        }
        this.mc = mc;
        this.player = player;
        this.helper = helper;
        this.table = openTable;
        this.window = player.openContainer;
        this.forGeneration = generation;
        active = this;
        if (pen != null) {
            Slot slot = window.getSlotFromInventory(table, 0);
            if (slot == null || slot.getStack() != pen) {
                finish(false);
            } else {
                transfer(slot.slotNumber, Phase.TAKE_PEN);
            }
        } else {
            supplyInk();
        }
        return true;
    }

    private static boolean researchScreen(Minecraft mc, boolean generation) {
        return ResearchTableAccess.isResearchTableScreen(mc.currentScreen)
            || generation && (mc.currentScreen instanceof GuiResearchQueue
                || mc.currentScreen instanceof GuiPrerequisiteConfirmation);
    }

    static void clientTick() {
        if (active != null) active.tick();
    }

    static void cancel() {
        if (active != null) active.finish(false);
    }

    private void tick() {
        if (!Config.autoRefillInk || mc.thePlayer != player || mc.getNetHandler() == null
            || player.inventory.getItemStack() != null || --remaining <= 0) {
            finish(false);
            return;
        }
        if (phase == Phase.REOPEN) {
            if (mc.currentScreen == progress && player.openContainer == player.inventoryContainer) return;
            if (ResearchTableAccess.table() != table || !ResearchTableAccess.isResearchTableScreen(mc.currentScreen)) {
                finish(false);
                return;
            }
            window = player.openContainer;
            if (window.windowId == 0 || !ContainerTransferController.receivedWindowItems(window.windowId)
                || !ContainerTransferController.observePostState(
                ResearchManager.consumeInkFromPlayer(player, false))) return;
            if (borrowed == null) {
                supplyInk();
            } else if (borrowed.matches(player.inventory, true)) {
                swapPen(Phase.RESTORE_HOTBAR);
            } else {
                // 服务器同步后物品有变化，不能把不相关的东西换回去。
                finish(false);
            }
            return;
        }
        boolean inContext = (phase == Phase.CRAFT || phase == Phase.BORROW_HOTBAR)
            ? mc.currentScreen == progress && player.openContainer == player.inventoryContainer
            : player.openContainer == window && ResearchTableAccess.table() == table && researchScreen(mc, forGeneration);
        if (!inContext || !ContainerTransferController.matchesOpenContainer(player)) {
            finish(false);
            return;
        }
        ContainerTransferController.Status status = ContainerTransferController.status();
        if (status == ContainerTransferController.Status.RESYNCHRONIZED) {
            if (phase == Phase.CRAFT) crafting.recover(this);
            finish(false);
            return;
        }
        // 不能用任意 SetSlot 代替本次操作的确认，尤其是切换到玩家容器后。
        if (status != ContainerTransferController.Status.ACCEPTED) return;
        if (!ContainerTransferController.observePostState(transferCompleted())) return;
        ContainerTransferController.clear();
        if (phase == Phase.RESTORE_HOTBAR) borrowed = null;
        if (phase == Phase.TAKE_PEN || phase == Phase.RESTORE_HOTBAR) supplyInk();
        else if (phase == Phase.CRAFT || phase == Phase.BORROW_HOTBAR) reopenTable();
        else finish(true);
    }

    private boolean transferCompleted() {
        switch (phase) {
            case TAKE_PEN: return helper.scribingToolsStack() == null;
            case INSERT_PEN: return helper.hasInk();
            case CRAFT: return crafting.completed();
            case BORROW_HOTBAR: return borrowed.matches(player.inventory, true);
            case RESTORE_HOTBAR: return borrowed.matches(player.inventory, false);
            default: return false;
        }
    }

    private void supplyInk() {
        if (ResearchManager.consumeInkFromPlayer(player, false)) {
            if (forGeneration || helper.hasInk()) {
                finish(true);
            } else if (helper.scribingToolsStack() == null) {
                transfer(helper.findUsableScribingToolsSlot(), Phase.INSERT_PEN);
            } else {
                finish(false);
            }
            return;
        }
        if (crafting != null || !InkCrafting.recipeAvailable(player, null)) {
            finish(false);
            return;
        }
        // displayGuiScreen(null) 不会向服务器关闭容器，必须按正常关台流程切回窗口 0。
        phase = Phase.CRAFT;
        remaining = TIMEOUT_TICKS;
        progress = new GuiInkRefill();
        player.closeScreen();
        if (mc.currentScreen == null && player.openContainer == player.inventoryContainer) {
            mc.displayGuiScreen(progress);
        }
        crafting = InkCrafting.prepare(player);
        if (mc.currentScreen != progress || crafting == null || !crafting.craft(this)) finish(false);
    }

    private void transfer(int slot, Phase next) {
        phase = next;
        remaining = TIMEOUT_TICKS;
        if (slot < 0 || !ContainerTransferController.begin(mc, player, slot)) finish(false);
    }

    @Override
    public void swap(int slot, int hotbar) {
        mc.playerController.windowClick(player.inventoryContainer.windowId, slot, hotbar, 2, player);
    }

    @Override
    public boolean takeResult(int slot) {
        return ContainerTransferController.begin(mc, player, slot);
    }

    private void reopenTable() {
        phase = Phase.REOPEN;
        int x = table.xCoord;
        int y = table.yCoord;
        int z = table.zCoord;
        double reach = mc.playerController.getBlockReachDistance();
        if (player.isSneaking() || player.worldObj != table.getWorldObj()
            || player.worldObj.getTileEntity(x, y, z) != table
            || player.getDistanceSq(x + 0.5, y + 0.5, z + 0.5) > reach * reach) {
            finish(false);
            return;
        }
        int safe = safeHotbar(player.inventory);
        if (safe < 0) {
            // 九格都被占用时，用数字键把刚合成的笔暂时换上去，等服务端确认再右键。
            if (borrowed != null || crafting.penInventoryIndex() < 9) {
                finish(false);
                return;
            }
            borrowed = new HotbarSwap(player.inventory, crafting.penInventoryIndex());
            swapPen(Phase.BORROW_HOTBAR);
            return;
        }
        // 只对原研究台交互，不右键使用玩家手里的工具或方块。
        remaining = TIMEOUT_TICKS;
        int selected = player.inventory.currentItem;
        try {
            player.inventory.currentItem = safe;
            mc.playerController.onPlayerRightClick(player, player.worldObj, player.getHeldItem(), x, y, z, 1,
                Vec3.createVectorHelper(x + 0.5, y + 1.0, z + 0.5));
        } finally {
            player.inventory.currentItem = selected;
        }
    }

    static int safeHotbar(InventoryPlayer inventory) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = inventory.mainInventory[i];
            if (stack == null || stack.getItem() == ConfigItems.itemInkwell || stack.getItem() == Items.paper) return i;
        }
        return -1;
    }

    private void swapPen(Phase next) {
        Slot slot = borrowed.slot(player);
        phase = next;
        remaining = TIMEOUT_TICKS;
        if (slot == null || !ContainerTransferController.beginSwap(mc, player, slot.slotNumber, borrowed.bar)) {
            finish(false);
        }
    }

    static final class HotbarSwap {
        final int source;
        final int bar;
        final ItemStack pen;
        final ItemStack original;

        HotbarSwap(InventoryPlayer inventory, int source) {
            this.source = source;
            bar = chooseBar(inventory);
            pen = inventory.mainInventory[source].copy();
            original = inventory.mainInventory[bar].copy();
        }

        private static int chooseBar(InventoryPlayer inventory) {
            // 优先借用普通物品所在的格子，避开可能每 tick 更新电量等 NBT 的工具。
            for (int offset = 1; offset < 9; offset++) {
                int index = (inventory.currentItem + offset) % 9;
                ItemStack stack = inventory.mainInventory[index];
                if (!stack.hasTagCompound() && !stack.isItemStackDamageable()) return index;
            }
            return (inventory.currentItem + 1) % 9;
        }

        Slot slot(EntityPlayer player) {
            Slot slot = player.openContainer.getSlotFromInventory(player.inventory, source);
            return slot != null && slot.canTakeStack(player) && slot.isItemValid(player.inventory.mainInventory[bar])
                ? slot : null;
        }

        boolean matches(InventoryPlayer inventory, boolean swapped) {
            ItemStack[] stacks = inventory.mainInventory;
            return ItemStack.areItemStacksEqual(swapped ? pen : original, stacks[bar])
                && ItemStack.areItemStacksEqual(swapped ? original : pen, stacks[source]);
        }
    }

    /** Esc 或重开超时。只撤销本次换位，不碰已变动的物品、鼠标或其他容器。 */
    private void restoreOnAbort() {
        if (borrowed == null || mc.thePlayer != player || mc.getNetHandler() == null
            || ContainerTransferController.status() == ContainerTransferController.Status.REJECTED
            || player.inventory.getItemStack() != null || !borrowed.matches(player.inventory, true)) return;
        Container current = player.openContainer;
        if (current == null) return;
        if (current == player.inventoryContainer) {
            if (mc.currentScreen != progress && mc.currentScreen != null) return;
        } else if (ResearchTableAccess.table() != table || !ResearchTableAccess.isResearchTableScreen(mc.currentScreen)
            || !ContainerTransferController.receivedWindowItems(current.windowId)) {
            return;
        }
        Slot slot = borrowed.slot(player);
        if (slot != null) mc.playerController.windowClick(current.windowId, slot.slotNumber, borrowed.bar, 2, player);
    }

    private void finish(boolean success) {
        if (!success) restoreOnAbort();
        active = null;
        ContainerTransferController.clear();
        failedWindow = success ? null : window;
        if (progress != null && mc.currentScreen == progress) {
            mc.displayGuiScreen(null);
            if (mc.thePlayer == player) {
                String key = (phase == Phase.REOPEN || phase == Phase.BORROW_HOTBAR)
                    && ResearchManager.consumeInkFromPlayer(player, false)
                    ? "tcautores.ink_craft_reopen" : "tcautores.ink_craft_failed";
                PlayerNotifications.addNotification(StatCollector.translateToLocal(key));
            }
        }
        if (!success && !ResearchTableAccess.isResearchTableScreen(mc.currentScreen)) {
            BatchResearchController.onResearchTableClosed(helper);
            TargetResearchController.onResearchTableClosed(helper);
            ResearchSession.get().onLeave();
        }
        progress = null;
        crafting = null;
        borrowed = null;
        table = null;
        window = null;
        helper = null;
        player = null;
        mc = null;
        phase = null;
    }
}

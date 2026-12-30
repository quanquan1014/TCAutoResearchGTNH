package com.emil.tcautoresearchgtnh.research;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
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
        TAKE_PEN, INSERT_PEN, CRAFT, REOPEN
    }

    private Container failedWindow;
    private Minecraft mc;
    private EntityPlayer player;
    private GuiResearchTableHelperInterface helper;
    private TileResearchTable table;
    private Container window;
    private boolean forGeneration;
    private Phase phase;
    private int remaining;
    private GuiInkRefill progress;
    private InkCrafting crafting;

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

    private boolean start(GuiResearchTableHelperInterface helper, EntityPlayer player, Minecraft mc, boolean generation) {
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
        if (pen != null && (!(pen.getItem() instanceof IScribeTools) || player.inventory.getFirstEmptyStack() < 0)) {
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
            progress = null;
            crafting = null;
            supplyInk();
            return;
        }
        boolean inContext = phase == Phase.CRAFT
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
        boolean ready = phase == Phase.CRAFT ? crafting.completed()
            : phase == Phase.TAKE_PEN ? helper.scribingToolsStack() == null : helper.hasInk();
        if (!ContainerTransferController.observePostState(ready)) return;
        ContainerTransferController.clear();
        if (phase == Phase.TAKE_PEN) supplyInk();
        else if (phase == Phase.CRAFT) reopenTable();
        else finish(true);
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
        if (phase == Phase.REOPEN || !InkCrafting.recipeAvailable(player, null)) {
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
        int safe = safeHotbar();
        double reach = mc.playerController.getBlockReachDistance();
        if (safe < 0 || player.isSneaking() || player.worldObj != table.getWorldObj()
            || player.worldObj.getTileEntity(x, y, z) != table
            || player.getDistanceSq(x + 0.5, y + 0.5, z + 0.5) > reach * reach) {
            finish(false);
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

    private int safeHotbar() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.mainInventory[i];
            if (stack == null || stack.getItem() == ConfigItems.itemInkwell || stack.getItem() == Items.paper) return i;
        }
        return -1;
    }

    private void finish(boolean success) {
        active = null;
        ContainerTransferController.clear();
        failedWindow = success ? null : window;
        if (progress != null && mc.currentScreen == progress) {
            mc.displayGuiScreen(null);
            if (mc.thePlayer == player) {
                String key = phase == Phase.REOPEN && ResearchManager.consumeInkFromPlayer(player, false)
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
        table = null;
        window = null;
        helper = null;
        player = null;
        mc = null;
        phase = null;
    }
}

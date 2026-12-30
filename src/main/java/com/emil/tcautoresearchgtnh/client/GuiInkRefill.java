package com.emil.tcautoresearchgtnh.client;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.StatCollector;

/** 短暂切换至背包合成时保持鼠标自由，避免把输入发给游戏世界。Esc 可退出。 */
public final class GuiInkRefill extends GuiScreen {

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, StatCollector.translateToLocal("tcautores.ink_craft_start"),
            width / 2, height / 2 - 5, 0xFFFFFF);
    }
}

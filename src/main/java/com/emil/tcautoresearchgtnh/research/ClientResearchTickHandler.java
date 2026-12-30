package com.emil.tcautoresearchgtnh.research;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * 各研究控制器的心跳驱动。
 */
public final class ClientResearchTickHandler {

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // 补墨期间独占容器，其他控制器不推进超时、检查笔记或发出新的点击。
        if (InkRefillController.isRunning()) {
            InkRefillController.clientTick();
            return;
        }
        ResearchNoteGenerationController.clientTick();
        if (InkRefillController.isRunning()) return;
        AspectSynthesisController.clientTick();
        ResearchSolveController.clientTick();
        if (InkRefillController.isRunning()) return;
        BatchResearchController.clientTick();
        TargetResearchController.clientTick();
    }
}

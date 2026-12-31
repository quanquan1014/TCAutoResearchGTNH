package com.emil.tcautoresearchgtnh.research;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

import com.emil.tcautoresearchgtnh.Config;

import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.common.lib.research.ResearchManager.HexEntry;
import thaumcraft.common.lib.research.ResearchNoteData;
import thaumcraft.common.lib.utils.HexUtils.Hex;

public class WeightedResearchSolverTest {

    @Test
    public void cleanAuraCoreCanGoAroundTheBottomGap() {
        ResearchNoteData note = new ResearchNoteData();
        note.key = "GADOMANCY.CLEAN_AURA_CORE";
        Set<String> holes = new HashSet<>(
            Arrays.asList("-4:3", "-2:-2", "0:-1", "0:3", "1:-2", "3:-2", "3:-1", "4:-4"));
        for (int q = -4; q <= 4; q++) {
            for (int r = -4; r <= 4; r++) {
                if (Math.abs(q + r) <= 4 && !holes.contains(q + ":" + r)) put(note, q, r, null, 0);
            }
        }
        put(note, -4, 1, Aspect.AIR, 1);
        put(note, -4, 4, Aspect.WATER, 1);
        put(note, -3, -1, Aspect.ORDER, 1);
        put(note, -1, 4, Aspect.HEAL, 1);
        put(note, 0, -4, Aspect.ENTROPY, 1);
        put(note, 1, 3, Aspect.MAGIC, 1);
        put(note, 3, -4, Aspect.FIRE, 1);
        put(note, 4, -3, Aspect.EARTH, 1);
        put(note, 4, 0, Aspect.AURA, 1);
        assertEquals(53, note.hexEntries.size());
        String before = ResearchNoteFingerprint.state(note);
        boolean previous = Config.weightedMode;
        try {
            for (boolean weighted : new boolean[] { true, false }) {
                Config.weightedMode = weighted;
                WeightedResearchSolver.Result result = solve(note);
                assertTrue(result.failureReason, result.success);
                assertTrue(WeightedResearchSolver.validateSolution(note, result.placements));
                for (String cell : result.placements.keySet()) assertEquals(0, note.hexEntries.get(cell).type);
                assertEquals(before, ResearchNoteFingerprint.state(note));
            }
        } finally {
            Config.weightedMode = previous;
        }
    }

    @Test
    public void adjacentAnchorsCanConnectThroughAThirdCell() {
        ResearchNoteData note = new ResearchNoteData();
        put(note, 0, 0, Aspect.AIR, 1);
        put(note, 1, 0, Aspect.FIRE, 1);
        put(note, 0, 1, null, 0);
        WeightedResearchSolver.Result result = solve(note);
        assertTrue(result.success);
        assertSame(Aspect.LIGHT, result.placements.get("0:1"));
    }

    @Test
    public void onlyPlayerPlacementsCanBeRepairedInAForcedCorridor() {
        ResearchNoteData note = new ResearchNoteData();
        put(note, 0, 0, Aspect.AIR, 1);
        put(note, 1, 0, Aspect.EARTH, 1);
        put(note, 2, 0, Aspect.FIRE, 1);
        WeightedResearchSolver.Result blocked = solve(note);
        assertEquals("incompatible_corridor", blocked.failureReason);
        assertNull(repair(note, blocked));

        put(note, 1, 0, Aspect.EARTH, 2);
        WeightedResearchSolver.RepairPlan plan = repair(note, solve(note));
        assertNotNull(plan);
        assertEquals(Collections.singletonList("1:0"), plan.repairCells);
        assertSame(Aspect.LIGHT, plan.result.placements.get("1:0"));
        assertSame(Aspect.EARTH, note.hexEntries.get("1:0").aspect);
    }

    private static WeightedResearchSolver.Result solve(ResearchNoteData note) {
        return WeightedResearchSolver.solve(note, new AspectList(), Config.snapshot(), () -> false);
    }

    private static WeightedResearchSolver.RepairPlan repair(ResearchNoteData note, WeightedResearchSolver.Result result) {
        return WeightedResearchSolver.findRepairPlan(note, new AspectList(), Config.snapshot(), () -> false, result, 2);
    }

    private static void put(ResearchNoteData note, int q, int r, Aspect aspect, int type) {
        Hex hex = new Hex(q, r);
        note.hexes.put(hex.toString(), hex);
        note.hexEntries.put(hex.toString(), new HexEntry(aspect, type));
    }
}

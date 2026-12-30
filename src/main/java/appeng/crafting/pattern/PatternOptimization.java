package appeng.crafting.pattern;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import net.minecraft.world.item.ItemStack;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternContainer;

public final class PatternOptimization {
    record RewrittenSlot(PatternContainer container, int slot, ItemStack original, AEItemKey rewritten) {
    }

    public record UndoResult(Set<IGrid> grids, Set<AEItemKey> changed, boolean complete) {
    }

    private final List<RewrittenSlot> slots;

    PatternOptimization(List<RewrittenSlot> slots) {
        this.slots = List.copyOf(slots);
    }

    public boolean isEmpty() {
        return slots.isEmpty();
    }

    public Set<AEItemKey> getRewrittenPatterns() {
        return slots.stream().map(RewrittenSlot::rewritten).collect(Collectors.toSet());
    }

    public UndoResult undo() {
        return undo(pattern -> true);
    }

    public UndoResult undoUnused(ICraftingPlan plan) {
        var used = new HashSet<AEItemKey>();
        for (var pattern : plan.patternTimes().keySet()) {
            used.add(pattern.getDefinition());
        }
        return undo(pattern -> !used.contains(pattern));
    }

    private UndoResult undo(Predicate<AEItemKey> filter) {
        var slotsByContainer = new LinkedHashMap<PatternContainer, List<RewrittenSlot>>();
        for (var slot : slots) {
            if (filter.test(slot.rewritten())) {
                slotsByContainer.computeIfAbsent(slot.container(), c -> new ArrayList<>()).add(slot);
            }
        }

        var changed = new HashSet<AEItemKey>();
        var inUse = new HashMap<IGrid, Predicate<AEItemKey>>();
        var complete = new boolean[] { true };
        for (var entry : slotsByContainer.entrySet()) {
            var grid = entry.getKey().getGrid();
            if (grid == null) {
                continue;
            }
            var usedByJob = inUse.computeIfAbsent(grid, PatternOptimizer::getJobPatternFilter);

            PatternOptimizer.updatePatterns(entry.getKey(), inv -> {
                for (var slot : entry.getValue()) {
                    var current = inv.getStackInSlot(slot.slot());
                    if (!slot.rewritten().equals(AEItemKey.of(current))) {
                        continue;
                    }
                    if (usedByJob.test(slot.rewritten())) {
                        complete[0] = false;
                        continue;
                    }
                    inv.setItemDirect(slot.slot(), slot.original().copyWithCount(current.getCount()));
                    changed.add(slot.rewritten());
                }
            });
        }
        return new UndoResult(inUse.keySet(), changed, complete[0]);
    }
}

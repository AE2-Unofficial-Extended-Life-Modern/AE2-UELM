package appeng.crafting.pattern;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.item.ItemStack;

import appeng.api.config.PowerMultiplier;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternInfo;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.IConfigurableObject;
import appeng.blockentity.crafting.PatternOptimizationMatrixBlockEntity;
import appeng.helpers.patternprovider.PatternContainer;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import appeng.me.service.EnergyService;

public final class PatternOptimizer {
    private static final int MAX_AMOUNT_BIT = 62;

    private PatternOptimizer() {
    }

    public static boolean hasActiveMatrix(@Nullable IGrid grid) {
        return grid != null && !grid.getActiveMachines(PatternOptimizationMatrixBlockEntity.class).isEmpty();
    }

    public static int getMaxShift(AEProcessingPattern pattern) {
        int maxShift = MAX_AMOUNT_BIT;
        for (var input : pattern.getInputs()) {
            var possible = input.getPossibleInputs();
            if (possible.length > 0) {
                maxShift = Math.min(maxShift, getMaxShift(possible[0].amount(), input.getMultiplier()));
            }
        }
        for (var output : pattern.getOutputs()) {
            maxShift = Math.min(maxShift, getMaxShift(output.amount(), 1));
        }
        return maxShift;
    }

    public static int getMaxShift(IGrid grid, AEProcessingPattern pattern) {
        double maxPower = getMaxStoredPower(grid) / 2;
        double power = PowerMultiplier.CONFIG.multiply(getPushPower(pattern));
        int maxShift = getMaxShift(pattern);
        int shift = 0;
        while (shift < maxShift && power * (1L << (shift + 1)) <= maxPower) {
            shift++;
        }
        return shift;
    }

    private static double getMaxStoredPower(IGrid grid) {
        var energyService = grid.getEnergyService();
        return energyService instanceof EnergyService service ? service.getMaxConnectedPower()
                : energyService.getMaxStoredPower();
    }

    private static double getPushPower(AEProcessingPattern pattern) {
        double power = 0;
        for (var input : pattern.getInputs()) {
            var possible = input.getPossibleInputs();
            if (possible.length > 0) {
                power += (double) possible[0].amount() * input.getMultiplier()
                        / possible[0].what().getAmountPerOperation();
            }
        }
        return power;
    }

    private static int getMaxShift(long amount, long multiplier) {
        if (amount <= 0 || multiplier <= 0) {
            return MAX_AMOUNT_BIT;
        }
        if (amount > Long.MAX_VALUE / multiplier) {
            return 0;
        }
        int highestBit = 63 - Long.numberOfLeadingZeros(amount * multiplier);
        return Math.max(0, MAX_AMOUNT_BIT - highestBit);
    }

    public static boolean returnsInput(AEProcessingPattern pattern) {
        for (var input : pattern.getInputs()) {
            for (var possible : input.getPossibleInputs()) {
                for (var output : pattern.getOutputs()) {
                    if (output.what().equals(possible.what())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static int computeShift(long times, long maxSteps, int maxShift) {
        if (times <= 0 || maxSteps <= 0) {
            return 0;
        }
        int shift = 0;
        while (shift < maxShift && getSteps(times, shift) > maxSteps) {
            shift++;
        }
        return shift;
    }

    public static long getSteps(long times, int shift) {
        if (shift <= 0) {
            return times;
        }
        if (shift >= 63) {
            return times > 0 ? 1 : 0;
        }
        long multiplier = 1L << shift;
        return times / multiplier + (times % multiplier == 0 ? 0 : 1);
    }

    public static ItemStack multiply(ItemStack patternStack, int shift) {
        var tag = patternStack.getTag();
        if (shift == 0 || tag == null) {
            return patternStack.copy();
        }

        var inputs = ProcessingPatternEncoding.getProcessingInputs(tag);
        var outputs = ProcessingPatternEncoding.getProcessingOutputs(tag);
        var author = ProcessingPatternEncoding.getAuthor(tag);

        var result = patternStack.copy();
        ProcessingPatternEncoding.encodeProcessingPattern(result.getOrCreateTag(), multiply(inputs, shift),
                multiply(outputs, shift), PatternInfo.ofAuthor(author));
        return result;
    }

    private static GenericStack[] multiply(GenericStack[] stacks, int shift) {
        var result = new GenericStack[stacks.length];
        for (int i = 0; i < stacks.length; i++) {
            var stack = stacks[i];
            if (stack != null) {
                result[i] = new GenericStack(stack.what(), stack.amount() << shift);
            }
        }
        return result;
    }

    public static Set<AEItemKey> getBlockedPatterns(IGrid grid) {
        var blocked = getJobPatterns(grid);
        for (var container : getPatternContainers(grid, true)) {
            if (!allowsOptimization(container)) {
                collectPatterns(container, blocked);
            }
        }
        return blocked;
    }

    private static Set<AEItemKey> getJobPatterns(IGrid grid) {
        var patterns = new HashSet<IPatternDetails>();
        if (grid.getCraftingService() instanceof CraftingService craftingService) {
            craftingService.collectJobPatterns(patterns);
        }
        var definitions = new HashSet<AEItemKey>();
        for (var pattern : patterns) {
            definitions.add(pattern.getDefinition());
        }
        return definitions;
    }

    static Predicate<AEItemKey> getJobPatternFilter(IGrid grid) {
        return hasUnknownBusyCpu(grid) ? pattern -> true : getJobPatterns(grid)::contains;
    }

    public static Set<AEItemKey> getRewritablePatterns(IGrid grid) {
        var rewritable = new HashSet<AEItemKey>();
        for (var container : getPatternContainers(grid, true)) {
            if (allowsOptimization(container)) {
                collectPatterns(container, rewritable);
            }
        }
        return rewritable;
    }

    private static void collectPatterns(PatternContainer container, Set<AEItemKey> out) {
        for (var stack : container.getTerminalPatternInventory()) {
            var key = AEItemKey.of(stack);
            if (key != null) {
                out.add(key);
            }
        }
    }

    public static boolean hasUnknownBusyCpu(IGrid grid) {
        for (var cpu : grid.getCraftingService().getCpus()) {
            if (cpu.isBusy() && !(cpu instanceof CraftingCPUCluster)) {
                return true;
            }
        }
        return false;
    }

    public static PatternOptimization apply(IGrid grid, Map<AEItemKey, Integer> shifts) {
        var rewrittenSlots = new ArrayList<PatternOptimization.RewrittenSlot>();
        for (var container : getPatternContainers(grid, false)) {
            if (!allowsOptimization(container)) {
                continue;
            }

            updatePatterns(container, inv -> {
                for (int slot = 0; slot < inv.size(); slot++) {
                    var stack = inv.getStackInSlot(slot);
                    var key = AEItemKey.of(stack);
                    if (key == null) {
                        continue;
                    }
                    var shift = shifts.get(key);
                    if (shift != null && shift != 0) {
                        var rewritten = multiply(stack, shift);
                        rewrittenSlots.add(new PatternOptimization.RewrittenSlot(container, slot, stack.copy(),
                                AEItemKey.of(rewritten)));
                        inv.setItemDirect(slot, rewritten);
                    }
                }
            });
        }
        return new PatternOptimization(rewrittenSlots);
    }

    static void updatePatterns(PatternContainer container, Consumer<InternalInventory> update) {
        var logic = container instanceof PatternProviderLogicHost host ? host.getLogic() : null;
        if (logic != null) {
            logic.setPatternUpdatesSuspended(true);
        }
        try {
            update.accept(container.getTerminalPatternInventory());
        } finally {
            if (logic != null) {
                logic.setPatternUpdatesSuspended(false);
            }
        }
    }

    private static boolean allowsOptimization(PatternContainer container) {
        if (container instanceof IConfigurableObject configurable) {
            var configManager = configurable.getConfigManager();
            if (configManager.hasSetting(Settings.ALLOW_PATTERN_OPTIMIZATION)) {
                return configManager.getSetting(Settings.ALLOW_PATTERN_OPTIMIZATION) == YesNo.YES;
            }
        }
        return true;
    }

    private static List<PatternContainer> getPatternContainers(IGrid grid, boolean activeOnly) {
        var result = new ArrayList<PatternContainer>();
        for (var machineClass : grid.getMachineClasses()) {
            if (PatternContainer.class.isAssignableFrom(machineClass)) {
                var containerClass = machineClass.asSubclass(PatternContainer.class);
                result.addAll(activeOnly ? grid.getActiveMachines(containerClass) : grid.getMachines(containerClass));
            }
        }
        return result;
    }
}

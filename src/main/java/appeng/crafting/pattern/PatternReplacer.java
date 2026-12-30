package appeng.crafting.pattern;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.item.ItemStack;

import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.PatternInfo;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.util.IConfigurableObject;
import appeng.client.gui.MathExpressionParser;
import appeng.core.definitions.AEItems;
import appeng.helpers.patternprovider.PatternContainer;

public final class PatternReplacer {
    public static final int MAX_FORMULA_LENGTH = 32;
    public static final int MAX_PREVIEW_ROWS = 200;

    // larger amounts lose precision as a double
    private static final long MAX_SCALED_AMOUNT = 1L << 53;

    private PatternReplacer() {
    }

    public enum Scope {
        INPUTS,
        OUTPUTS,
        BOTH;

        public boolean includesInputs() {
            return this != OUTPUTS;
        }

        public boolean includesOutputs() {
            return this != INPUTS;
        }

        public Scope next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    public enum Skip {
        FRACTIONAL,
        OVERFLOW,
        NO_INPUT,
        NO_PRIMARY_OUTPUT,
        RUNNING_JOB,
        LOCKED_PROVIDER
    }

    public record Outcome(@Nullable ItemStack result, @Nullable Skip skip) {
    }

    public record Row(ItemStack before, @Nullable ItemStack after, @Nullable Skip skip) {
    }

    public record Result(boolean busy, int changed, int skipped, List<Row> rows, Set<AEItemKey> rewritten) {
        public static final Result EMPTY = new Result(false, 0, 0, List.of(), Set.of());
        public static final Result BUSY = new Result(true, 0, 0, List.of(), Set.of());
    }

    public static double parseFactor(String text) {
        if (text.length() > MAX_FORMULA_LENGTH) {
            return 0;
        }
        var format = NumberFormat.getNumberInstance(Locale.US);
        format.setGroupingUsed(false);
        var context = new MathExpressionParser.Context().setNumberFormat(format).setHundredPercent(1);
        double factor = MathExpressionParser.parse(text, context);
        return context.wasSuccessful() && factor > 0 && Double.isFinite(factor) ? factor : 0;
    }

    public static boolean isNoOp(AEKey find, @Nullable AEKey with, double factor) {
        return find.equals(with) && factor == 1;
    }

    @Nullable
    public static ItemStack replace(ItemStack pattern, AEKey find, @Nullable AEKey with, double factor,
            Scope scope) {
        var outcome = rewrite(pattern, find, with, factor, scope);
        return outcome != null ? outcome.result() : null;
    }

    @Nullable
    public static Outcome rewrite(ItemStack pattern, AEKey find, @Nullable AEKey with, double factor,
            Scope scope) {
        var tag = pattern.getTag();
        if (tag == null || !AEItems.PROCESSING_PATTERN.isSameAs(pattern)) {
            return null;
        }

        GenericStack[] inputs;
        GenericStack[] outputs;
        String author;
        try {
            inputs = ProcessingPatternEncoding.getProcessingInputs(tag);
            outputs = ProcessingPatternEncoding.getProcessingOutputs(tag);
            author = ProcessingPatternEncoding.getAuthor(tag);
        } catch (RuntimeException e) {
            return null;
        }

        var newInputs = inputs.clone();
        var newOutputs = outputs.clone();
        Skip skip = null;
        if (scope.includesInputs()) {
            skip = rewrite(newInputs, find, with, factor);
        }
        if (scope.includesOutputs()) {
            var outputSkip = rewrite(newOutputs, find, with, factor);
            if (skip == null) {
                skip = outputSkip;
            }
        }
        if (skip != null) {
            return new Outcome(null, skip);
        }
        if (Arrays.equals(inputs, newInputs) && Arrays.equals(outputs, newOutputs)) {
            return null;
        }

        if (isEmpty(newInputs)) {
            return new Outcome(null, Skip.NO_INPUT);
        }
        var primaryOutput = getFirst(outputs);
        if (isEmpty(newOutputs) || (with == null && scope.includesOutputs() && primaryOutput != null
                && primaryOutput.what().equals(find))) {
            return new Outcome(null, Skip.NO_PRIMARY_OUTPUT);
        }
        if (mergedAmountOverflows(newInputs) || mergedAmountOverflows(newOutputs)) {
            return new Outcome(null, Skip.OVERFLOW);
        }

        var result = pattern.copy();
        ProcessingPatternEncoding.encodeProcessingPattern(result.getOrCreateTag(), newInputs, newOutputs,
                PatternInfo.ofAuthor(author));
        return new Outcome(result, null);
    }

    @Nullable
    private static Skip rewrite(GenericStack[] stacks, AEKey find, @Nullable AEKey with, double factor) {
        for (int i = 0; i < stacks.length; i++) {
            var stack = stacks[i];
            if (stack == null || !stack.what().equals(find)) {
                continue;
            }
            if (with == null) {
                stacks[i] = null;
                continue;
            }
            if (factor == 1) {
                stacks[i] = new GenericStack(with, stack.amount());
                continue;
            }
            double scaled = stack.amount() * factor;
            if (stack.amount() > MAX_SCALED_AMOUNT || scaled > MAX_SCALED_AMOUNT) {
                return Skip.OVERFLOW;
            }
            double rounded = Math.rint(scaled);
            if (rounded < 1 || Math.abs(scaled - rounded) > Math.min(scaled * 1e-12, 0.01)) {
                return Skip.FRACTIONAL;
            }
            stacks[i] = new GenericStack(with, (long) rounded);
        }
        return null;
    }

    private static boolean isEmpty(GenericStack[] stacks) {
        return getFirst(stacks) == null;
    }

    @Nullable
    private static GenericStack getFirst(GenericStack[] stacks) {
        for (var stack : stacks) {
            if (stack != null) {
                return stack;
            }
        }
        return null;
    }

    private static boolean mergedAmountOverflows(GenericStack[] stacks) {
        var merged = new HashMap<AEKey, Long>();
        for (var stack : stacks) {
            if (stack != null) {
                long total = merged.getOrDefault(stack.what(), 0L) + stack.amount();
                if (total < 0) {
                    return true;
                }
                merged.put(stack.what(), total);
            }
        }
        return false;
    }

    public static Result apply(IGrid grid, AEKey find, @Nullable AEKey with, double factor, Scope scope,
            Set<AEItemKey> pendingPatterns, boolean simulate) {
        if (isNoOp(find, with, factor)) {
            return Result.EMPTY;
        }
        if (PatternOptimizer.hasUnknownBusyCpu(grid)) {
            return Result.BUSY;
        }

        var jobPatterns = PatternOptimizer.getJobPatterns(grid);
        jobPatterns.addAll(pendingPatterns);
        var lockedPatterns = getLockedPatterns(grid);

        var outcomes = new LinkedHashMap<AEItemKey, Outcome>();
        var befores = new HashMap<AEItemKey, ItemStack>();
        var containers = PatternOptimizer.getPatternContainers(grid, false);
        for (var container : containers) {
            if (!allowsReplacement(container)) {
                continue;
            }
            for (var stack : container.getTerminalPatternInventory()) {
                var key = AEItemKey.of(stack);
                if (key == null || outcomes.containsKey(key)) {
                    continue;
                }
                var outcome = rewrite(stack, find, with, factor, scope);
                if (outcome != null && lockedPatterns.contains(key)) {
                    outcome = new Outcome(null, Skip.LOCKED_PROVIDER);
                } else if (outcome != null && jobPatterns.contains(key)) {
                    outcome = new Outcome(null, Skip.RUNNING_JOB);
                }
                outcomes.put(key, outcome);
                if (outcome != null && simulate) {
                    befores.put(key, stack.copy());
                }
            }
        }

        var rewritten = new HashSet<AEItemKey>();
        int skipped = 0;
        for (var entry : outcomes.entrySet()) {
            var outcome = entry.getValue();
            if (outcome != null) {
                if (outcome.result() != null) {
                    rewritten.add(entry.getKey());
                } else {
                    skipped++;
                }
            }
        }

        int changed = rewritten.size();
        if (simulate) {
            var rows = new ArrayList<Row>(Math.min(MAX_PREVIEW_ROWS, changed + skipped));
            addRows(rows, outcomes, befores, true);
            addRows(rows, outcomes, befores, false);
            return new Result(false, changed, skipped, rows, Set.of());
        }

        if (changed > 0) {
            for (var container : containers) {
                if (allowsReplacement(container)) {
                    rewriteContainer(container, outcomes);
                }
            }
        }
        return new Result(false, changed, skipped, List.of(), rewritten);
    }

    private static Set<AEItemKey> getLockedPatterns(IGrid grid) {
        var locked = new HashSet<AEItemKey>();
        for (var container : PatternOptimizer.getPatternContainers(grid, true)) {
            if (!allowsReplacement(container)) {
                for (var stack : container.getTerminalPatternInventory()) {
                    var key = AEItemKey.of(stack);
                    if (key != null) {
                        locked.add(key);
                    }
                }
            }
        }
        return locked;
    }

    private static boolean allowsReplacement(PatternContainer container) {
        if (container instanceof IConfigurableObject configurable) {
            var configManager = configurable.getConfigManager();
            if (configManager.hasSetting(Settings.ALLOW_PATTERN_REPLACEMENT)) {
                return configManager.getSetting(Settings.ALLOW_PATTERN_REPLACEMENT) == YesNo.YES;
            }
        }
        return true;
    }

    private static void addRows(List<Row> rows, Map<AEItemKey, Outcome> outcomes, Map<AEItemKey, ItemStack> befores,
            boolean changing) {
        for (var entry : outcomes.entrySet()) {
            if (rows.size() >= MAX_PREVIEW_ROWS) {
                return;
            }
            var outcome = entry.getValue();
            if (outcome != null && (outcome.result() != null) == changing) {
                rows.add(new Row(befores.get(entry.getKey()), outcome.result(), outcome.skip()));
            }
        }
    }

    private static void rewriteContainer(PatternContainer container, Map<AEItemKey, Outcome> outcomes) {
        PatternOptimizer.updatePatterns(container, inv -> {
            for (int slot = 0; slot < inv.size(); slot++) {
                var key = AEItemKey.of(inv.getStackInSlot(slot));
                var outcome = key != null ? outcomes.get(key) : null;
                if (outcome != null && outcome.result() != null) {
                    inv.setItemDirect(slot, outcome.result().copy());
                }
            }
        });
    }
}

package appeng.crafting.execution;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.tags.TagLoader;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.common.crafting.VanillaIngredientSerializer;
import net.minecraftforge.fml.util.thread.SidedThreadGroups;

import appeng.api.behaviors.ContainerItemStrategies;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.crafting.PatternInfo;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.IStorageProvider;
import appeng.api.storage.MEStorage;
import appeng.crafting.CraftingPlan;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.hooks.ticking.TickHandler;
import appeng.me.BenchmarkGrids;
import appeng.me.cluster.implementations.BenchmarkCraftingCpus;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.helpers.BaseActionSource;
import appeng.me.service.CraftingService;
import appeng.util.BootstrapMinecraftExtension;
import appeng.util.CraftingRecipeUtil;

/**
 * Measures how long the crafting service of a grid takes per server tick while a crafting CPU works on a large job that
 * uses many different patterns, each of which is handled by its own pattern provider.
 * <p>
 * The grid is made of bare grid nodes, and the CPU and pattern providers aren't blocks in a level. The patterns are
 * real crafting or processing patterns, encoded from vanilla crafting recipes.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
public class CraftingCpuBenchmark {
    /**
     * Number of distinct patterns that the job uses, and of pattern providers.
     */
    private static final int PATTERNS = 64;
    /**
     * Co-processors of the CPU, which limit how many patterns it pushes per tick.
     */
    private static final int CO_PROCESSORS = 64;
    /**
     * How often each pattern is crafted by the job. Large enough that the job doesn't run out of work while measuring.
     */
    private static final long CRAFTS_PER_PATTERN = 1_000_000_000L;

    private static final VarHandle TICK_COUNTER;

    static {
        try {
            TICK_COUNTER = MethodHandles.privateLookupIn(TickHandler.class, MethodHandles.lookup())
                    .findVarHandle(TickHandler.class, "tickCounter", long.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public enum ProviderState {
        /**
         * All pattern providers are busy, i.e. the machines they push to are still working on earlier patterns. The CPU
         * waits for them, which is what a CPU does most of the time when it works on a large job.
         */
        BUSY,
        /**
         * All pattern providers accept every pattern that is pushed to them, as fast as the CPU can push them.
         */
        IDLE
    }

    public enum PatternType {
        /**
         * Crafting patterns, encoded from the recipes.
         */
        CRAFTING,
        /**
         * Processing patterns with the same inputs and outputs as the recipes.
         */
        PROCESSING
    }

    @Param
    public ProviderState providers;

    @Param
    public PatternType patterns;

    /**
     * Whether the patterns allow substitutions. Only applies to crafting patterns.
     */
    @Param({ "false", "true" })
    public boolean substitutions;

    private CraftingService craftingService;

    @Setup
    public void setup() throws Exception {
        new BootstrapMinecraftExtension().beforeAll(null);
        // Grids may only be created on the server thread
        var setup = new FutureTask<Void>(() -> {
            setupOnServerThread();
            return null;
        });
        SidedThreadGroups.SERVER.newThread(setup).start();
        setup.get();
    }

    private void setupOnServerThread() {
        // Only used to look up recipes, which crafting patterns only do when they are decoded
        var level = mock(ServerLevel.class, withSettings().stubOnly());
        var recipeManager = loadVanillaRecipes();
        when(level.getRecipeManager()).thenReturn(recipeManager);
        when(level.registryAccess()).thenReturn(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));

        List<IPatternDetails> patterns;
        // Looks up the fluids contained in items, which needs capabilities that only work once Forge was launched
        try (var ignored = mockStatic(ContainerItemStrategies.class)) {
            patterns = encodePatterns(level);
        }

        var hub = BenchmarkGrids.createNode(level);
        BenchmarkGrids.connect(hub, BenchmarkGrids.createPowerNode(level));
        BenchmarkGrids.connect(hub, BenchmarkGrids.createNode(level, IStorageProvider.class,
                mounts -> mounts.mount(new UnlimitedStorage())));
        var providerServices = new ArrayList<PatternProvider>();
        for (var pattern : patterns) {
            var provider = new PatternProvider(pattern, providers == ProviderState.BUSY);
            providerServices.add(provider);
            BenchmarkGrids.connect(hub, BenchmarkGrids.createNode(level, ICraftingProvider.class, provider));
        }
        var cpuNode = BenchmarkGrids.createNode(level);
        BenchmarkGrids.connect(hub, cpuNode);

        var grid = hub.getGrid();
        // Let the grid finish booting
        for (int i = 0; i < 10; i++) {
            BenchmarkGrids.tick(grid, level);
        }
        if (!cpuNode.isActive()) {
            throw new IllegalStateException("The grid did not become active");
        }

        craftingService = (CraftingService) grid.getCraftingService();
        var cpu = BenchmarkCraftingCpus.create(level, cpuNode, CO_PROCESSORS);
        addCpu(craftingService, cpu);

        var result = cpu.submitJob(grid, createPlan(patterns), new BaseActionSource(), null);
        if (!result.successful()) {
            throw new IllegalStateException("Failed to submit the job: " + result);
        }

        // Make sure that the CPU does what it is expected to do
        for (int i = 0; i < 10; i++) {
            tick();
        }
        var pushed = providerServices.stream().mapToLong(p -> p.pushed).sum();
        if (providers == ProviderState.BUSY ? pushed != 0 : pushed == 0) {
            throw new IllegalStateException("Unexpected number of pushed patterns: " + pushed);
        }
        if (!cpu.craftingLogic.hasJob()) {
            throw new IllegalStateException("The CPU is not working on the job");
        }
    }

    /**
     * One server tick, as far as the crafting service is concerned.
     */
    @Benchmark
    public void tick() {
        // The crafting service and CPUs use the tick counter to detect changes that happened since the previous tick
        TICK_COUNTER.getAndAdd(TickHandler.instance(), 1L);
        craftingService.onServerEndTick();
    }

    /**
     * Loads the recipes of the vanilla data pack, and the item tags their ingredients refer to.
     */
    private static RecipeManager loadVanillaRecipes() {
        CraftingHelper.register(new ResourceLocation("minecraft", "item"), VanillaIngredientSerializer.INSTANCE);

        var recipeManager = new RecipeManager();
        try (var resources = new MultiPackResourceManager(PackType.SERVER_DATA,
                List.of(ServerPacksSource.createVanillaPackSource()))) {
            var tags = new TagLoader<Holder<Item>>(
                    id -> BuiltInRegistries.ITEM.getHolder(ResourceKey.create(Registries.ITEM, id)), "tags/items")
                    .loadAndBuild(resources);
            // Tags are unordered, but every run should encode the same items
            BuiltInRegistries.ITEM.bindTags(tags.entrySet().stream().collect(Collectors.toMap(
                    entry -> TagKey.create(Registries.ITEM, entry.getKey()),
                    entry -> entry.getValue().stream()
                            .sorted(Comparator.comparingInt(holder -> BuiltInRegistries.ITEM.getId(holder.value())))
                            .toList())));

            recipeManager.reload(CompletableFuture::completedFuture, resources, InactiveProfiler.INSTANCE,
                    InactiveProfiler.INSTANCE, Runnable::run, Runnable::run).join();
        }
        return recipeManager;
    }

    /**
     * Encodes patterns for vanilla crafting recipes, picked evenly from all of them.
     */
    private List<IPatternDetails> encodePatterns(ServerLevel level) {
        var recipes = level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                .filter(recipe -> recipe instanceof ShapedRecipe || recipe instanceof ShapelessRecipe)
                .sorted(Comparator.comparing(recipe -> recipe.getId().toString()))
                .toList();

        var candidates = new ArrayList<IPatternDetails>();
        for (var recipe : recipes) {
            var pattern = encodePattern(recipe, level);
            if (pattern != null) {
                candidates.add(pattern);
            }
        }
        if (candidates.size() < PATTERNS) {
            throw new IllegalStateException("Only found " + candidates.size() + " usable crafting recipes");
        }

        var patterns = new ArrayList<IPatternDetails>(PATTERNS);
        for (int i = 0; i < PATTERNS; i++) {
            patterns.add(candidates.get(i * candidates.size() / PATTERNS));
        }
        return patterns;
    }

    private IPatternDetails encodePattern(CraftingRecipe recipe, ServerLevel level) {
        try {
            var ingredients = CraftingRecipeUtil.ensure3by3CraftingMatrix(recipe).stream()
                    .map(ingredient -> ingredient.isEmpty() ? ItemStack.EMPTY : ingredient.getItems()[0])
                    .toArray(ItemStack[]::new);
            var result = recipe.getResultItem(level.registryAccess());
            if (result.isEmpty()) {
                return null;
            }
            // Only use recipes that can be encoded as crafting patterns, so that both pattern types use the same
            // recipes
            var encoded = PatternDetailsHelper.encodeCraftingPattern(recipe, ingredients, result, substitutions, false,
                    PatternInfo.EMPTY);
            if (!(PatternDetailsHelper.decodePattern(encoded, level) instanceof AECraftingPattern pattern)) {
                return null;
            }
            if (patterns == PatternType.CRAFTING) {
                return pattern;
            }

            var inputs = Arrays.stream(ingredients).map(GenericStack::fromItemStack).toArray(GenericStack[]::new);
            var encodedProcessing = PatternDetailsHelper.encodeProcessingPattern(inputs,
                    new GenericStack[] { GenericStack.fromItemStack(result) }, PatternInfo.EMPTY);
            return PatternDetailsHelper.decodePattern(encodedProcessing,
                    level) instanceof AEProcessingPattern processingPattern ? processingPattern : null;
        } catch (RuntimeException e) {
            return null; // Not every recipe can be encoded, i.e. because it is too large
        }
    }

    /**
     * A plan that crafts every pattern {@link #CRAFTS_PER_PATTERN} times, and uses all of the required ingredients from
     * storage.
     */
    private static CraftingPlan createPlan(List<IPatternDetails> patterns) {
        var usedItems = new KeyCounter();
        Map<IPatternDetails, Long> patternTimes = new HashMap<>();
        for (var pattern : patterns) {
            for (var input : pattern.getInputs()) {
                var template = input.getPossibleInputs()[0];
                usedItems.add(template.what(), template.amount() * input.getMultiplier() * CRAFTS_PER_PATTERN);
            }
            patternTimes.put(pattern, CRAFTS_PER_PATTERN);
        }
        var finalOutput = new GenericStack(patterns.get(0).getPrimaryOutput().what(), CRAFTS_PER_PATTERN);
        return new CraftingPlan(finalOutput, 0, false, false, usedItems, new KeyCounter(), new KeyCounter(),
                patternTimes);
    }

    @SuppressWarnings("unchecked")
    private static void addCpu(CraftingService craftingService, CraftingCPUCluster cpu) {
        // The crafting service only finds CPUs that are made of blocks in a level
        try {
            var field = CraftingService.class.getDeclaredField("craftingCPUClusters");
            field.setAccessible(true);
            ((Set<CraftingCPUCluster>) field.get(craftingService)).add(cpu);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static class PatternProvider implements ICraftingProvider {
        private final List<IPatternDetails> patterns;
        private final boolean busy;
        long pushed;

        PatternProvider(IPatternDetails pattern, boolean busy) {
            this.patterns = List.of(pattern);
            this.busy = busy;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return patterns;
        }

        @Override
        public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
            pushed++;
            return true;
        }

        @Override
        public boolean isBusy() {
            return busy;
        }
    }

    /**
     * Storage that has an unlimited amount of everything, and accepts everything.
     */
    private static class UnlimitedStorage implements MEStorage {
        @Override
        public long insert(AEKey what, long amount, Actionable mode, IActionSource source) {
            return amount;
        }

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            return amount;
        }

        @Override
        public Component getDescription() {
            return Component.literal("Unlimited storage");
        }
    }
}

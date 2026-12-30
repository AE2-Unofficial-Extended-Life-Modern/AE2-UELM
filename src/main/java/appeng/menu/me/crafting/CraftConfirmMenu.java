/*
 * This file is part of Applied Energistics 2.
 * Copyright (c) 2013 - 2014, AlgorithmX2, All rights reserved.
 *
 * Applied Energistics 2 is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Applied Energistics 2 is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with Applied Energistics 2.  If not, see <http://www.gnu.org/licenses/lgpl>.
 */

package appeng.menu.me.crafting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Future;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.Level;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.crafting.UnsuitableCpus;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.ISubMenuHost;
import appeng.core.AELog;
import appeng.core.localization.GuiText;
import appeng.core.sync.packets.CraftConfirmPlanPacket;
import appeng.core.sync.packets.PatternOptimizerDataPacket;
import appeng.crafting.execution.CraftingSubmitMode;
import appeng.crafting.execution.CraftingSubmitResult;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.crafting.pattern.PatternOptimization;
import appeng.crafting.pattern.PatternOptimizer;
import appeng.helpers.IMenuCraftingPacket;
import appeng.me.helpers.PlayerSource;
import appeng.me.service.CraftingService;
import appeng.menu.AEBaseMenu;
import appeng.menu.ISubMenu;
import appeng.menu.MenuOpener;
import appeng.menu.guisync.GuiSync;
import appeng.menu.guisync.PacketWritable;
import appeng.menu.implementations.MenuTypeBuilder;
import appeng.menu.locator.MenuLocator;

/**
 * @see appeng.client.gui.me.crafting.CraftConfirmScreen
 */
public class CraftConfirmMenu extends AEBaseMenu implements ISubMenu {

    private static final String ACTION_BACK = "back";
    private static final String ACTION_CYCLE_CPU = "cycleCpu";
    private static final String ACTION_START_JOB = "startJob";
    private static final String ACTION_REPLAN = "replan";
    private static final String ACTION_REQUEST_PATTERN_OPTIMIZER = "requestPatternOptimizer";
    private static final String ACTION_OPTIMIZE_PATTERNS = "optimizePatterns";

    private static final SyncableSubmitResult NO_ERROR = new SyncableSubmitResult((ICraftingSubmitResult) null);

    public static final MenuType<CraftConfirmMenu> TYPE = MenuTypeBuilder
            .create(CraftConfirmMenu::new, ISubMenuHost.class)
            .build("craftconfirm");
    private final CraftingCPUCycler cpuCycler;

    private ICraftingCPU selectedCpu;

    private AEKey whatToCraft;
    private long amount;
    private CalculationStrategy strategy = CalculationStrategy.REPORT_MISSING_ITEMS;
    private Future<ICraftingPlan> job;
    private ICraftingPlan result;

    @GuiSync(3)
    public boolean autoStart = false;

    // Indicates whether any CPUs are available
    @GuiSync(6)
    public boolean noCPU = true;

    // Properties of the currently selected crafting CPU, this can be null
    // if no CPUs are available, or if an automatic one is selected
    @GuiSync(1)
    public long cpuBytesAvail;
    @GuiSync(2)
    public int cpuCoProcessors;
    @GuiSync(7)
    public Component cpuName;
    @GuiSync(8)
    public SyncableSubmitResult submitError = NO_ERROR;
    // High id: add-ons mix their own fields into this menu
    @GuiSync(701)
    public boolean canOptimizePatterns;

    // Same order as the entries sent to the client, which refers to them by index
    private List<AEProcessingPattern> patternOptimizerCandidates = List.of();
    @Nullable
    private PendingOptimization pendingOptimization;
    @Nullable
    private List<PatternOptimizerEntry> pendingPatternOptimizerEntries;

    private CraftingPlanSummary plan;

    private final ISubMenuHost host;

    /**
     * List of stacks to craft, once this request is through. This is currently used when requesting multiple
     * ingredients of a recipe in REI at the same time via ctrl+click.
     * <p>
     * The list is empty if the stacks have been requested via REI and canceling should just return to the screen, null
     * if canceling should return to the craft amount menu.
     */
    @Nullable
    private List<IMenuCraftingPacket.AutoCraftEntry> autoCraftingQueue;
    private List<Integer> requestedSlots;

    public CraftConfirmMenu(int id, Inventory ip, ISubMenuHost te) {
        super(TYPE, id, ip, te);
        this.host = te;
        this.cpuCycler = new CraftingCPUCycler(this::cpuMatches, this::onCPUSelectionChanged);
        // A player can select no crafting CPU to use a suitable one automatically
        this.cpuCycler.setAllowNoSelection(true);

        registerClientAction(ACTION_BACK, this::goBack);
        registerClientAction(ACTION_CYCLE_CPU, Boolean.class, this::cycleSelectedCPU);
        registerClientAction(ACTION_START_JOB, Boolean.class, this::startJob);
        registerClientAction(ACTION_REPLAN, this::replan);
        registerClientAction(ACTION_REQUEST_PATTERN_OPTIMIZER, this::requestPatternOptimizer);
        registerClientAction(ACTION_OPTIMIZE_PATTERNS, OptimizePatternsRequest.class, this::optimizePatterns);
    }

    /**
     * Open with a list of items to craft, i.e. via REI ctrl+click.
     */
    public static void openWithCraftingList(@Nullable IActionHost terminal, ServerPlayer player,
            @Nullable MenuLocator locator, List<IMenuCraftingPacket.AutoCraftEntry> stacksToCraft) {
        if (terminal == null || locator == null || stacksToCraft.isEmpty()) {
            return;
        }

        var firstToCraft = stacksToCraft.get(0);
        var subsequentCrafts = stacksToCraft.subList(1, stacksToCraft.size());

        try {
            MenuOpener.open(CraftConfirmMenu.TYPE, player, locator);

            if (player.containerMenu instanceof CraftConfirmMenu ccc) {
                if (!ccc.planJob(
                        firstToCraft.what(),
                        firstToCraft.slots().size(),
                        // Use CRAFT_LESS to still try to partially craft the ingredients.
                        CalculationStrategy.CRAFT_LESS)) {
                    ccc.setValidMenu(false);
                    return;
                }

                ccc.autoCraftingQueue = subsequentCrafts;
                ccc.requestedSlots = firstToCraft.slots();
                ccc.broadcastChanges();
            }
        } catch (Throwable e) {
            AELog.info(e);
        }
    }

    public boolean planJob(AEKey what, long amount, CalculationStrategy strategy) {
        if (this.job != null) {
            this.job.cancel(true);
        }
        this.result = null;
        this.patternOptimizerCandidates = List.of();
        this.clearError();

        this.whatToCraft = what;
        this.amount = amount;
        this.strategy = strategy;

        var player = getPlayer();

        var grid = getGrid();
        if (grid == null) {
            return false;
        }

        var cg = grid.getCraftingService();

        this.job = cg.beginCraftingCalculation(
                player.level(),
                this::getActionSrc,
                what,
                amount,
                strategy);
        return true;
    }

    public void cycleSelectedCPU(boolean next) {
        if (isClientSide()) {
            sendClientAction(ACTION_CYCLE_CPU, next);
        } else {
            this.cpuCycler.cycleCpu(next);
        }
    }

    @Override
    public void broadcastChanges() {
        if (isClientSide()) {
            return;
        }

        var grid = this.getGrid();

        // Close the screen if the grid no longer exists
        if (grid == null) {
            this.setValidMenu(false);
            return;
        }

        this.cpuCycler.detectAndSendChanges(grid);
        this.canOptimizePatterns = PatternOptimizer.hasActiveMatrix(grid);

        super.broadcastChanges();

        if (this.job != null && this.job.isDone()) {
            try {
                this.result = this.job.get();

                if (this.pendingOptimization != null && !acceptOptimization()) {
                    if (!planJob(whatToCraft, amount, strategy)) {
                        this.setValidMenu(false);
                    }
                    return;
                }

                if (!this.result.simulation() && this.isAutoStart()) {
                    this.startJob();
                    return;
                }

                this.plan = CraftingPlanSummary.fromJob(getGrid(), getActionSrc(), this.result);

                sendPacketToClient(new CraftConfirmPlanPacket(plan));
            } catch (Throwable e) {
                this.getPlayerInventory().player.sendSystemMessage(Component.literal("Error: " + e));
                AELog.warn("Failed to start crafting job.", e);
                undoOptimization();
                this.setValidMenu(false);
                this.result = null;
            }

            this.job = null;
        }
    }

    private IGrid getGrid() {
        final IActionHost h = (IActionHost) this.getTarget();
        final IGridNode a = h.getActionableNode();
        return a != null ? a.getGrid() : null;
    }

    private boolean cpuMatches(ICraftingCPU c) {
        if (this.plan == null) {
            return true;
        }
        return c.getAvailableStorage() >= this.plan.getUsedBytes() && !c.isBusy();
    }

    public void startJob() {
        startJob(false);
    }

    public void startJob(boolean allowMissing) {
        clearError();

        if (isClientSide()) {
            sendClientAction(ACTION_START_JOB, allowMissing);
            return;
        }

        if (this.result == null) {
            return;
        }

        if (this.result.simulation() && !allowMissing) {
            return;
        }
        if (!this.result.simulation()) {
            allowMissing = false;
        }

        var grid = this.getGrid();
        if (grid == null) {
            return;
        }

        final ICraftingService cc = grid.getCraftingService();
        var mode = allowMissing ? CraftingSubmitMode.ALLOW_MISSING : CraftingSubmitMode.NORMAL;
        var submitResult = ((CraftingService) cc).submitJob(this.result, null, this.selectedCpu, true,
                this.getActionSrc(), mode);
        this.setAutoStart(false);
        if (submitResult.successful()) {
            if (autoCraftingQueue != null && !autoCraftingQueue.isEmpty()) {
                // Process next stack!
                CraftConfirmMenu.openWithCraftingList(getActionHost(), (ServerPlayer) getPlayer(), getLocator(),
                        autoCraftingQueue);
            } else {
                this.host.returnToMainMenu(getPlayer(), this);
            }
        } else {
            AELog.info("Couldn't submit crafting job for %dx%s: %s [Detail: %s]",
                    result.finalOutput().amount(),
                    result.finalOutput().what(),
                    submitResult.errorCode(),
                    submitResult.errorDetail());
            this.submitError = new SyncableSubmitResult(submitResult);
        }
    }

    private IActionSource getActionSrc() {
        return new PlayerSource(this.getPlayerInventory().player, (IActionHost) this.getTarget());
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (this.job != null) {
            this.job.cancel(true);
            this.job = null;
        }
        undoOptimization();
    }

    private void onCPUSelectionChanged(CraftingCPURecord cpuRecord, boolean cpusAvailable) {
        noCPU = !cpusAvailable;

        if (cpuRecord == null) {
            cpuBytesAvail = 0;
            cpuCoProcessors = 0;
            cpuName = null;
            selectedCpu = null;
        } else {
            cpuBytesAvail = cpuRecord.getSize();
            cpuCoProcessors = cpuRecord.getProcessors();
            cpuName = cpuRecord.getName();
            selectedCpu = cpuRecord.getCpu();
        }
    }

    public Level getLevel() {
        return this.getPlayerInventory().player.level();
    }

    public boolean isAutoStart() {
        return this.autoStart;
    }

    public void setAutoStart(boolean autoStart) {
        this.autoStart = autoStart;
    }

    public long getCpuAvailableBytes() {
        return this.cpuBytesAvail;
    }

    public int getCpuCoProcessors() {
        return this.cpuCoProcessors;
    }

    public Component getName() {
        return this.cpuName;
    }

    public boolean hasNoCPU() {
        return this.noCPU;
    }

    public void setJob(Future<ICraftingPlan> job) {
        this.job = job;
    }

    /**
     * @return The summary of the crafting plan. This is null as long as the plan has not yet finished computing, or it
     *         wasn't synced to the client yet.
     */
    @Nullable
    public CraftingPlanSummary getPlan() {
        return this.plan;
    }

    public void setPlan(CraftingPlanSummary plan) {
        this.plan = plan;
    }

    public void goBack() {
        clearError();

        Player player = getPlayerInventory().player;
        if (player instanceof ServerPlayer serverPlayer) {
            if (autoCraftingQueue != null && !autoCraftingQueue.isEmpty()) {
                // Process next stack!
                CraftConfirmMenu.openWithCraftingList(getActionHost(), (ServerPlayer) getPlayer(), getLocator(),
                        autoCraftingQueue);
            } else if (whatToCraft != null) {
                CraftAmountMenu.open(serverPlayer, getLocator(), whatToCraft, amount);
            } else {
                // Go back to host menu
                this.host.returnToMainMenu(getPlayer(), this);
            }
        } else {
            sendClientAction(ACTION_BACK);
        }
    }

    @Override
    public ISubMenuHost getHost() {
        return host;
    }

    public void replan() {
        clearError();

        if (isClientSide()) {
            sendClientAction(ACTION_REPLAN);
            return;
        }

        if (whatToCraft != null) {
            if (!planJob(whatToCraft, amount, CalculationStrategy.CRAFT_LESS)) {
                goBack();
            }
        } else {
            goBack();
        }
    }

    public void clearError() {
        this.submitError = NO_ERROR;
    }

    public void requestPatternOptimizer() {
        if (isClientSide()) {
            sendClientAction(ACTION_REQUEST_PATTERN_OPTIMIZER);
            return;
        }

        var grid = getGrid();
        if (this.result == null || this.result.simulation() || !PatternOptimizer.hasActiveMatrix(grid)) {
            return;
        }

        var blocked = getBlockedPatterns(grid);
        var rewritable = PatternOptimizer.getRewritablePatterns(grid);
        boolean frozen = PatternOptimizer.hasUnknownBusyCpu(grid);
        var candidates = new ArrayList<Map.Entry<AEProcessingPattern, Long>>();
        for (var entry : this.result.patternTimes().entrySet()) {
            if (!frozen
                    && entry.getKey() instanceof AEProcessingPattern pattern
                    && entry.getValue() > 1
                    && PatternOptimizer.getMaxShift(grid, pattern) > 0
                    && rewritable.contains(pattern.getDefinition())
                    && !blocked.contains(pattern.getDefinition())) {
                candidates.add(Map.entry(pattern, entry.getValue()));
            }
        }
        candidates.sort(Map.Entry.<AEProcessingPattern, Long>comparingByValue().reversed());

        var patterns = new ArrayList<AEProcessingPattern>(candidates.size());
        var entries = new ArrayList<PatternOptimizerEntry>(candidates.size());
        for (var candidate : candidates) {
            var pattern = candidate.getKey();
            patterns.add(pattern);
            entries.add(new PatternOptimizerEntry(pattern.getPrimaryOutput(), candidate.getValue(),
                    PatternOptimizer.getMaxShift(grid, pattern), PatternOptimizer.returnsInput(pattern)));
        }
        this.patternOptimizerCandidates = patterns;
        sendPacketToClient(new PatternOptimizerDataPacket(entries));
    }

    public void optimizePatterns(long maxSteps, int[] excluded) {
        if (isClientSide()) {
            this.plan = null;
            sendClientAction(ACTION_OPTIMIZE_PATTERNS, new OptimizePatternsRequest(maxSteps, excluded));
            return;
        }

        var grid = getGrid();
        if (this.result == null || this.result.simulation() || maxSteps <= 0
                || !PatternOptimizer.hasActiveMatrix(grid)) {
            // The client already cleared its plan, so send it back
            if (this.plan != null) {
                sendPacketToClient(new CraftConfirmPlanPacket(this.plan));
            }
            return;
        }

        var excludedSet = new HashSet<Integer>();
        if (excluded != null) {
            for (int index : excluded) {
                excludedSet.add(index);
            }
        }

        var blocked = getBlockedPatterns(grid);
        var shifts = new HashMap<AEItemKey, Integer>();
        int candidateCount = PatternOptimizer.hasUnknownBusyCpu(grid) ? 0 : this.patternOptimizerCandidates.size();
        for (int i = 0; i < candidateCount; i++) {
            var pattern = this.patternOptimizerCandidates.get(i);
            var times = this.result.patternTimes().get(pattern);
            if (excludedSet.contains(i) || times == null || blocked.contains(pattern.getDefinition())) {
                continue;
            }
            int shift = PatternOptimizer.computeShift(times, maxSteps,
                    PatternOptimizer.getMaxShift(grid, pattern));
            if (shift > 0) {
                shifts.put(pattern.getDefinition(), shift);
            }
        }

        var optimization = PatternOptimizer.apply(grid, shifts);
        if (!optimization.isEmpty()) {
            this.pendingOptimization = new PendingOptimization(optimization, this.result.finalOutput().amount());
        }
        replanOtherMenus(Set.of(grid), shifts.keySet());

        this.plan = null;
        if (whatToCraft == null || !planJob(whatToCraft, amount, strategy)) {
            goBack();
        }
    }

    private boolean acceptOptimization() {
        var pending = this.pendingOptimization;
        if (this.result.simulation() || this.result.finalOutput().amount() < pending.craftedAmount()) {
            if (undoOptimization()) {
                getPlayer().sendSystemMessage(GuiText.PatternOptimizerReverted.text());
            }
            return false;
        }

        this.pendingOptimization = null;
        var undone = pending.optimization().undoUnused(this.result);
        if (!undone.changed().isEmpty()) {
            replanOtherMenus(undone.grids(), undone.changed());
            getPlayer().sendSystemMessage(GuiText.PatternOptimizerUnused.text());
        }
        return true;
    }

    private boolean undoOptimization() {
        var pending = this.pendingOptimization;
        if (pending == null) {
            return true;
        }
        this.pendingOptimization = null;

        var undone = pending.optimization().undo();
        replanOtherMenus(undone.grids(), undone.changed());
        if (!undone.complete()) {
            getPlayer().sendSystemMessage(GuiText.PatternOptimizerKept.text());
        }
        return undone.complete();
    }

    private Set<AEItemKey> getBlockedPatterns(IGrid grid) {
        var blocked = PatternOptimizer.getBlockedPatterns(grid);
        blocked.addAll(getPendingOptimizedPatterns(getOtherMenus()));
        return blocked;
    }

    private List<CraftConfirmMenu> getOtherMenus() {
        if (!(getPlayer() instanceof ServerPlayer serverPlayer)) {
            return List.of();
        }
        var menus = getOpenMenus(serverPlayer.getServer());
        menus.remove(this);
        return menus;
    }

    private static List<CraftConfirmMenu> getOpenMenus(MinecraftServer server) {
        var menus = new ArrayList<CraftConfirmMenu>();
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.containerMenu instanceof CraftConfirmMenu menu) {
                menus.add(menu);
            }
        }
        return menus;
    }

    public static Set<AEItemKey> getPendingOptimizedPatterns(MinecraftServer server) {
        return getPendingOptimizedPatterns(getOpenMenus(server));
    }

    // Another player's optimization could no longer be undone if its patterns were rewritten again
    private static Set<AEItemKey> getPendingOptimizedPatterns(List<CraftConfirmMenu> menus) {
        var patterns = new HashSet<AEItemKey>();
        for (var menu : menus) {
            if (menu.pendingOptimization != null) {
                patterns.addAll(menu.pendingOptimization.optimization().getRewrittenPatterns());
            }
        }
        return patterns;
    }

    private void replanOtherMenus(Set<IGrid> grids, Set<AEItemKey> changed) {
        replanMenus(getOtherMenus(), grids, changed);
    }

    public static void replanOpenMenus(MinecraftServer server, IGrid grid, Set<AEItemKey> changed) {
        replanMenus(getOpenMenus(server), Set.of(grid), changed);
    }

    private static void replanMenus(List<CraftConfirmMenu> menus, Set<IGrid> grids, Set<AEItemKey> changed) {
        if (changed.isEmpty()) {
            return;
        }
        for (var menu : menus) {
            var grid = menu.getGrid();
            if (grid != null && grids.contains(grid)) {
                menu.onPatternsRewritten(changed);
            }
        }
    }

    private void onPatternsRewritten(Set<AEItemKey> changed) {
        boolean affected = this.job != null;
        if (this.result != null) {
            for (var pattern : this.result.patternTimes().keySet()) {
                if (changed.contains(pattern.getDefinition())) {
                    affected = true;
                    break;
                }
            }
        }
        if (affected && whatToCraft != null) {
            planJob(whatToCraft, amount, strategy);
        }
    }

    public void setPatternOptimizerEntries(List<PatternOptimizerEntry> entries) {
        this.pendingPatternOptimizerEntries = entries;
    }

    @Nullable
    public List<PatternOptimizerEntry> takePatternOptimizerEntries() {
        var entries = this.pendingPatternOptimizerEntries;
        this.pendingPatternOptimizerEntries = null;
        return entries;
    }

    private void optimizePatterns(@Nullable OptimizePatternsRequest request) {
        if (request != null) {
            optimizePatterns(request.maxSteps, request.excluded);
        }
    }

    private record PendingOptimization(PatternOptimization optimization, long craftedAmount) {
    }

    public static class OptimizePatternsRequest {
        public long maxSteps;
        public int[] excluded;

        public OptimizePatternsRequest() {
        }

        public OptimizePatternsRequest(long maxSteps, int[] excluded) {
            this.maxSteps = maxSteps;
            this.excluded = excluded;
        }
    }

    // Helper to sync the crafting result error
    public record SyncableSubmitResult(@Nullable ICraftingSubmitResult result) implements PacketWritable {
        public SyncableSubmitResult(FriendlyByteBuf data) {
            this(readFromPacket(data));
        }

        @Override
        public boolean equals(Object obj) {
            // We use referential equality to ensure that setting a new error is always synced to the client
            // even if the content remains the same.
            return this == obj;
        }

        private static ICraftingSubmitResult readFromPacket(FriendlyByteBuf data) {
            if (!data.readBoolean()) {
                return null;
            }

            if (data.readBoolean()) {
                return CraftingSubmitResult.successful(null);
            }

            var errorCode = data.readEnum(CraftingSubmitErrorCode.class);
            return switch (errorCode) {
                case NO_SUITABLE_CPU_FOUND -> {
                    var unsuitableCpus = new UnsuitableCpus(
                            data.readInt(),
                            data.readInt(),
                            data.readInt(),
                            data.readInt());
                    yield CraftingSubmitResult.noSuitableCpu(unsuitableCpus);
                }
                case MISSING_INGREDIENT -> {
                    var missingIngredient = GenericStack.readBuffer(data);
                    yield CraftingSubmitResult.missingIngredient(missingIngredient);
                }
                default -> CraftingSubmitResult.simpleError(errorCode);
            };
        }

        @Override
        public void writeToPacket(FriendlyByteBuf data) {
            if (result == null) {
                data.writeBoolean(false);
                return;
            }

            data.writeBoolean(true);
            data.writeBoolean(result.successful());
            // We do not synchronize the link
            if (!result.successful()) {
                var errorCode = Objects.requireNonNull(result.errorCode());
                data.writeEnum(errorCode);
                // Write details based on error code
                switch (errorCode) {
                    case NO_SUITABLE_CPU_FOUND -> {
                        var unsuitableCpus = Objects.requireNonNull((UnsuitableCpus) result.errorDetail());
                        data.writeInt(unsuitableCpus.offline());
                        data.writeInt(unsuitableCpus.busy());
                        data.writeInt(unsuitableCpus.tooSmall());
                        data.writeInt(unsuitableCpus.excluded());
                    }
                    case MISSING_INGREDIENT -> {
                        var missingIngredient = Objects.requireNonNull((GenericStack) result.errorDetail());
                        GenericStack.writeBuffer(missingIngredient, data);
                    }
                }
            }
        }
    }

}

package appeng.server.testplots;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import org.apache.commons.lang3.mutable.MutableObject;

import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.crafting.PatternReplacementMatrixBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEParts;
import appeng.crafting.pattern.PatternReplacer;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.service.CraftingService;
import appeng.menu.MenuOpener;
import appeng.menu.implementations.PatternReplacementMenu;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.parts.reporting.ItemTerminalPart;
import appeng.server.testworld.PlotBuilder;
import appeng.server.testworld.PlotTestHelper;
import appeng.server.testworld.TestCraftingJob;

public final class PatternReplacementPlots {
    private static final BlockPos FREE_PROVIDER = BlockPos.ZERO;
    private static final BlockPos LOCKED_PROVIDER = BlockPos.ZERO.east();
    private static final BlockPos ENERGY_CELL = BlockPos.ZERO.below();
    private static final BlockPos CPU = BlockPos.ZERO.east();
    private static final BlockPos MATRIX = BlockPos.ZERO.west();
    private static final BlockPos TERMINAL = BlockPos.ZERO.south();

    private PatternReplacementPlots() {
    }

    @TestPlot("pattern_replacement")
    public static void patternReplacement(PlotBuilder plot) {
        plot.creativeEnergyCell(BlockPos.ZERO.below());
        plot.blockEntity(FREE_PROVIDER, AEBlocks.PATTERN_PROVIDER, provider -> {
            provider.getLogic().getPatternInv().addItems(sharedPattern());
            provider.getLogic().getPatternInv().addItems(freePattern());
        });
        plot.blockEntity(LOCKED_PROVIDER, AEBlocks.PATTERN_PROVIDER, provider -> {
            provider.getLogic().getConfigManager().putSetting(Settings.ALLOW_PATTERN_REPLACEMENT, YesNo.NO);
            provider.getLogic().getPatternInv().addItems(sharedPattern());
        });

        plot.test(helper -> helper.startSequence()
                .thenWaitUntil(() -> helper.check(helper.getGridNode(FREE_PROVIDER).isActive(), "grid not active"))
                .thenExecute(() -> {
                    var grid = helper.getGrid(FREE_PROVIDER);
                    var pending = PatternReplacer.apply(grid, AEItemKey.of(Items.IRON_INGOT),
                            AEItemKey.of(Items.GOLD_INGOT), PatternReplacer.parseFactor("1"),
                            PatternReplacer.Scope.INPUTS, Set.of(AEItemKey.of(freePattern())), true);
                    helper.assertEquals(FREE_PROVIDER, 0, pending.changed());
                    helper.assertEquals(FREE_PROVIDER, 2, pending.skipped());

                    var result = PatternReplacer.apply(grid, AEItemKey.of(Items.IRON_INGOT),
                            AEItemKey.of(Items.GOLD_INGOT), PatternReplacer.parseFactor("1"),
                            PatternReplacer.Scope.INPUTS, Set.of(), false);
                    helper.assertEquals(FREE_PROVIDER, 1, result.changed());
                    helper.assertEquals(FREE_PROVIDER, 1, result.skipped());

                    var free = (PatternProviderBlockEntity) helper.getBlockEntity(FREE_PROVIDER);
                    var locked = (PatternProviderBlockEntity) helper.getBlockEntity(LOCKED_PROVIDER);
                    var freeInv = free.getLogic().getPatternInv();
                    helper.check(ItemStack.matches(sharedPattern(), freeInv.getStackInSlot(0)),
                            "shared pattern was changed", FREE_PROVIDER);
                    helper.check(ItemStack.matches(sharedPattern(),
                            locked.getLogic().getPatternInv().getStackInSlot(0)),
                            "shared pattern was changed in the locked provider", LOCKED_PROVIDER);

                    var rewritten = pattern(Items.GOLD_INGOT, Items.IRON_BLOCK);
                    helper.check(ItemStack.matches(rewritten, freeInv.getStackInSlot(1)),
                            "free pattern was not rewritten", FREE_PROVIDER);
                    var offered = free.getLogic().getAvailablePatterns().stream()
                            .map(IPatternDetails::getDefinition)
                            .toList();
                    helper.check(offered.contains(AEItemKey.of(rewritten)), "rewritten pattern not offered",
                            FREE_PROVIDER);
                    helper.check(!offered.contains(AEItemKey.of(freePattern())), "old pattern still offered",
                            FREE_PROVIDER);
                })
                .thenSucceed());
    }

    @TestPlot("pattern_replacement_offline_cpu")
    public static void offlineCpu(PlotBuilder plot) {
        craftingNetwork(plot);

        plot.test(helper -> {
            var craftingJob = new TestCraftingJob(helper, FREE_PROVIDER, AEItemKey.of(Items.IRON_BLOCK), 1);
            helper.startSequence()
                    .thenWaitUntil(() -> helper.check(helper.getGridNode(CPU).isActive(), "CPU not active"))
                    .thenWaitUntil(craftingJob::tickUntilStarted)
                    .thenExecute(() -> helper.destroyBlock(ENERGY_CELL))
                    .thenWaitUntil(() -> helper.check(!helper.getGridNode(CPU).isActive(), "CPU is still active"))
                    .thenExecute(() -> {
                        var result = PatternReplacer.apply(helper.getGrid(FREE_PROVIDER),
                                AEItemKey.of(Items.IRON_INGOT), AEItemKey.of(Items.GOLD_INGOT),
                                PatternReplacer.parseFactor("1"), PatternReplacer.Scope.INPUTS, Set.of(), false);
                        helper.assertEquals(FREE_PROVIDER, 0, result.changed());
                        helper.assertEquals(FREE_PROVIDER, 1, result.skipped());
                    })
                    .thenSucceed();
        });
    }

    @TestPlot("pattern_replacement_open_plan")
    public static void openCraftingPlan(PlotBuilder plot) {
        craftingNetwork(plot);

        plot.test(helper -> {
            var player = addPlayer(helper);
            var pos = helper.absolutePos(TERMINAL);
            player.teleportTo(pos.getX(), pos.getY(), pos.getZ());
            var terminal = helper.getPart(TERMINAL, Direction.SOUTH, ItemTerminalPart.class);

            helper.startSequence()
                    .thenWaitUntil(() -> helper.check(helper.getGridNode(MATRIX).isActive(), "grid not active"))
                    .thenExecute(() -> {
                        MenuOpener.open(CraftConfirmMenu.TYPE, player, MenuLocators.forPart(terminal));
                        confirmMenu(player).planJob(AEItemKey.of(Items.IRON_BLOCK), 1,
                                CalculationStrategy.REPORT_MISSING_ITEMS);
                    })
                    .thenWaitUntil(() -> helper.check(confirmMenu(player).getPlan() != null, "no plan"))
                    .thenExecute(() -> replaceIronByGold(openMatrix(helper)))
                    .thenIdle(20)
                    .thenExecute(() -> {
                        confirmMenu(player).startJob();
                        var craftingService = helper.getGrid(FREE_PROVIDER).getCraftingService();
                        var jobPatterns = new HashSet<IPatternDetails>();
                        for (var cpu : craftingService.getCpus()) {
                            ((CraftingCPUCluster) cpu).craftingLogic.collectJobPatterns(jobPatterns);
                        }
                        helper.assertEquals(CPU, 1, jobPatterns.size());
                        for (var pattern : jobPatterns) {
                            helper.check(((CraftingService) craftingService).getProviders(pattern).iterator().hasNext(),
                                    "job uses a pattern without a provider", CPU);
                        }
                        player.getServer().getPlayerList().remove(player);
                    })
                    .thenSucceed();
        });
    }

    @TestPlot("pattern_replacement_preview")
    public static void previewFollowsPatterns(PlotBuilder plot) {
        plot.creativeEnergyCell(ENERGY_CELL);
        plot.block(FREE_PROVIDER, AEBlocks.PATTERN_PROVIDER);
        plot.block(MATRIX, AEBlocks.PATTERN_REPLACEMENT_MATRIX);

        plot.test(helper -> {
            var menu = new MutableObject<PatternReplacementMenu>();
            helper.startSequence()
                    .thenWaitUntil(() -> helper.check(helper.getGridNode(MATRIX).isActive(), "grid not active"))
                    .thenExecute(() -> {
                        menu.setValue(openMatrix(helper));
                        setIronToGold(menu.getValue());
                        menu.getValue().broadcastChanges();
                        helper.assertEquals(MATRIX, 0, menu.getValue().status.changed());

                        var provider = (PatternProviderBlockEntity) helper.getBlockEntity(FREE_PROVIDER);
                        provider.getLogic().getPatternInv().addItems(freePattern());
                    })
                    .thenWaitUntil(() -> {
                        menu.getValue().broadcastChanges();
                        helper.assertEquals(MATRIX, 1, menu.getValue().status.changed());
                    })
                    .thenExecute(() -> menu.getValue().apply())
                    .thenExecuteFor(40, () -> {
                        menu.getValue().broadcastChanges();
                        helper.assertEquals(MATRIX, 1, menu.getValue().status.applied());
                        helper.assertEquals(MATRIX, 0, menu.getValue().status.changed());
                    })
                    .thenSucceed();
        });
    }

    private static void craftingNetwork(PlotBuilder plot) {
        plot.creativeEnergyCell(ENERGY_CELL);
        plot.blockEntity(FREE_PROVIDER, AEBlocks.PATTERN_PROVIDER,
                provider -> provider.getLogic().getPatternInv().addItems(freePattern()));
        plot.block(CPU, AEBlocks.CRAFTING_STORAGE_1K);
        plot.block(MATRIX, AEBlocks.PATTERN_REPLACEMENT_MATRIX);
        plot.drive(BlockPos.ZERO.north()).addCreativeCell().add(Items.IRON_INGOT).add(Items.GOLD_INGOT);
        plot.cable(TERMINAL).part(Direction.SOUTH, AEParts.TERMINAL);
    }

    private static ServerPlayer addPlayer(PlotTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "test-player"));
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    private static CraftConfirmMenu confirmMenu(ServerPlayer player) {
        return (CraftConfirmMenu) player.containerMenu;
    }

    private static PatternReplacementMenu openMatrix(PlotTestHelper helper) {
        var matrix = (PatternReplacementMatrixBlockEntity) helper.getBlockEntity(MATRIX);
        return new PatternReplacementMenu(1, helper.makeMockPlayer().getInventory(), matrix);
    }

    private static void setIronToGold(PatternReplacementMenu menu) {
        var config = ((PatternReplacementMatrixBlockEntity) menu.getTarget()).getConfig();
        config.setStack(PatternReplacementMatrixBlockEntity.SLOT_FIND,
                new GenericStack(AEItemKey.of(Items.IRON_INGOT), 1));
        config.setStack(PatternReplacementMatrixBlockEntity.SLOT_WITH,
                new GenericStack(AEItemKey.of(Items.GOLD_INGOT), 1));
    }

    private static void replaceIronByGold(PatternReplacementMenu menu) {
        setIronToGold(menu);
        menu.apply();
    }

    private static ItemStack sharedPattern() {
        return pattern(Items.IRON_INGOT, Items.IRON_NUGGET);
    }

    private static ItemStack freePattern() {
        return pattern(Items.IRON_INGOT, Items.IRON_BLOCK);
    }

    private static ItemStack pattern(Item input, Item output) {
        return PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(AEItemKey.of(input), 2) },
                new GenericStack[] { new GenericStack(AEItemKey.of(output), 1) });
    }
}

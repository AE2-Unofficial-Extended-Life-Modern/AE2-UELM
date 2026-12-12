package appeng.crafting.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.crafting.PatternInfo;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.util.BootstrapMinecraft;

@BootstrapMinecraft
class AEProcessingPatternTest {
    private final AEItemKey torch = AEItemKey.of(Items.TORCH);
    private final AEItemKey namedTorch = AEItemKey
            .of(new ItemStack(Items.TORCH).setHoverName(Component.literal("Named torch")));
    private final Level level = mock(Level.class);

    /**
     * Inputs of processing patterns only accept exactly the key they were encoded with.
     */
    @Test
    void testValidTemplates() {
        var torchInput = createTorchInput();
        assertTrue(assertInstanceOf(AEPatternInput.class, torchInput).acceptsOnlyPrimaryInput());

        var inventory = new ListCraftingInventory(what -> {
        });
        inventory.insert(namedTorch, 5, Actionable.MODULATE);
        inventory.insert(AEItemKey.of(Items.DIAMOND), 5, Actionable.MODULATE);
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, torchInput, level)).isEmpty();

        inventory.insert(torch, 3, Actionable.MODULATE);
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, torchInput, level))
                .containsExactly(new InputTemplate(torch, 1));
    }

    /**
     * Only the inventory of a crafting CPU is looked up directly. Others, i.e. those of crafting calculations, are
     * still searched.
     */
    @Test
    void testOtherInventoriesAreSearched() {
        var inventory = mock(ICraftingInventory.class);
        when(inventory.findFuzzyTemplates(torch)).thenReturn(List.of(namedTorch, torch));

        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, createTorchInput(), level))
                .containsExactly(new InputTemplate(torch, 1));

        when(inventory.findFuzzyTemplates(torch)).thenReturn(List.of());
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, createTorchInput(), level)).isEmpty();
    }

    private IPatternDetails.IInput createTorchInput() {
        var encoded = PatternDetailsHelper.encodeProcessingPattern(
                new GenericStack[] { new GenericStack(torch, 2) },
                new GenericStack[] { new GenericStack(AEItemKey.of(Items.STICK), 1) }, PatternInfo.EMPTY);
        var pattern = assertInstanceOf(AEProcessingPattern.class,
                PatternDetailsHelper.decodePattern(AEItemKey.of(encoded), level));
        return pattern.getInputs()[0];
    }
}

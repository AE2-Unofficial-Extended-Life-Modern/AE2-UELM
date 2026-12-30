package appeng.crafting.pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.Level;

import appeng.api.behaviors.ContainerItemStrategies;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.crafting.PatternInfo;
import appeng.api.stacks.AEItemKey;
import appeng.core.AppEng;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.util.BootstrapMinecraft;

@BootstrapMinecraft
class AECraftingPatternTest {
    private static final ResourceLocation TEST_RECIPE_ID = AppEng.makeId("test_recipe");

    /**
     * Remainders only depend on the item in a slot for recipes that don't override how remainders are computed, which
     * allows caching them.
     */
    @Test
    void testRemaindersAreCachedForDefaultRemainderLogic() {
        var recipe = spy(createMilkRecipe());
        // The spy must not be a subclass, since the recipe class decides whether remainders are cached
        assertSame(ShapelessRecipe.class, recipe.getClass());
        var pattern = decodeMilkPattern(recipe);
        clearInvocations(recipe);

        var milkInput = getInput(pattern, Items.MILK_BUCKET);
        var wheatInput = getInput(pattern, Items.WHEAT);
        for (int i = 0; i < 3; i++) {
            assertEquals(AEItemKey.of(Items.BUCKET), milkInput.getRemainingKey(AEItemKey.of(Items.MILK_BUCKET)));
            assertNull(wheatInput.getRemainingKey(AEItemKey.of(Items.WHEAT)));
        }

        // Once for each input
        verify(recipe, times(2)).getRemainingItems(any());
    }

    /**
     * The remainder of items with NBT can depend on the NBT.
     */
    @Test
    void testRemaindersOfItemsWithNbtAreNotCached() {
        assertRemainderOfMilkIsNotCached(createNamedMilk());
    }

    /**
     * The same goes for the data of Forge capabilities, which is not part of the NBT tag.
     */
    @Test
    void testRemaindersOfItemsWithCapabilityDataAreNotCached() {
        var caps = new CompoundTag();
        caps.putInt("energy", 1);
        var tag = AEItemKey.of(Items.MILK_BUCKET).toTag();
        tag.put("caps", caps);

        assertRemainderOfMilkIsNotCached(AEItemKey.fromTag(tag));
    }

    private static void assertRemainderOfMilkIsNotCached(AEItemKey milk) {
        var recipe = spy(createMilkRecipe());
        var pattern = decodeMilkPattern(recipe);
        clearInvocations(recipe);

        var milkInput = getInput(pattern, Items.MILK_BUCKET);
        for (int i = 0; i < 3; i++) {
            assertEquals(AEItemKey.of(Items.BUCKET), milkInput.getRemainingKey(milk));
        }

        verify(recipe, times(3)).getRemainingItems(any());
    }

    /**
     * Recipes that compute remainders themselves may return different remainders every time.
     */
    @Test
    void testRemaindersAreNotCachedForCustomRemainderLogic() {
        var remainders = new ArrayDeque<Item>();
        var recipe = new ShapelessRecipe(TEST_RECIPE_ID, "", CraftingBookCategory.MISC, new ItemStack(Items.CAKE),
                createMilkRecipeIngredients()) {
            @Override
            public NonNullList<ItemStack> getRemainingItems(CraftingContainer container) {
                var result = NonNullList.withSize(container.getContainerSize(), ItemStack.EMPTY);
                result.set(0, new ItemStack(remainders.removeFirst()));
                return result;
            }
        };
        var pattern = decodeMilkPattern(recipe);
        remainders.addAll(List.of(Items.BOWL, Items.STICK, Items.GLASS_BOTTLE));

        var milkInput = getInput(pattern, Items.MILK_BUCKET);
        var milk = AEItemKey.of(Items.MILK_BUCKET);
        assertEquals(AEItemKey.of(Items.BOWL), milkInput.getRemainingKey(milk));
        assertEquals(AEItemKey.of(Items.STICK), milkInput.getRemainingKey(milk));
        assertEquals(AEItemKey.of(Items.GLASS_BOTTLE), milkInput.getRemainingKey(milk));
    }

    /**
     * Without substitutions, an input only accepts exactly the item it was encoded with.
     */
    @Test
    void testValidTemplatesWithoutSubstitutions() {
        var pattern = decodeMilkPattern(createMilkRecipe(), false);
        var milkInput = getInput(pattern, Items.MILK_BUCKET);
        assertTrue(assertInstanceOf(AEPatternInput.class, milkInput).acceptsOnlyPrimaryInput());
        var level = mock(Level.class);
        var milk = AEItemKey.of(Items.MILK_BUCKET);

        var inventory = new ListCraftingInventory(what -> {
        });
        inventory.insert(createNamedMilk(), 5, Actionable.MODULATE);
        inventory.insert(AEItemKey.of(Items.WHEAT), 5, Actionable.MODULATE);
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, milkInput, level)).isEmpty();

        inventory.insert(milk, 3, Actionable.MODULATE);
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, milkInput, level))
                .containsExactly(new InputTemplate(milk, 1));
    }

    /**
     * With substitutions, an input accepts other items that the recipe accepts as well.
     */
    @Test
    void testValidTemplatesWithSubstitutions() {
        var pattern = decodeMilkPattern(createMilkRecipe(), true);
        var milkInput = getInput(pattern, Items.MILK_BUCKET);
        assertFalse(assertInstanceOf(AEPatternInput.class, milkInput).acceptsOnlyPrimaryInput());
        var level = mock(Level.class);
        var milk = AEItemKey.of(Items.MILK_BUCKET);
        var namedMilk = createNamedMilk();

        var inventory = new ListCraftingInventory(what -> {
        });
        inventory.insert(namedMilk, 5, Actionable.MODULATE);
        inventory.insert(AEItemKey.of(Items.WHEAT), 5, Actionable.MODULATE);
        // The encoded item is also one of the items the recipe accepts, so the same template can be returned twice
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, milkInput, level))
                .containsOnly(new InputTemplate(namedMilk, 1));

        inventory.insert(milk, 3, Actionable.MODULATE);
        assertThat(CraftingCpuHelper.getValidItemTemplates(inventory, milkInput, level))
                .containsOnly(new InputTemplate(milk, 1), new InputTemplate(namedMilk, 1));
    }

    private static ShapelessRecipe createMilkRecipe() {
        return new ShapelessRecipe(TEST_RECIPE_ID, "", CraftingBookCategory.MISC, new ItemStack(Items.CAKE),
                createMilkRecipeIngredients());
    }

    private static NonNullList<Ingredient> createMilkRecipeIngredients() {
        return NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.MILK_BUCKET), Ingredient.of(Items.WHEAT));
    }

    private static AEItemKey createNamedMilk() {
        return AEItemKey.of(new ItemStack(Items.MILK_BUCKET).setHoverName(Component.literal("Named milk")));
    }

    private static AECraftingPattern decodeMilkPattern(CraftingRecipe recipe) {
        return decodeMilkPattern(recipe, false);
    }

    private static AECraftingPattern decodeMilkPattern(CraftingRecipe recipe, boolean substitutions) {
        var level = mock(Level.class);
        var recipeManager = mock(RecipeManager.class);
        when(level.getRecipeManager()).thenReturn(recipeManager);
        when(recipeManager.byType(RecipeType.CRAFTING)).thenReturn(Map.of(TEST_RECIPE_ID, recipe));

        var ingredients = new ItemStack[AECraftingPattern.CRAFTING_GRID_SLOTS];
        Arrays.fill(ingredients, ItemStack.EMPTY);
        ingredients[0] = new ItemStack(Items.MILK_BUCKET);
        ingredients[1] = new ItemStack(Items.WHEAT);
        var encoded = PatternDetailsHelper.encodeCraftingPattern(recipe, ingredients, new ItemStack(Items.CAKE),
                substitutions, false, PatternInfo.EMPTY);

        // Decoding looks up the fluids contained in items, which needs capabilities that only work in a launched game
        try (var ignored = mockStatic(ContainerItemStrategies.class)) {
            return assertInstanceOf(AECraftingPattern.class,
                    PatternDetailsHelper.decodePattern(AEItemKey.of(encoded), level));
        }
    }

    private static IPatternDetails.IInput getInput(AECraftingPattern pattern, Item item) {
        for (var input : pattern.getInputs()) {
            if (input.getPossibleInputs()[0].what().equals(AEItemKey.of(item))) {
                return input;
            }
        }
        throw new AssertionError("Pattern has no input for " + item);
    }
}

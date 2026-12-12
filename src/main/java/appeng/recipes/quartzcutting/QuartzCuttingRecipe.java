package appeng.recipes.quartzcutting;

import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.server.ServerLifecycleHooks;

import appeng.core.AppEng;
import appeng.datagen.providers.tags.ConventionTags;

public class QuartzCuttingRecipe extends ShapelessRecipe {
    public static final ResourceLocation TYPE_ID = AppEng.makeId("quartz_cutting");

    public QuartzCuttingRecipe(ResourceLocation id, String group, CraftingBookCategory category, ItemStack result,
            NonNullList<Ingredient> ingredients) {
        super(id, group, category, result, ingredients);
    }

    static QuartzCuttingRecipe of(ShapelessRecipe recipe) {
        return new QuartzCuttingRecipe(recipe.getId(), recipe.getGroup(), recipe.category(),
                recipe.getResultItem(RegistryAccess.EMPTY), recipe.getIngredients());
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return QuartzCuttingRecipeSerializer.INSTANCE;
    }

    @Override
    public NonNullList<ItemStack> getRemainingItems(CraftingContainer container) {
        var remainingItems = NonNullList.withSize(container.getContainerSize(), ItemStack.EMPTY);

        var damagedKnife = false;
        for (int i = 0; i < remainingItems.size(); i++) {
            var item = container.getItem(i);

            if (!damagedKnife && item.is(ConventionTags.QUARTZ_KNIFE)) {
                damagedKnife = true;
                remainingItems.set(i, damageKnife(item));
            } else if (item.hasCraftingRemainingItem()) {
                remainingItems.set(i, item.getCraftingRemainingItem());
            }
        }

        return remainingItems;
    }

    private static ItemStack damageKnife(ItemStack knife) {
        var result = knife.copy();

        RandomSource random;
        ServerPlayer player = null;
        if (ForgeHooks.getCraftingPlayer() instanceof ServerPlayer serverPlayer) {
            player = serverPlayer;
            random = serverPlayer.getRandom();
        } else {
            var server = ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return result;
            }
            random = server.overworld().getRandom();
        }

        return result.hurt(1, random, player) ? ItemStack.EMPTY : result;
    }
}

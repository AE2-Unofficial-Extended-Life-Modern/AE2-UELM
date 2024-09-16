package appeng.recipes.quartzcutting;

import com.google.gson.JsonObject;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeSerializer;

public class QuartzCuttingRecipeSerializer implements RecipeSerializer<QuartzCuttingRecipe> {

    public static final QuartzCuttingRecipeSerializer INSTANCE = new QuartzCuttingRecipeSerializer();

    private QuartzCuttingRecipeSerializer() {
    }

    @Override
    public QuartzCuttingRecipe fromJson(ResourceLocation recipeId, JsonObject json) {
        return QuartzCuttingRecipe.of(RecipeSerializer.SHAPELESS_RECIPE.fromJson(recipeId, json));
    }

    @Override
    public QuartzCuttingRecipe fromNetwork(ResourceLocation recipeId, FriendlyByteBuf buffer) {
        return QuartzCuttingRecipe.of(RecipeSerializer.SHAPELESS_RECIPE.fromNetwork(recipeId, buffer));
    }

    @Override
    public void toNetwork(FriendlyByteBuf buffer, QuartzCuttingRecipe recipe) {
        RecipeSerializer.SHAPELESS_RECIPE.toNetwork(buffer, recipe);
    }
}

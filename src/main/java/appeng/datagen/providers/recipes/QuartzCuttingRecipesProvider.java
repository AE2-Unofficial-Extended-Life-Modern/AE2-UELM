package appeng.datagen.providers.recipes;

import java.util.List;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.jetbrains.annotations.Nullable;

import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.FinishedRecipe;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;

import appeng.api.ids.AETags;
import appeng.core.AppEng;
import appeng.core.definitions.AEParts;
import appeng.datagen.providers.tags.ConventionTags;
import appeng.recipes.quartzcutting.QuartzCuttingRecipeSerializer;

public class QuartzCuttingRecipesProvider extends AE2RecipeProvider {
    public QuartzCuttingRecipesProvider(PackOutput output) {
        super(output);
    }

    @Override
    public void buildRecipes(Consumer<FinishedRecipe> consumer) {
        consumer.accept(new Result(
                AppEng.makeId("network/parts/cable_anchor"),
                AEParts.CABLE_ANCHOR.stack(4),
                List.of(Ingredient.of(ConventionTags.QUARTZ_KNIFE), Ingredient.of(AETags.METAL_INGOTS))));
    }

    @Override
    public String getName() {
        return "AE2 Quartz Cutting Recipes";
    }

    record Result(ResourceLocation id, ItemStack result, List<Ingredient> ingredients) implements FinishedRecipe {
        @Override
        public void serializeRecipeData(JsonObject json) {
            var ingredientsJson = new JsonArray();
            for (var ingredient : ingredients) {
                ingredientsJson.add(ingredient.toJson());
            }
            json.add("ingredients", ingredientsJson);

            json.add("result", toJson(result));
        }

        @Override
        public ResourceLocation getId() {
            return id;
        }

        @Override
        public RecipeSerializer<?> getType() {
            return QuartzCuttingRecipeSerializer.INSTANCE;
        }

        @Nullable
        @Override
        public JsonObject serializeAdvancement() {
            return null;
        }

        @Nullable
        @Override
        public ResourceLocation getAdvancementId() {
            return null;
        }
    }
}

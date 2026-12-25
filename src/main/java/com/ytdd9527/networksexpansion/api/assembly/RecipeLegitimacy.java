package com.ytdd9527.networksexpansion.api.assembly;

import com.balugaq.netex.api.enums.CraftType;
import com.ytdd9527.networksexpansion.implementation.items.assembly.core.AssemblyCard;
import io.github.sefiraat.networks.utils.StackUtils;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import org.bukkit.Bukkit;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
public final class RecipeLegitimacy {

    private RecipeLegitimacy() {
    }

    public static boolean isValid(@NotNull List<ItemStack> inputs, @NotNull ItemStack output) {
        if (inputs.isEmpty() || output.getType().isAir() || output.getAmount() <= 0) {
            return false;
        }
        List<ItemStack> merged = AssemblyCard.mergeInputs(inputs);
        ItemStack outOne = output.clone();
        outOne.setAmount(1);

        return matchesVanillaRecipe(merged, output, outOne)
                || matchesCraftTypeRecipe(merged, output, outOne)
                || matchesSlimefunRecipe(merged, output, outOne);
    }

    private static boolean matchesCraftTypeRecipe(
            @NotNull List<ItemStack> merged, @NotNull ItemStack output, @NotNull ItemStack outOne) {
        for (Map.Entry<CraftType, Set<Map.Entry<ItemStack[], ItemStack>>> craftEntry : CraftType.map().entrySet()) {
            for (Map.Entry<ItemStack[], ItemStack> recipe : craftEntry.getValue()) {
                ItemStack result = recipe.getValue();
                if (result == null || result.getType().isAir() || result.getAmount() != output.getAmount()) {
                    continue;
                }
                ItemStack resultOne = result.clone();
                resultOne.setAmount(1);
                if (!StackUtils.itemsMatch(outOne, resultOne)) {
                    continue;
                }
                List<ItemStack> need = new ArrayList<>();
                for (ItemStack cell : recipe.getKey()) {
                    if (cell != null && !cell.getType().isAir()) {
                        need.add(cell);
                    }
                }
                if (need.isEmpty()) {
                    continue;
                }
                if (sameConsumption(merged, need)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesVanillaRecipe(
            @NotNull List<ItemStack> merged, @NotNull ItemStack output, @NotNull ItemStack outOne) {
        for (Recipe recipe : Bukkit.getRecipesFor(output)) {
            if (recipe instanceof ShapedRecipe shaped) {
                List<RecipeChoice> choices = new ArrayList<>();
                Map<Character, ItemStack> ingredientMap = shaped.getIngredientMap();
                Map<Character, RecipeChoice> choiceMap = shaped.getChoiceMap();
                for (String row : shaped.getShape()) {
                    if (row == null) {
                        continue;
                    }
                    for (int col = 0; col < row.length(); col++) {
                        char c = row.charAt(col);
                        RecipeChoice choice = choiceMap.get(c);
                        if (choice == null) {
                            continue;
                        }
                        ItemStack ingredient = ingredientMap.get(c);
                        int amount = ingredient == null ? 1 : Math.max(1, ingredient.getAmount());
                        for (int n = 0; n < amount; n++) {
                            choices.add(choice);
                        }
                    }
                }
                if (matchesCraftingOutput(shaped.getResult(), output) && matchChoices(merged, choices)) {
                    return true;
                }
            } else if (recipe instanceof ShapelessRecipe shapeless) {
                if (matchesCraftingOutput(shapeless.getResult(), output)
                        && matchChoices(merged, shapeless.getChoiceList())) {
                    return true;
                }
            } else if (recipe instanceof FurnaceRecipe furnace) {
                if (matchesSmelting(furnace.getInputChoice(), furnace.getResult(), merged, output)) {
                    return true;
                }
            } else if (recipe instanceof CampfireRecipe campfire) {
                if (matchesSmelting(campfire.getInputChoice(), campfire.getResult(), merged, output)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesSlimefunRecipe(
            @NotNull List<ItemStack> merged, @NotNull ItemStack output, @NotNull ItemStack outOne) {
        for (SlimefunItem item : Slimefun.getRegistry().getAllSlimefunItems()) {
            ItemStack[] grid = item.getRecipe();
            if (grid == null || item.getRecipeType() == RecipeType.NULL) {
                continue;
            }
            ItemStack result = item.getRecipeOutput();
            if (result == null || result.getType().isAir()) {
                continue;
            }
            List<ItemStack> need = new ArrayList<>();
            for (ItemStack cell : grid) {
                if (cell != null && !cell.getType().isAir()) {
                    need.add(cell);
                }
            }
            if (need.isEmpty()) {
                continue;
            }
            ItemStack resultOne = result.clone();
            resultOne.setAmount(1);
            if (!StackUtils.itemsMatch(outOne, resultOne) || result.getAmount() != output.getAmount()) {
                continue;
            }
            if (sameConsumption(merged, need)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesCraftingOutput(@Nullable ItemStack result, @NotNull ItemStack output) {
        if (result == null || result.getType().isAir() || result.getAmount() != output.getAmount()) {
            return false;
        }
        ItemStack resultOne = result.clone();
        resultOne.setAmount(1);
        ItemStack outOne = output.clone();
        outOne.setAmount(1);
        return StackUtils.itemsMatch(outOne, resultOne);
    }

    private static boolean matchesSmelting(
            @NotNull org.bukkit.inventory.RecipeChoice choice,
            @Nullable ItemStack result,
            @NotNull List<ItemStack> merged,
            @NotNull ItemStack output) {
        if (merged.size() != 1 || result == null || result.getType().isAir()) {
            return false;
        }
        ItemStack inputOne = merged.get(0).clone();
        inputOne.setAmount(1);
        if (!choice.test(inputOne)) {
            return false;
        }
        ItemStack resultOne = result.clone();
        resultOne.setAmount(1);
        ItemStack outOne = output.clone();
        outOne.setAmount(1);
        return StackUtils.itemsMatch(outOne, resultOne) && result.getAmount() == output.getAmount();
    }

    private static boolean sameConsumption(@NotNull List<ItemStack> card, @NotNull List<ItemStack> recipe) {
        List<ItemStack> need = AssemblyCard.mergeInputs(recipe);
        if (card.size() != need.size()) {
            return false;
        }
        boolean[] used = new boolean[need.size()];
        for (ItemStack cardItem : card) {
            ItemStack cardOne = cardItem.clone();
            cardOne.setAmount(1);
            boolean hit = false;
            for (int i = 0; i < need.size(); i++) {
                if (used[i]) {
                    continue;
                }
                ItemStack recipeItem = need.get(i);
                ItemStack recipeOne = recipeItem.clone();
                recipeOne.setAmount(1);
                if (StackUtils.itemsMatch(cardOne, recipeOne) && recipeItem.getAmount() == cardItem.getAmount()) {
                    used[i] = true;
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchChoices(@NotNull List<ItemStack> card, @NotNull List<RecipeChoice> choices) {
        List<ItemStack> units = new ArrayList<>();
        for (ItemStack item : card) {
            int amount = item.getAmount();
            if (amount <= 0) {
                return false;
            }
            for (int i = 0; i < amount; i++) {
                ItemStack one = item.clone();
                one.setAmount(1);
                units.add(one);
            }
            if (units.size() > choices.size()) {
                return false;
            }
        }
        if (units.size() != choices.size()) {
            return false;
        }
        return matchChoices(units, choices, new boolean[choices.size()], 0);
    }

    private static boolean matchChoices(
            @NotNull List<ItemStack> units, @NotNull List<RecipeChoice> choices, boolean[] used, int index) {
        if (index >= units.size()) {
            return true;
        }
        ItemStack unit = units.get(index);
        for (int i = 0; i < choices.size(); i++) {
            if (used[i] || !choices.get(i).test(unit)) {
                continue;
            }
            used[i] = true;
            if (matchChoices(units, choices, used, index + 1)) {
                return true;
            }
            used[i] = false;
        }
        return false;
    }
}

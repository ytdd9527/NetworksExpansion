package com.ytdd9527.networksexpansion.implementation.items.assembly.core;

import com.balugaq.netex.utils.Lang;
import com.ytdd9527.networksexpansion.api.assembly.RecipeLegitimacy;
import com.ytdd9527.networksexpansion.api.cell.CellnetText;
import com.ytdd9527.networksexpansion.core.items.SpecialSlimefunItem;
import com.ytdd9527.networksexpansion.utils.CRC32Utils;
import com.ytdd9527.networksexpansion.utils.SerializeUtils;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.utils.Keys;
import io.github.thebusybiscuit.slimefun4.api.items.ItemGroup;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItemStack;
import io.github.thebusybiscuit.slimefun4.api.recipes.RecipeType;
import io.github.thebusybiscuit.slimefun4.core.attributes.NotPlaceable;
import io.github.thebusybiscuit.slimefun4.libraries.dough.data.persistent.PersistentDataAPI;
import net.guizhanss.minecraft.guizhanlib.gugu.minecraft.helpers.inventory.ItemStackHelper;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AssemblyCard extends SpecialSlimefunItem implements NotPlaceable {

    public static final NamespacedKey ASSEMBLY_CARD_GRID =
            new NamespacedKey(Networks.getInstance(), "ASSEMBLY_CARD_GRID");

    public static final int MAX_ENTRIES = 18;
    public static final int MAX_TOTAL_AMOUNT = MAX_ENTRIES * 64;
    private static final int GRID_SLOTS = 9;
    private static final String GRID_FIELD_PREFIX = "g";
    private static final String ENTRY_SEPARATOR = "\u0001";
    private static final String FIELD_SEPARATOR = "\u0002";

    public AssemblyCard(
            @NotNull ItemGroup itemGroup,
            @NotNull SlimefunItemStack item,
            @NotNull RecipeType recipeType,
            ItemStack @NotNull [] recipe) {
        super(itemGroup, item, recipeType, recipe);
    }

    @Override
    public void preRegister() {
    }

    public static boolean isCard(@Nullable ItemStack itemStack) {
        return itemStack != null
                && itemStack.getType() == Material.PAPER
                && SlimefunItem.getByItem(itemStack) instanceof AssemblyCard;
    }

    public record RecipeEntry(
            @NotNull List<ItemStack> ingredients,
            @NotNull ItemStack output,
            @NotNull ItemStack @NotNull [] grid) {
    }

    @Nullable
    public static RecipeEntry readCard(@NotNull ItemStack card) {
        if (!card.hasItemMeta()) {
            return null;
        }
        var meta = card.getItemMeta();
        if (meta == null) {
            return null;
        }
        ItemStack output = null;
        String outputB64 = PersistentDataAPI.getString(meta, Keys.ASSEMBLY_CARD_OUTPUT);
        if (outputB64 != null && !outputB64.isEmpty()) {
            output = SerializeUtils.string2Object(outputB64);
        }
        if (output == null) {
            return null;
        }
        byte[] raw = PersistentDataAPI.getByteArray(meta, Keys.ASSEMBLY_CARD_INGREDIENTS);
        List<ItemStack> ingredients = decodeIngredients(raw);
        if (ingredients.isEmpty()) {
            return null;
        }
        byte[] gridRaw = PersistentDataAPI.getByteArray(meta, ASSEMBLY_CARD_GRID);
        if (gridRaw == null || gridRaw.length == 0) {
            return null;
        }
        ItemStack[] grid = decodeGrid(gridRaw);
        if (grid == null) {
            return null;
        }
        // 哈希基于存储的原始字符串重算：serializeAsBytes 往返不稳定，
        // 若用解码后的物品重算指纹会与写入时不一致，导致卡片被判无效
        String recordedHash = PersistentDataAPI.getString(meta, Keys.ASSEMBLY_CARD_HASH);
        if (recordedHash == null || !recordedHash.equals(fingerprintFromStored(outputB64, raw, gridRaw))) {
            return null;
        }
        return new RecipeEntry(ingredients, output, grid);
    }

    public static boolean writeCard(
            @NotNull ItemStack card,
            @NotNull List<ItemStack> mergedInputs,
            @NotNull ItemStack output,
            @NotNull ItemStack @NotNull [] grid) {
        if (!RecipeLegitimacy.isValid(mergedInputs, output)) {
            return false;
        }
        var meta = card.getItemMeta();
        if (meta == null) {
            return false;
        }
        ItemStack[] cleanGrid = sanitizeGrid(grid);
        if (cleanGrid == null) {
            return false;
        }
        // 序列化只做一次，哈希与存储共用同一份字符串：
        // serializeAsBytes 往返不稳定，重复序列化会让哈希与存储内容脱钩
        String outputB64 = SerializeUtils.object2String(output);
        List<String> ingredientParts = new ArrayList<>(mergedInputs.size());
        for (ItemStack ingredient : mergedInputs) {
            ingredientParts.add(SerializeUtils.object2String(ingredient) + FIELD_SEPARATOR + ingredient.getAmount());
        }
        List<String> gridParts = new ArrayList<>(GRID_SLOTS);
        for (ItemStack slot : cleanGrid) {
            gridParts.add(slot == null || slot.getType().isAir() ? "" : SerializeUtils.object2String(slot));
        }

        PersistentDataAPI.setString(meta, Keys.ASSEMBLY_CARD_OUTPUT, outputB64);
        PersistentDataAPI.setByteArray(
                meta, Keys.ASSEMBLY_CARD_INGREDIENTS,
                String.join(ENTRY_SEPARATOR, ingredientParts).getBytes(StandardCharsets.UTF_8));
        PersistentDataAPI.setByteArray(
                meta, ASSEMBLY_CARD_GRID,
                String.join(ENTRY_SEPARATOR, gridParts).getBytes(StandardCharsets.UTF_8));
        PersistentDataAPI.setString(meta, Keys.ASSEMBLY_CARD_HASH, fingerprintFromParts(outputB64, ingredientParts, gridParts));

        List<String> lore = buildLore(mergedInputs, output);
        meta.setLore(lore);
        card.setItemMeta(meta);
        return true;
    }

    @NotNull
    private static List<String> buildLore(@NotNull List<ItemStack> ingredients, @NotNull ItemStack output) {
        List<String> lore = new ArrayList<>();
        lore.add(Lang.getString(CellnetText.ASSEMBLYCARD_LORE_OUTPUT));
        lore.add(Lang.getString(CellnetText.ASSEMBLYCARD_LORE_ENTRY,
                output.getAmount(),
                ItemStackHelper.getDisplayName(output)));
        lore.add(Lang.getString(CellnetText.ASSEMBLYCARD_LORE_INPUTS));
        for (ItemStack ingredient : ingredients) {
            lore.add(Lang.getString(CellnetText.ASSEMBLYCARD_LORE_ENTRY,
                    ingredient.getAmount(),
                    ItemStackHelper.getDisplayName(ingredient)));
        }
        return lore;
    }

    @Nullable
    private static ItemStack @Nullable [] sanitizeGrid(@Nullable ItemStack @Nullable [] grid) {
        if (grid == null || grid.length != GRID_SLOTS) {
            return null;
        }
        ItemStack[] clean = new ItemStack[GRID_SLOTS];
        boolean any = false;
        for (int i = 0; i < GRID_SLOTS; i++) {
            ItemStack slot = grid[i];
            if (slot == null || slot.getType().isAir()) {
                continue;
            }
            clean[i] = ItemStackUtil.getCleanItem(slot);
            any = true;
        }
        return any ? clean : null;
    }

    @NotNull
    public static List<ItemStack> mergeInputs(@NotNull List<ItemStack> inputs) {
        Map<ItemStack, ItemStack> merged = new LinkedHashMap<>();
        for (ItemStack input : inputs) {
            if (input == null || input.getType().isAir()) {
                continue;
            }
            ItemStack probe = input.clone();
            probe.setAmount(1);
            ItemStack existing = merged.get(probe);
            if (existing == null) {
                merged.put(probe, input.clone());
            } else {
                existing.setAmount(existing.getAmount() + input.getAmount());
            }
        }
        return new ArrayList<>(merged.values());
    }

    @NotNull
    private static List<ItemStack> decodeIngredients(@Nullable byte[] raw) {
        if (raw == null || raw.length == 0) {
            return List.of();
        }
        String encoded = new String(raw, StandardCharsets.UTF_8);
        List<ItemStack> result = new ArrayList<>();
        for (String part : encoded.split(ENTRY_SEPARATOR, -1)) {
            if (result.size() >= MAX_ENTRIES) {
                return List.of();
            }
            if (part.isEmpty()) {
                continue;
            }
            String[] fields = part.split(FIELD_SEPARATOR, -1);
            if (fields.length != 2) {
                return List.of();
            }
            ItemStack decoded = SerializeUtils.string2Object(fields[0]);
            if (decoded == null) {
                return List.of();
            }
            try {
                long amount = Long.parseLong(fields[1]);
                if (amount <= 0 || amount > MAX_TOTAL_AMOUNT) {
                    return List.of();
                }
                decoded.setAmount((int) Math.min(amount, Integer.MAX_VALUE));
                result.add(decoded);
            } catch (NumberFormatException e) {
                return List.of();
            }
        }
        return result;
    }

    /** 哈希直接基于存储字符串计算，写入与读取两侧完全同源，规避物品序列化往返后的字节漂移。 */
    @NotNull
    private static String fingerprintFromParts(
            @NotNull String outputB64,
            @NotNull List<String> ingredientParts,
            @NotNull List<String> gridParts) {
        List<String> parts = new ArrayList<>(ingredientParts);
        Collections.sort(parts);
        StringBuilder builder = new StringBuilder(outputB64);
        for (String part : parts) {
            builder.append(ENTRY_SEPARATOR).append(part);
        }
        for (int i = 0; i < gridParts.size() && i < GRID_SLOTS; i++) {
            builder.append(ENTRY_SEPARATOR)
                    .append(GRID_FIELD_PREFIX).append(i).append(FIELD_SEPARATOR)
                    .append(gridParts.get(i));
        }
        return Integer.toHexString(CRC32Utils.compute(builder.toString()));
    }

    @NotNull
    private static String fingerprintFromStored(
            @NotNull String outputB64,
            @NotNull byte[] ingredientsRaw,
            @NotNull byte[] gridRaw) {
        List<String> ingredientParts = new ArrayList<>();
        for (String part : new String(ingredientsRaw, StandardCharsets.UTF_8).split(ENTRY_SEPARATOR, -1)) {
            if (!part.isEmpty()) {
                ingredientParts.add(part);
            }
        }
        List<String> gridParts = List.of(new String(gridRaw, StandardCharsets.UTF_8).split(ENTRY_SEPARATOR, -1));
        return fingerprintFromParts(outputB64, ingredientParts, gridParts);
    }

    @Nullable
    private static ItemStack @Nullable [] decodeGrid(@Nullable byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        String[] parts = new String(raw, StandardCharsets.UTF_8).split(ENTRY_SEPARATOR, -1);
        if (parts.length != GRID_SLOTS) {
            return null;
        }
        ItemStack[] grid = new ItemStack[GRID_SLOTS];
        for (int i = 0; i < GRID_SLOTS; i++) {
            if (parts[i].isEmpty()) {
                continue;
            }
            ItemStack decoded = SerializeUtils.string2Object(parts[i]);
            if (decoded == null) {
                return null;
            }
            grid[i] = decoded;
        }
        return grid;
    }
}
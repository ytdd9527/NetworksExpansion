package com.ytdd9527.networksexpansion.api.cell;

import com.ytdd9527.networksexpansion.api.storage.CellStorageDatabase;
import com.ytdd9527.networksexpansion.utils.ItemHashMap;
import com.ytdd9527.networksexpansion.utils.ItemKey;
import com.ytdd9527.networksexpansion.utils.itemstacks.ItemStackUtil;
import io.github.sefiraat.networks.Networks;
import io.github.sefiraat.networks.utils.StackUtils;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CellLedger {

    private static volatile long cachedMaxUnitCount = 0L;

    private static final Map<UUID, CellLedger> activeCellCaches = new ConcurrentHashMap<>();

    @Getter
    private final UUID uuid;
    @Getter
    private final long perTypeLimit;
    private final ItemHashMap<Long> storage = new ItemHashMap<>();
    private final List<ItemStack> filterList = new ArrayList<>();

    public static final int FILTER_OFF = 0;
    public static final int FILTER_WHITELIST = 1;
    public static final int FILTER_BLACKLIST = 2;

    private Map<ItemStack, Long> allItemsView = null;

    private long totalStored;
    @Getter
    @Setter
    private volatile long currentPerTypeLimit;
    private int filterMode = FILTER_OFF;
    private volatile String customName;

    private final Set<ItemKey> reservedUnits = ConcurrentHashMap.newKeySet();

    private final Set<ItemKey> voidExcessUnits = ConcurrentHashMap.newKeySet();

    @Setter
    private volatile boolean unlimited;

    @Getter
    @Setter
    private volatile boolean voidCell;

    public CellLedger(@NotNull UUID uuid, long perTypeLimit, long currentPerTypeLimit) {
        this.uuid = uuid;
        this.perTypeLimit = perTypeLimit;
        this.currentPerTypeLimit = currentPerTypeLimit;
        this.totalStored = 0;
    }

    @NotNull
    public static CellLedger getOrCreate(@NotNull UUID uuid, long perTypeLimit, long currentPerTypeLimit) {
        return activeCellCaches.computeIfAbsent(uuid, k -> new CellLedger(uuid, perTypeLimit, currentPerTypeLimit));
    }

    @NotNull
    public static Map<UUID, CellLedger> getActiveCaches() {
        return activeCellCaches;
    }

    public static long getMaxUnitCount() {
        long cached = cachedMaxUnitCount;
        if (cached <= 0) {
            cached = Math.max(1L, Math.min(64L, Networks.getConfigManager().getCellnetMaxItemTypes()));
            cachedMaxUnitCount = cached;
        }
        return cached;
    }

    public long getMaxUnits() {
        if (unlimited) {
            return Long.MAX_VALUE;
        }
        return Math.min(perTypeLimit, getMaxUnitCount());
    }

    public static boolean isUnlimitedPerType(long perTypeLimit) {
        return CellTransferLogic.isUnlimited(perTypeLimit);
    }

    public synchronized long getStored() {
        return totalStored;
    }

    @Nullable
    public synchronized ItemStack takeItem(@NotNull ItemStack itemStack, long amount) {
        return takeItem(new ItemKey(itemStack), amount);
    }

    @NotNull
    public synchronized List<CellEntry> getStoredItems() {
        List<CellEntry> result = new ArrayList<>(storage.size());
        for (Map.Entry<ItemKey, Long> entry : storage.keyEntrySet()) {
            if (entry.getValue() <= 0 && !reservedUnits.contains(entry.getKey())) {
                continue;
            }
            result.add(new CellEntry(entry.getKey().getItemStack(), entry.getValue()));
        }
        return result;
    }

    /** 实际占用的种类数（含保留的空单元），作为转运判满依据，避免依赖只增不减的计数器 */
    public synchronized int typeCount() {
        return storage.size();
    }

    @NotNull
    public synchronized Map<ItemStack, Long> getAllItems() {
        if (allItemsView == null) {
            Map<ItemStack, Long> result = new HashMap<>();
            for (Map.Entry<ItemKey, Long> entry : storage.keyEntrySet()) {
                result.put(entry.getKey().getItemStack(), entry.getValue());
            }
            allItemsView = result;
        }
        return new HashMap<>(allItemsView);
    }

    private void invalidateItemsView() {
        allItemsView = null;
    }

    public synchronized void accumulateInto(@NotNull ItemHashMap<Long> target, @Nullable Map<ItemKey, List<UUID>> index) {
        for (Map.Entry<ItemKey, Long> entry : storage.keyEntrySet()) {
            if (entry.getValue() <= 0 && !reservedUnits.contains(entry.getKey())) {
                continue;
            }
            ItemKey key = entry.getKey();
            Long existing = target.getKey(key);
            target.putKey(key, (existing != null ? existing : 0L) + entry.getValue());
            if (index != null) {
                index.computeIfAbsent(key, k -> new ArrayList<>()).add(uuid);
            }
        }
    }

    public synchronized void loadItemSilently(@NotNull ItemStack sample, long amount) {
        if (amount <= 0 || sample.getType().isAir()) {
            return;
        }
        ItemKey key = new ItemKey(sample);
        long existing = storage.getOrDefault(key, 0L);
        storage.putKey(key, existing + amount);
        totalStored += amount;
        invalidateItemsView();
    }

    public synchronized void loadMetaSilently(int filterMode, @NotNull List<ItemStack> filterItems) {
        this.filterMode = normalizeFilterMode(filterMode);
        this.filterList.clear();
        for (ItemStack item : filterItems) {
            ItemStack normalized = item.clone();
            normalized.setAmount(1);
            this.filterList.add(normalized);
        }
    }

    public static int normalizeFilterMode(int filterMode) {
        if (filterMode == FILTER_WHITELIST || filterMode == FILTER_BLACKLIST) {
            return filterMode;
        }
        return FILTER_OFF;
    }

    public synchronized int getFilterMode() {
        return filterMode;
    }

    public synchronized boolean isWhitelistEnabled() {
        return filterMode == FILTER_WHITELIST;
    }

    public synchronized boolean isBlacklistEnabled() {
        return filterMode == FILTER_BLACKLIST;
    }

    public synchronized void updateFilter(int filterMode, @NotNull List<ItemStack> items) {
        this.filterMode = normalizeFilterMode(filterMode);
        filterList.clear();
        for (ItemStack item : items) {
            ItemStack normalized = item.clone();
            normalized.setAmount(1);
            filterList.add(normalized);
        }
        saveFilter();
    }

    public synchronized void updateWhitelist(boolean whitelistEnabled, @NotNull List<ItemStack> items) {
        updateFilter(whitelistEnabled ? FILTER_WHITELIST : FILTER_OFF, items);
    }

    public synchronized long getFilterListLimit() {
        if (filterMode == FILTER_BLACKLIST) {
            return getMaxUnits();
        }
        return getCurrentPerTypeLimit();
    }

    @NotNull
    public synchronized List<ItemStack> getFilterList() {
        return getWhitelist();
    }

    @NotNull
    public synchronized List<ItemStack> getWhitelist() {
        List<ItemStack> result = new ArrayList<>(filterList.size());
        for (ItemStack item : filterList) {
            result.add(item.clone());
        }
        return result;
    }

    @Nullable
    public String getCustomName() {
        return customName;
    }

    public void setCustomName(@Nullable String customName) {
        this.customName = customName;
    }

    private void markItemDirty(@NotNull ItemKey key, long finalAmount) {
        CellStorageDatabase db = Networks.getCellStorageDatabase();
        if (db != null) {
            db.getStorageController().markDirty(uuid, key, finalAmount);
        }
    }

    private void saveFilter() {
        CellStorageDatabase db = Networks.getCellStorageDatabase();
        if (db != null) {
            db.getStorageController().saveFilter(uuid, filterMode, getFilterList());
        }
    }

    public synchronized boolean matchesFilterList(@NotNull ItemStack sample) {
        return inFilterList(sample);
    }

    private boolean inFilterList(@NotNull ItemStack sample) {
        for (ItemStack template : filterList) {
            if (StackUtils.itemsMatch(template, sample)) {
                return true;
            }
        }
        return false;
    }

    /** 黑名单模式下，列表内且元件中原本没有的物品不得存入（已被保留单元锁定或已有库存的除外）。 */
    public synchronized boolean isFilterBlocked(@NotNull ItemKey key) {
        if (filterMode != FILTER_BLACKLIST || reservedUnits.contains(key) || !inFilterList(key.getItemStack())) {
            return false;
        }
        Long existing = storage.getKey(key);
        return existing == null || existing <= 0;
    }

    public synchronized boolean isFilterBlocked(@NotNull ItemStack sample) {
        return isFilterBlocked(new ItemKey(sample));
    }

    /** 该物品是否允许进入元件：已有库存的类型始终允许补充；新类型按列表模式判断。 */
    public synchronized boolean isFilterAllowed(@NotNull ItemKey key) {
        if (reservedUnits.contains(key) || filterMode == FILTER_OFF) {
            return true;
        }
        Long existing = storage.getKey(key);
        if (existing != null && existing > 0) {
            return true;
        }
        if (filterMode == FILTER_WHITELIST) {
            return inFilterList(key.getItemStack());
        }
        return !inFilterList(key.getItemStack());
    }

    public synchronized boolean isFilterAllowed(@NotNull ItemStack sample) {
        return isFilterAllowed(new ItemKey(sample));
    }

    public synchronized boolean canReceiveItem(@NotNull ItemKey key) {
        if (isFilterBlocked(key)) {
            return false;
        }
        Long existing = storage.getKey(key);
        if (existing != null && existing > 0) {
            if (voidExcessUnits.contains(key)) {
                return true;
            }
            return existing < perTypeLimit;
        }
        if (filterMode == FILTER_WHITELIST && !inFilterList(key.getItemStack())) {
            return false;
        }
        return storage.size() < Math.min(currentPerTypeLimit, getMaxUnits());
    }

    public synchronized long receiveCapacity(@NotNull ItemKey key) {
        if (isFilterBlocked(key)) {
            return 0L;
        }
        Long existing = storage.getKey(key);
        if (existing != null && existing > 0) {
            return Math.max(0L, perTypeLimit - existing);
        }

        // 未存储过的类型（或数量为 0 的保留条目）按 pushItemLong 的准入规则判断能否接收：
        // 1. 带 meta 的受限物品不会被接收
        // 2. 元件锁定（reserved）保留的类型，即使数量为 0 也可以继续存入
        // 3. 白名单启用时只接收白名单内物品；白名单关闭时可接收任意新类型
        // 4. 新类型还要求元件还有可用的类型槽位
        if (key.hasMeta()) {
            ItemStack sample = key.getItemStack();
            if (key.isOversized()
                || CellAcceptRules.isUsedCell(sample)
                || CellAcceptRules.isFilledContainer(sample)) {
                return 0L;
            }
        }
        long base = existing == null ? 0L : Math.max(0L, existing);
        if (reservedUnits.contains(key)) {
            return Math.max(0L, perTypeLimit - base);
        }
        if (filterMode == FILTER_WHITELIST && !inFilterList(key.getItemStack())) {
            return 0L;
        }
        if (storage.size() >= Math.min(currentPerTypeLimit, getMaxUnits())) {
            return 0L;
        }
        return Math.max(0L, perTypeLimit - base);
    }

    public synchronized int pushItem(@NotNull ItemKey key, int amount) {
        return (int) Math.min(pushItemLong(key, amount), Integer.MAX_VALUE);
    }

    public synchronized long pushItemLong(@NotNull ItemKey key, long amount) {
        if (isFilterBlocked(key)) {
            return 0L;
        }
        long existing = storage.getOrDefault(key, 0L);
        if (existing > 0) {
            if (voidExcessUnits.contains(key)) {
                topUp(key, existing, amount);
                return amount;
            }
            return topUp(key, existing, amount);
        }

        if (key.hasMeta()) {
            ItemStack sample = key.getItemStack();
            if (key.isOversized()
                || CellAcceptRules.isUsedCell(sample)
                || CellAcceptRules.isFilledContainer(sample)) {
                return 0;
            }
        }
        if (reservedUnits.contains(key)) {
            return topUp(key, existing, amount);
        }
        if (filterMode == FILTER_WHITELIST && !inFilterList(key.getItemStack())) {
            return 0;
        }
        if (storage.size() >= Math.min(currentPerTypeLimit, getMaxUnits())) {
            return 0;
        }

        return topUp(key, existing, amount);
    }

    private long topUp(@NotNull ItemKey key, long existing, long amount) {
        long toAdd = Math.min(amount, Math.max(0L, perTypeLimit - existing));
        if (toAdd <= 0) {
            return 0;
        }
        storage.putKey(key, existing + toAdd);
        totalStored += toAdd;
        markItemDirty(key, existing + toAdd);
        invalidateItemsView();
        return toAdd;
    }

    @Nullable
    public synchronized ItemStack takeItem(@NotNull ItemKey key, long amount) {
        long take = takeItemInternal(key, amount);
        if (take <= 0) {
            return null;
        }
        ItemStack result = key.getItemStack();
        result.setAmount((int) Math.min(take, Integer.MAX_VALUE));
        return result;
    }

    public synchronized long takeItemAmount(@NotNull ItemKey key, long amount) {
        return takeItemInternal(key, amount);
    }

    private long takeItemInternal(@NotNull ItemKey key, long amount) {
        Long existing = storage.getKey(key);
        if (existing == null || existing <= 0 || amount <= 0) {
            return 0L;
        }
        long take = Math.min(amount, existing);
        long remaining = existing - take;
        if (remaining > 0) {
            storage.putKey(key, remaining);
        } else if (reservedUnits.contains(key)) {
            storage.putKey(key, 0L);
        } else {
            storage.removeKey(key);
        }
        totalStored -= take;
        markItemDirty(key, remaining);
        invalidateItemsView();
        return take;
    }

    public synchronized boolean contains(@NotNull ItemKey key, long amount) {
        Long existing = storage.getKey(key);
        return existing != null && existing >= amount;
    }

    public synchronized long getAmount(@NotNull ItemKey key) {
        Long existing = storage.getKey(key);
        return existing == null ? 0 : existing;
    }

    public synchronized boolean isReserved(@NotNull ItemKey key) {
        return reservedUnits.contains(key);
    }

    public synchronized void setReserved(@NotNull ItemKey key, boolean reserved) {
        if (reserved) {
            if (CellAcceptRules.isNbtOversized(key.getItemStack())) {
                return;
            }
            reservedUnits.add(key);
            if (!storage.containsKey(key)) {
                storage.putKey(key, 0L);
            }
        } else {
            reservedUnits.remove(key);
            Long existing = storage.getKey(key);
            if (existing != null && existing <= 0) {
                storage.removeKey(key);
            }
        }
        invalidateItemsView();
    }

    public synchronized void restoreReserved(@NotNull ItemKey key) {
        reservedUnits.add(key);
        if (!storage.containsKey(key)) {
            storage.putKey(key, 0L);
        }
        invalidateItemsView();
    }

    @NotNull
    public synchronized List<ItemStack> getReservedTemplates() {
        List<ItemStack> result = new ArrayList<>(reservedUnits.size());
        for (ItemKey key : reservedUnits) {
            result.add(key.getItemStack());
        }
        return result;
    }

    public synchronized boolean isVoidExcessUnit(@NotNull ItemKey key) {
        return voidExcessUnits.contains(key);
    }

    public synchronized void setVoidExcessUnit(@NotNull ItemKey key, boolean voidExcess) {
        if (voidExcess) {
            if (CellAcceptRules.isNbtOversized(key.getItemStack())) {
                return;
            }
            voidExcessUnits.add(key);
        } else {
            voidExcessUnits.remove(key);
        }
    }

    public synchronized void restoreVoidExcessUnit(@NotNull ItemKey key) {
        voidExcessUnits.add(key);
    }

    public synchronized void migrateLegacyVoidExcess() {
        for (Map.Entry<ItemKey, Long> entry : storage.keyEntrySet()) {
            voidExcessUnits.add(entry.getKey());
        }
    }

    @NotNull
    public synchronized List<ItemStack> getVoidExcessTemplates() {
        List<ItemStack> result = new ArrayList<>(voidExcessUnits.size());
        for (ItemKey key : voidExcessUnits) {
            result.add(key.getItemStack());
        }
        return result;
    }

    public static class CellEntry {
        public final ItemStack sample;
        public final long amount;

        public CellEntry(@NotNull ItemStack sample, long amount) {
            this.sample = ItemStackUtil.getCleanItem(sample);
            this.amount = amount;
        }
    }
}

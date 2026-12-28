package com.wintercogs.beyonddimensions.api.menu.workbench;

import com.wintercogs.beyonddimensions.common.init.BDAttachments;
import com.wintercogs.beyonddimensions.util.BDSaveData;
import com.wintercogs.beyonddimensions.util.LegacyItemData;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.common.util.ValueIOSerializable;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 玩家留在工作台里的物品与工作台的偏好：所有存储界面共用这一份，保存在服务器的玩家数据里，死亡后保留。
 * 物品只在这里，不在客户端，也不在方块或终端物品上。
 * 有槽位的工作台把要保留的物品放在 {@link #items} 里；关闭界面时 {@link #keep()} 为 false 就按 {@link #returnToStorage()} 退回
 */
public final class PlayerWorkbenches implements ValueIOSerializable
{
    private static final String WORKBENCHES = "workbenches";
    private static final String DATA_VERSION = "data_version";

    private final Map<Identifier, NonNullList<ItemStack>> items = new LinkedHashMap<>();
    private boolean keep;
    private boolean returnToStorage;

    public static PlayerWorkbenches of(Player player)
    {
        return player.getData(BDAttachments.WORKBENCHES);
    }

    /**
     * 工作台 {@code workbench} 保留的物品，共 {@code size} 格；菜单打开期间可以直接当作它的容器内容
     */
    public NonNullList<ItemStack> items(Identifier workbench, int size)
    {
        NonNullList<ItemStack> list = items.get(workbench);
        if (list == null || list.size() < size)
        {
            NonNullList<ItemStack> resized = NonNullList.withSize(size, ItemStack.EMPTY);
            for (int i = 0; list != null && i < list.size(); i++)
                resized.set(i, list.get(i));
            items.put(workbench, resized);
            return resized;
        }
        // 工作台比存档里的小时只交出前面的格子，多出的物品仍留在存档里
        return list.size() == size ? list : new NonNullList<>(list.subList(0, size), ItemStack.EMPTY)
        {
        };
    }

    /**
     * 关闭界面时保留工作台里的物品
     */
    public boolean keep()
    {
        return keep;
    }

    /**
     * 工作台被清空时（关闭且不保留、换入配方）物品优先退回存储，否则优先退回背包
     */
    public boolean returnToStorage()
    {
        return returnToStorage;
    }

    public void setPreference(boolean returnToStorage, boolean keep)
    {
        this.returnToStorage = returnToStorage;
        this.keep = keep;
    }

    @Override
    public void serialize(@NotNull ValueOutput output)
    {
        ValueOutput workbenches = output.child(WORKBENCHES);
        for (var entry : items.entrySet())
        {
            if (entry.getValue().stream().allMatch(ItemStack::isEmpty))
                continue;
            var stacks = workbenches.list(entry.getKey().toString(), BDSaveData.STACK_OR_ERROR);
            entry.getValue().forEach(stacks::add);
        }
        output.putInt(DATA_VERSION, LegacyItemData.currentVersion());
        output.putBoolean("keep", keep);
        output.putBoolean("return_to_storage", returnToStorage);
    }

    @Override
    public void deserialize(@NotNull ValueInput input)
    {
        items.clear();
        ValueInput workbenches = input.childOrEmpty(WORKBENCHES);
        int version = input.getIntOr(DATA_VERSION, LegacyItemData.unrecordedVersion());
        for (String key : BDSaveData.compound(input, WORKBENCHES).keySet())
        {
            Identifier id = Identifier.tryParse(key);
            if (id != null)
                items.put(id, load(workbenches, key, version));
        }
        // 0.8.2 之前只有合成格，物品直接存在 items 里
        if (!items.containsKey(StorageWorkbenchTypes.CRAFTING))
        {
            NonNullList<ItemStack> grid = load(input, "items", version);
            if (!grid.isEmpty())
                items.put(StorageWorkbenchTypes.CRAFTING, grid);
        }
        keep = input.getBooleanOr("keep", false);
        returnToStorage = input.getBooleanOr("return_to_storage", false);
    }

    private static NonNullList<ItemStack> load(ValueInput input, String key, int version)
    {
        List<ItemStack> stacks = BDSaveData.stacks(input, key, version);
        NonNullList<ItemStack> out = NonNullList.withSize(stacks.size(), ItemStack.EMPTY);
        for (int i = 0; i < stacks.size(); i++)
            out.set(i, stacks.get(i));
        return out;
    }
}

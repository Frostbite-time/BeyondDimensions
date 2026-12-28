package com.wintercogs.beyonddimensions.api.dimensionnet;

import com.wintercogs.beyonddimensions.util.LegacyItemData;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.wintercogs.beyonddimensions.BeyondDimensions.LOGGER;

/**
 * 导入 1.21.1 存档中的维度网络与玩家主网络。
 * <p>
 * 1.21.1 的网络存在 data 目录下的 BDNet_&lt;id&gt;.dat，26.x 改了位置与键名。方块、机器和物品沿用原来的 id 与字段，
 * 只要网络以原来的 id 出现就能照常工作。旧文件只读取，不修改也不删除。
 */
final class LegacyNetImport
{
    private static final Pattern NET_FILE = Pattern.compile("BDNet_(\\d{1,9})\\.dat");
    private static final String PLAYER_INDEX_FILE = "BDPlayerNetIndex.dat";
    private static final String REGISTRY_FILE = "BDNetRegistryIndex.dat";

    private LegacyNetImport()
    {
    }

    private static Path dataPath(MinecraftServer server)
    {
        return server.getWorldPath(LevelResource.ROOT).resolve("data");
    }

    /**
     * 世界里是否有 1.21.1 的网络数据
     */
    static boolean hasOldData(MinecraftServer server)
    {
        Path data = dataPath(server);
        if (Files.isRegularFile(data.resolve(REGISTRY_FILE)))
            return true;
        if (!Files.isDirectory(data))
            return false;
        try (var paths = Files.list(data))
        {
            return paths.anyMatch(path -> NET_FILE.matcher(path.getFileName().toString()).matches());
        }
        catch (IOException e)
        {
            throw new IllegalStateException("Failed to list the saved dimensional networks", e);
        }
    }

    /**
     * 旧世界的下一个网络编号。没有文件的网络也可能还有机器和物品记着它，小于它的编号都不能分给新网络
     */
    static int nextNetId(MinecraftServer server)
    {
        Path data = dataPath(server);
        Path registryFile = data.resolve(REGISTRY_FILE);
        byte[] file = Files.isRegularFile(registryFile) ? bytes(registryFile) : null;
        try (var paths = Files.list(data))
        {
            int next = paths.map(path -> NET_FILE.matcher(path.getFileName().toString())).filter(Matcher::matches)
                    .mapToInt(matcher -> Integer.parseInt(matcher.group(1)) + 1).max().orElse(0);
            if (file == null)
                return next;
            CompoundTag registry = parse(file).getCompound("data").orElseThrow();
            for (Tag active : registry.getListOrEmpty("ActiveNetIds"))
                next = Math.max(next, active.asInt().orElseThrow() + 1);
            return Math.max(next, registry.getInt("NextNetId").orElseThrow());
        }
        catch (IOException | RuntimeException e)
        {
            throw new IllegalStateException("Could not read the network numbers used on Minecraft 1.21.1 from " + registryFile
                    + ". Restore this file from a backup. Without it, a new network could get the number of a lost one", e);
        }
    }

    /**
     * 26.x 的网络文件是否存在且读得出来
     *
     * @throws IllegalStateException 文件读得出来，但不是这个网络。不知道它从何而来，不能覆盖，也不能当作已经导入
     */
    private static boolean isSaved(MinecraftServer server, int id)
    {
        Path path = NetRegistryIndex.netFile(server, id);
        if (!Files.isRegularFile(path))
            return false;
        byte[] file = bytes(path);
        CompoundTag net;
        try
        {
            net = parse(file).getCompoundOrEmpty("data");
        }
        catch (IOException | RuntimeException e)
        {
            LOGGER.error("The saved dimensional network #{} can't be read, it is imported again from Minecraft 1.21.1", id, e);
            return false;
        }
        if (!DimensionsNet.isSaveOf(id, net))
            throw new IllegalStateException(path + " does not contain dimensional network #" + id + ". Move this file out of the world folder, then start the world again to import the network from Minecraft 1.21.1");
        return true;
    }

    /**
     * 导入还没有 26.x 文件的旧网络，返回时它们已经写入磁盘
     *
     * @param imported 接收成功导入且未被删除的网络 id
     * @param reserved 接收已删除或读不出的网络 id
     * @throws IllegalStateException 旧文件被占用或磁盘出错而读不到，或导入的网络写不进磁盘。此时不能让服务端继续运行：
     *                               玩家取走的物品会随背包保存，而下次启动又从旧文件导入一遍
     */
    static void run(MinecraftServer server, IntConsumer imported, IntConsumer reserved)
    {
        Path data = dataPath(server);
        List<Integer> restored = new ArrayList<>();
        try (var paths = Files.list(data))
        {
            for (Path path : (Iterable<Path>) paths.sorted()::iterator)
            {
                Matcher matcher = NET_FILE.matcher(path.getFileName().toString());
                if (!matcher.matches())
                    continue;

                int id = Integer.parseInt(matcher.group(1));
                if (isSaved(server, id))
                    continue;
                byte[] file = bytes(path);
                try
                {
                    boolean active = DimensionsNet.restore(server, id, convertNet(id, parse(file)));
                    (active ? imported : reserved).accept(id);
                    restored.add(id);
                }
                catch (IOException | RuntimeException e)
                {
                    LOGGER.error("Could not import dimensional network #{} from {}, the file is left as it is. To try again, fix it on a backup of the world made before the upgrade", id, path, e);
                    reserved.accept(id);
                }
            }
            importPrimaryNets(server, data.resolve(PLAYER_INDEX_FILE));
        }
        catch (IOException e)
        {
            throw new IllegalStateException("Failed to list the saved dimensional networks", e);
        }

        // 各个存档文件分别写入，先后不定；要先确认网络都已写入，才能记下导入已完成
        server.getDataStorage().saveAndJoin();
        List<Integer> missing = restored.stream().filter(id -> !isSaved(server, id)).toList();
        if (!missing.isEmpty())
            throw new IllegalStateException("Could not save the imported dimensional networks " + missing + " to " + NetRegistryIndex.dataPath(server)
                    + ". Check the free space and the permissions of this folder, then start the world again. The old files are left as they are");
        if (!restored.isEmpty())
            LOGGER.info("Imported {} dimensional networks from Minecraft 1.21.1, the old files are left as they are", restored.size());
    }

    private static void importPrimaryNets(MinecraftServer server, Path path)
    {
        if (!Files.isRegularFile(path))
            return;
        byte[] file = bytes(path);
        try
        {
            PlayerNetIndex index = PlayerNetIndex.get(server);
            for (Tag element : parse(file).getCompoundOrEmpty("data").getListOrEmpty("PrimaryNetEntries"))
            {
                CompoundTag entry = element.asCompound().orElseGet(CompoundTag::new);
                uuid(entry, "PlayerId").ifPresent(player ->
                        index.importPrimary(player, entry.getIntOr("PrimaryNetId", PlayerNetIndex.NO_PRIMARY_NET)));
            }
        }
        catch (IOException | RuntimeException e)
        {
            // 没有主网络记录时，玩家回到自己编号最小的网络
            LOGGER.error("Could not import the primary networks of players from {}", path, e);
        }
    }

    // 读不到文件与文件内容损坏分开处理：前者多半是暂时的，跳过就再也没有机会导入
    private static byte[] bytes(Path path)
    {
        try
        {
            return Files.readAllBytes(path);
        }
        catch (IOException e)
        {
            throw new IllegalStateException("Could not read " + path + ". Check that no other program uses it and that the disk works, then start the world again", e);
        }
    }

    private static CompoundTag parse(byte[] file) throws IOException
    {
        return NbtIo.readCompressed(new ByteArrayInputStream(file), NbtAccounter.unlimitedHeap());
    }

    private static CompoundTag convertNet(int id, CompoundTag file)
    {
        CompoundTag net = file.getCompound("data").orElseThrow(() -> new IllegalStateException("The file has no data"));
        // 成员关系按网络内的 id 建立，与文件名不一致时会把玩家带到另一个网络
        if (!net.getBooleanOr("Deleted", false) && net.getIntOr("Id", -1) != id)
            throw new IllegalStateException("The file belongs to network #" + net.getIntOr("Id", -1));

        CompoundTag storage = net.getCompoundOrEmpty("UnifiedStorage");
        rename(storage, "slotCapacity", "slot_capacity");
        rename(storage, "slotMaxSize", "slot_max_size");
        LegacyItemData.markVersion(storage, NbtUtils.getDataVersion(file, LegacyItemData.VERSION_1_21_1));

        uuid(net, "Owner").ifPresent(owner -> net.putString("owner", owner.toString()));
        rename(net, "UnifiedStorage", "unified_storage");
        rename(net, "Managers", "managers");
        rename(net, "Players", "players");
        rename(net, "Deleted", "deleted");
        rename(net, "Id", "id");
        return net;
    }

    private static void rename(CompoundTag tag, String from, String to)
    {
        Tag value = tag.get(from);
        if (value == null)
            return;
        tag.remove(from);
        tag.put(to, value);
    }

    private static Optional<UUID> uuid(CompoundTag tag, String key)
    {
        return tag.getIntArray(key).filter(array -> array.length == 4).map(UUIDUtil::uuidFromIntArray);
    }
}

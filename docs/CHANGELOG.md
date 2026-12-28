## English

0.9.1 for Minecraft 26.4 brings every feature of 0.8 and 0.9 from 1.21.1 to the NeoForge 26.x line, which was still on 0.7.32. It needs CompixelUI and Kotlin; read "Upgrading" at the end before updating.

### Interface

- Every screen is rebuilt on [CompixelUI](https://www.curseforge.com/projects/1715758): a window with a tab rail on the left and main and settings pages.
- Color schemes, with an editor for every color behind the palette button. Resource packs can add schemes.
- The Energy Network screen shows the average flow and bar charts of the stored energy and of input and output.

### Storage

- Create your own category tabs with an icon, a name, a search rule and hand-picked resources.
- New search syntax: `~` matches resource types, `%` matches durability and `&` matches extra components.
- The work area below the grid shows one workbench at a time: Crafting Table, Anvil, Smithing Table or Stonecutter. Each player has their own, and JEI fills recipes into the matching one.
- Space + left-click moves everything at once, and a held container is filled with left-click and emptied with right-click.
- The grid can be wider than nine columns.

### Machines

- New **Machine Configuration Talisman**: copies a machine's settings and pastes them to other machines.
- New block: **Stock Emitter**. It emits a redstone signal while the network holds at least, or less than, a set amount of a resource.
- Side configuration for the Network Interface, Network Furnace, Blast Furnace and Smoker, Dimensional Network Energy Pathway and Network Pump.
- Fuzzy matching for filters, item destinations for the Network Magnet and a "No waste" mode for the Network Feeder.

### Fixes

- Resources that can't be read for now are kept as Error Data items and restored once their mod is back. Stored resources are saved one by one, so when one cannot be saved, the rest still save.
- A transfer that another mod cancels now restores the contents of networks and machines exactly.
- Curios slots work again for the Portable Network Terminal and the Network Magnet.
- Deleted networks no longer accept resources.
- The Energy Network screen no longer cuts off its tab labels and an unlimited capacity in most languages.
- Network furnaces finish an item on the tick its progress completes, like a vanilla furnace, instead of one tick later. They no longer burn fuel while the output is full, and swapping the input starts the new item from zero, even while the furnace is out of fuel. Breaking one drops the experience it still holds.
- The Network Feeder checks for food twice a second instead of every tick.
- A damaged owner or player entry in the save no longer hides a whole network, and unreadable items left in a workbench are kept as Error Data items.
- Fixed duplicating items by filling or emptying containers on machine slots, and an exploit that took items out of virtual slots through vanilla click packets.
- Fixed duplicated items when a block takes items from a Network Interface at the moment the interface pushes items into it.
- The Network Hopper and Network Magnet collect the full value of merged experience orbs. Before, they took one orb's worth and deleted the rest.
- Network furnaces keep items whose recipe no longer exists. Before, sorting or swapping them deleted items.

### Compatibility

- Works with Applied Energistics 2, Mekanism, Curios, JEI and Jade.
- Refined Storage, Create, Botania, Ars Nouveau, Industrial Foregoing Souls, Just Enough Characters, Polymorph, EMI, KubeJS, Applied Flux and Applied Mekanistics have no version for 26.4 yet, so their integrations are left out. Without the last two, an ME network can reach the items and fluids of a network, but not its energy and chemicals.

### Upgrading

- Requires **CompixelUI 0.3.4 or newer** (`[0.3.4,0.4)`) and a compatible Kotlin runtime such as Kotlin for Forge.
- Back up your world first, because it can't go back to an older version afterwards. Networks from the 26.x versions are converted when they load.
- Worlds from Minecraft 1.21.1 last saved with 0.9 can be opened too: networks, members, primary networks, machines and bound items keep their contents and settings, and the items in them are converted to the 26.4 format. Resources from mods without a 26.4 version become Error Data items.
- The import runs when such a world first starts on 26.4. The world doesn't start if a file can't be accessed, the networks can't be written to disk, the old list of network numbers is damaged or incomplete, or another file has the name of an imported network. The error says what to do, and the next start tries again.
- Nothing is imported if the world was opened on another 26.x version before, and the log says so. In such a world the same number can stand for an old and a new network, so machines from 1.21.1 and all items bound before 26.4 are unbound. They keep their contents and settings; bind them again with Shift + right-click, machines with an empty hand. To keep the old networks, use a backup made on 1.21.1 instead.
- The default key to open the network is <kbd>Y</kbd> on 26.2 and later, because Minecraft uses <kbd>O</kbd>, the key on 1.21.1, for its friends list.
- The old network files are only read, never changed. A damaged network is skipped and named in the log, and no new network gets its number. To try again, repair the file on a backup made on 1.21.1 and start that backup on 26.4.
- The configuration was reorganized, and moved or renamed options return to their defaults. The storage screen settings are now in `beyonddimensions-client.toml`, and the Network Interface options are in the server config.
- Network Interfaces, Dimensional Network Energy Pathways and Network Pumps placed on 26.3 or older 26.x versions had no direction, so they now face north. All their sides stay open for input and output, as before.
- Resource packs: full blocks now use one texture per face (`textures/block/<block>/<face>.png`), and the old screen textures are gone.
- Add-ons: `CombinedItemHandlerWrapper` is gone, because NeoForge replaced the item handlers it combined. Use NeoForge's `CombinedResourceHandler`.

## 中文

0.9.1 的 Minecraft 26.4 版将 1.21.1 上 0.8 与 0.9 的全部功能带到 NeoForge 26.x，此前 26.x 停留在 0.7.32。本版需要 CompixelUI 和 Kotlin，更新前请先阅读文末的“升级提示”。

### 界面

- 所有界面改用 [CompixelUI](https://www.curseforge.com/projects/1715758) 重做：窗口左侧为页签栏，右侧为主页面和设置页。
- 新增配色，点击调色板按钮可以修改任意颜色，资源包可以添加配色。
- 能量网络界面以柱状图显示存量与收支，并显示平均收支。

### 存储界面

- 支持自定义分类标签，可设置图标、名称、搜索式和手动挑选的资源。
- 新增搜索写法：`~` 匹配资源类型，`%` 匹配耐久，`&` 匹配额外组件。
- 存储格下方新增工作区，一次显示一个工作台：合成台、铁砧、锻造台或切石机。每个玩家各有一份，JEI 会把配方填进对应的工作台。
- 空格 + 左键整批转移；手持容器时，左键装入、右键排出。
- 存储格可以超过 9 列。

### 机器

- 新增**机器配置符**，用于复制机器的设置并粘贴到其他机器。
- 新增方块**存量发信器**：网络中某种资源的数量不少于或少于设定值时发出红石信号。
- 网络接口、网络熔炉、网络高炉、网络烟熏炉、维度网络能量通道和网络泵新增面配置。
- 过滤槽新增模糊匹配，网络磁铁可以选择物品去向，网络喂食器新增“不浪费”模式。

### 修复

- 暂时无法解析的资源会保存为“错误数据”物品，模组装回后自动还原。资源逐个保存，某个资源无法保存时，其余资源仍正常保存。
- 其他模组取消传输时，网络与机器中的内容现在会准确还原。
- 便携网络终端和网络磁铁恢复对 Curios 饰品栏的支持。
- 已删除的网络不再接收资源。
- 能量网络界面的页签文字与“无上限”容量在多数语言下不再显示不全。
- 网络熔炉在进度走满的那一刻就产出物品，与原版熔炉一致，不再晚一刻；输出槽已满时也不再消耗燃料，换入其他物品时重新熔炼，熄火时也一样。拆除时掉落尚未领取的经验。
- 网络喂食器每半秒检查一次食物，不再每刻检查。
- 存档中损坏的所有者或玩家条目不再使整个网络无法读取，工作台中无法解析的物品保存为“错误数据”物品。
- 修复在机器槽位上用容器装入或排出时复制物品的问题，以及通过原版点击数据包从虚拟槽位凭空取出物品的漏洞。
- 修复网络接口向相邻方块输出时，对方同时从接口取走物品导致物品被复制的问题。
- 网络漏斗与网络磁铁会收取合并后的经验球的全部经验，此前只收取其中一个，其余的直接消失。
- 物品的配方不再存在时，网络熔炉会保留它们，此前自动整理或与手上物品互换时会丢失。

### 模组联动

- 支持应用能源 2、通用机械、Curios、JEI 和 Jade。
- 精致存储、机械动力、植物魔法、新生魔艺、工业先锋：灵魂涌动、通用拼音搜索、Polymorph、EMI、KubeJS、Applied Flux 和 Applied Mekanistics 尚无 26.4 版本，因此本版不含这些联动。缺少后两者时，ME 网络可以存取维度网络中的物品和流体，但不能存取能量和化学品。

### 升级提示

- 需要安装 **CompixelUI 0.3.4 及以上版本**（`[0.3.4,0.4)`）以及兼容的 Kotlin 运行时（如 Kotlin for Forge）。
- 请先备份存档，升级后不能再用旧版本打开。26.x 版本的网络会在加载时转换。
- 最后由 0.9 保存的 Minecraft 1.21.1 存档也可以打开：网络、成员、主网络、机器和已绑定的物品保留原有内容与设置，其中的物品会转换为 26.4 的格式。没有 26.4 版本的模组的资源会变为“错误数据”物品。
- 导入在这类存档首次用 26.4 启动时进行。如果文件被占用、网络无法写入磁盘、旧的网络编号记录损坏或不完整，或网络文件的位置上有其他文件，存档不会启动，错误信息会说明处理方法，下次启动时会重试。
- 已用其他 26.x 版本打开过的存档不会导入，日志会给出提示。这类存档中，同一个编号可能对应新旧两个网络，因此来自 1.21.1 的机器，以及在 26.4 之前绑定的所有物品都会解除绑定。它们的内容和设置保留，潜行并右键即可重新绑定，机器需空手操作。如需保留旧网络，请改用在 1.21.1 上制作的备份。
- 26.2 及以后的版本中，打开网络的默认按键是 <kbd>Y</kbd>。1.21.1 上的 <kbd>O</kbd> 已被 Minecraft 用于好友列表。
- 旧的网络文件只读取，不会改动。损坏的网络会跳过并写入日志，它的编号也不会分给新网络。如需重试，请在 1.21.1 的备份上修复该文件，再用 26.4 启动这份备份。
- 配置已重新整理，移动或更名的选项会恢复默认值。存储界面的设置位于 `beyonddimensions-client.toml`，网络接口的选项位于服务端配置。
- 在 26.3 及更早的 26.x 版本中放置的网络接口、维度网络能量通道和网络泵原本没有朝向，现在正面朝北，所有面仍可输入和输出。
- 资源包：完整方块的贴图改为每个面一个文件（`textures/block/<方块>/<面>.png`），旧的界面贴图已删除。
- 附属模组：NeoForge 已用新的接口取代物品处理器，`CombinedItemHandlerWrapper` 随之移除，请改用 NeoForge 的 `CombinedResourceHandler`。

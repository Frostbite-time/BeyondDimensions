## English

- Redesigned the storage terminal, network management screens and machine controls. Reworked sorting, categories and the crafting workspace, and added an option to turn off window animations.
- Use the drop key over a storage slot to drop one item, or hold Ctrl (Command on macOS) to drop a stack. With a fresh configuration, right-clicking with an empty cursor now takes half a stack. You can turn the right-click menu back on in settings.
- Fixed terminal actions being ignored when client and server stack limits differed. Also fixed missing item information in tooltip searches and hover text.
- Added startup controls for mod integrations in `config/beyonddimensions-startup.toml`. You can disable all integrations or individual ones. Dependent integrations are skipped automatically. Restart to apply changes.

**Upgrading** — Install **CompixelUI 0.3.x** and a compatible Kotlin runtime such as Kotlin for Forge. Add-ons implementing `BdPage` must replace the `icon` property with `@Composable fun Icon()`. Before disabling integrations that add blocks, items or storage types, back up your world and keep client and server settings in sync.

## 中文

- 全面重做存储终端、网络管理和各类机器界面，重新布局排序、分类和工作区，并支持关闭窗口动画。
- 鼠标指向存储格时，按丢弃键可丢出一个物品，按住 Ctrl（macOS 上为 Command）可丢出一组。新配置下，空手右键默认取出半组物品，仍可在设置中开启右键菜单。
- 修复了客户端与服务端堆叠上限不一致时终端点击无响应的问题，也修复了提示框搜索和悬停提示中部分物品信息缺失的问题。
- 新增联动模块启动配置 `config/beyonddimensions-startup.toml`，可统一或单独关闭联动。依赖已关闭模块的联动会自动停用，重启后生效。

**升级提示**　请将 **CompixelUI 更新至 0.3.x**，并安装兼容的 Kotlin 运行时（如 Kotlin for Forge）。实现了 `BdPage` 的附属模组需将 `icon` 属性改为 `@Composable fun Icon()`。关闭涉及方块、物品或存储类型的联动前，请先备份存档，并保持客户端与服务端配置一致。

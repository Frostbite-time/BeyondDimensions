## English

- Clicking outside the search box in the storage terminal and primary network switcher now clears search focus.
- Fixed a client crash when Moving Elevators or other block-moving mods construct client preview block entities from slim update NBT (`StackHandler` now handles empty/partial storage tags safely, and `NetedBlockEntity` preserves `-1` when `netId` is absent).
- Updated to **CompixelUI 0.3.2**, which also adds `Shift` (±10) and `Ctrl`/`Command` (±100) click modifiers on numeric field `−`/`+` stepper buttons.

**Upgrading** — Requires **CompixelUI 0.3.2 or newer** (`[0.3.2,0.4)`) and a compatible Kotlin runtime such as Kotlin for Forge.

## 中文

- 存储终端与主网络切换界面的搜索框现支持点击搜索框外部区域自动取消焦点。
- 修复了 Moving Elevators 等方块搬运模组使用精简客户端同步 NBT 构造预览方块实体时的客户端崩溃（加固了 `StackHandler` 对空/残缺存储 NBT 的反序列化，并在 `netId` 缺失时保持未绑定状态 `-1`）。
- 升级至 **CompixelUI 0.3.2**，数值输入框的 `−`/`+` 按钮现支持 `Shift`（±10）与 `Ctrl`/`Command`（±100）点击步进。

**升级提示**　需要安装 **CompixelUI 0.3.2 及以上版本**（`[0.3.2,0.4)`）以及兼容的 Kotlin 运行时（如 Kotlin for Forge）。

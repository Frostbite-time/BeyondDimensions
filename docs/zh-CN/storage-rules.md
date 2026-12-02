# 存储规则

[English](../en/storage-rules.md) · [全部指南](../../README.zh-CN.md#指南)

存储规则为资源进出网络添加额外处理：拒收、转换、收费，或保留一定数量不允许取出。界面、管道等所有存取操作都会经过规则。

## 应用规则

存入和取出各有一张规则表。资源每次进出，都按表中顺序逐条判断：第一条给出计划的规则决定处理方式；返回 `null` 表示不处理，继续判断下一条。没有规则给出计划时，按常规存取。

规则接收的规划上下文提供以下方法：

| 方法 | 返回值 |
| --- | --- |
| `key()` | 本次处理的资源 |
| `net()` | 所在的网络 |
| `stored(key)` | 网络中 `key` 的存量（本次规则操作开始前的初始状态） |

## 存入计划

| 计划 | 效果 |
| --- | --- |
| `InsertPlan.reject()` | 拒收 |
| `InsertPlan.store()` | 按原样存入，不再询问后续规则 |
| `InsertPlan.discard()` | 接收，但不存入任何资源 |
| `InsertPlan.convert()` | 每接收 1 个请求资源，改为存入计划中 `add` 的资源 |

可以追加以下处理，其中 `add` 和 `take` 的数量按每 1 个请求资源计算：

| 方法 | 效果 |
| --- | --- |
| `add(key, amount)` | 额外存入 `amount` 个 `key` |
| `take(key, amount)` | 从网络扣除 `amount` 个 `key`；不足时减少接收的数量 |
| `limit(max)` | 单次操作流经本条规则的请求资源最多接收 `max` 个 |
| `capStored(key, max)` | 限制 `key` 在网络中的最终存量不超过 `max`（作用于整次操作对 `key` 的全部写入，可用于限制输入本身或 `add` 产物） |
| `keepAtLeast(key, min)` | 保证本次操作后网络中 `key` 至少保留 `min` 个（作用于整次操作对 `key` 的全部扣除，可用于保护 `take` 扣料） |
| `onCommit((request, amount) -> ...)` | 操作提交后执行，`amount` 为实际接收的数量；模拟时不执行 |

存入和取出计划的处理单位均固定为 1，不支持要求多个输入资源凑成一份的转换。

## 取出计划

| 计划或方法 | 效果 |
| --- | --- |
| `ExtractPlan.reject()` | 不交出 |
| `ExtractPlan.allow()` | 按原样交出 |
| `take(key, amount)` | 每交出一个，额外扣除 `amount` 个 `key`；不足时减少交出的数量 |
| `limit(max)` | 单次操作流经本条规则最多交出 `max` 个 |
| `keepAtLeast(key, min)` | 保证本次操作后网络中 `key` 至少保留 `min` 个（作用于整次操作对 `key` 的全部扣除，可用于保护交出物本身或 `take` 扣料） |
| `onCommit((request, amount) -> ...)` | 操作提交后执行，`amount` 为实际交出的数量 |

交出的始终是请求的那种资源。

## 注册规则

| 方法 | 作用范围 |
| --- | --- |
| `UnifiedStorageRules.insert(id, key, rule)` | 单一资源的存入 |
| `UnifiedStorageRules.insertMatching(id, matcher, rule)` | `matcher` 匹配的所有资源的存入 |
| `UnifiedStorageRules.extract(id, key, rule)` | 单一资源的取出 |
| `UnifiedStorageRules.extractMatching(id, matcher, rule)` | `matcher` 匹配的所有资源的取出 |
| `removeInsert(id)`、`removeExtract(id)` | 移除规则 |
| `insertIds()`、`extractIds()` | 按表中顺序列出规则 ID |

新规则默认追加到表尾，可通过第四个参数指定位置：`UnifiedStorageRules.first()`、`last()`、`before(id)` 或 `after(id)`。同一张表中每个 ID 只能注册一次。

在模组初始化阶段注册规则，例如在 `FMLCommonSetupEvent` 中：

```java
// 存入水桶时拆分为空桶和 1000 mB 水
UnifiedStorageRules.insert(ResourceLocation.fromNamespaceAndPath("examplemod", "unpack_water_bucket"),
        new ItemStackKey(new ItemStack(Items.WATER_BUCKET)),
        request -> InsertPlan.convert()
                .add(new ItemStackKey(new ItemStack(Items.BUCKET)), 1)
                .add(new FluidStackKey(new FluidStack(Fluids.WATER, 1)), 1000));

// 网络中至少保留 1000 个圆石，不允许取出
UnifiedStorageRules.extract(ResourceLocation.fromNamespaceAndPath("examplemod", "keep_cobblestone"),
        new ItemStackKey(new ItemStack(Items.COBBLESTONE)),
        request -> ExtractPlan.allow().keepAtLeast(request.key(), 1000));

// 拒收机械动力的所有资源
UnifiedStorageRules.insertMatching(ResourceLocation.fromNamespaceAndPath("examplemod", "no_create"),
        key -> key.getModId().equals("create"),
        request -> InsertPlan.reject());
```

## 编写规则的注意事项

- 规则采用“先规划、后执行”模型：整条转换链都会在操作开始前的初始状态下展开，规划阶段只能读取状态，不能修改任何存储。对存储的修改写在计划中，其他副作用放在 `onCommit` 中。
- 模拟和实际执行都会调用规则，相同状态下必须返回相同的计划（不要依赖随机数或非确定性状态），以保证同一状态下能处理 `n` 个时，任意 `0..n` 个请求都能足量处理。
- 计划中存入或扣除的资源同样会经过规则；同一条转换链上每条规则最多生效一次，因此不会形成循环。
- 限制网络库存上限或保底留存时，优先使用 `capStored(key, max)` 与 `keepAtLeast(key, min)`，它们作用于整次操作对该资源的全部写入或扣除。
- `matcher` 在每次存取时都会调用，应保持开销较低。针对单一资源的规则按资源直接查找，无需逐条判断。
- 规则抛出异常时，本次存取不执行，错误写入日志，每条规则只记录一次。
- 超越维度自身注册了一条存入规则 `beyonddimensions:uncompress_matter_ball`，用于拆开压缩物质球。如需替代它，将自己的规则注册在它之前。

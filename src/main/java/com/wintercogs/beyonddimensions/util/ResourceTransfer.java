package com.wintercogs.beyonddimensions.util;

import com.wintercogs.beyonddimensions.api.capability.helper.wrapper.IStackHandlerWrapper;
import com.wintercogs.beyonddimensions.api.storage.handler.IStackHandler;
import com.wintercogs.beyonddimensions.api.storage.key.IStackKey;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.EmptyStackKey;
import com.wintercogs.beyonddimensions.api.storage.tx.Tx;
import com.wintercogs.beyonddimensions.api.storage.tx.TxContext;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToLongFunction;

/**
 * 跨容器资源转移工具，覆盖事务式容器（{@link IStackHandler}，简称 <b>T</b>）与模拟式包装容器
 * （{@link IStackHandlerWrapper}，简称 <b>S</b>）之间的全部 4 种交互方向：
 * <ul>
 *     <li><b>T → T</b>：在调用方给定的 {@link TxContext} 内通过有界回滚缩量循环原子转移，支持外层事务回滚与模糊提取；</li>
 *     <li><b>T → S</b>：零重叠模型（调用外部 S 时线程上不持有未关闭的 {@link Tx}），非模糊先模拟目标，模糊先试探源定键；</li>
 *     <li><b>S → T</b>：零重叠四步模型（S 模拟 → T 模拟 → S 实取 → T 实放，余量尝试回插源端）；</li>
 *     <li><b>S → S</b>：零重叠四步模型（S 模拟 → S 模拟 → S 实取 → S 实放，余量尝试回插源端）。</li>
 * </ul>
 * <p>
 * <b>通用约定：</b>
 * <ul>
 *     <li>槽位参数：{@code slot < 0} 表示按整容器操作，{@code slot >= 0} 表示按指定槽位操作；</li>
 *     <li>返回值：所有 {@code move} 重载均返回本次<b>实际转移成功</b>的资源键与数量（空或 0 表示未发生转移）；</li>
 *     <li>事务边界：仅 <b>T → T</b> 可参与外层事务回滚；<b>T → S</b> 与 <b>S → T</b> 包含不可回滚的外部副作用，
 *     必须在无活跃外层事务的顶层边界调用（否则 {@link Tx#openRoot()} 将抛出 {@link IllegalStateException}）。</li>
 * </ul>
 */
public final class ResourceTransfer
{
    /**
     * T → T 回滚缩量的最大尝试轮数，防止病态或震荡的非单调规则死循环。
     */
    private static final int MAX_TX_RETRIES = 3;

    private static final KeyAmount EMPTY = new KeyAmount(EmptyStackKey.INSTANCE, 0L);

    private ResourceTransfer()
    {
    }

    /* ======================== 1. T -> T ======================== */

    /**
     * <b>T → T（整容器 → 整容器）</b>：在给定事务内原子转移资源。
     *
     * @param source 事务式源容器
     * @param target 事务式目标容器
     * @param key    请求转移的资源键（为空时直接返回空）
     * @param amount 期望转移的最大数量（{@code <= 0} 时直接返回空）
     * @param fuzzy  是否允许源端按模糊匹配挑选具体资源变体
     * @param tx     所属事务上下文；转移结果随该事务一起提交或回滚
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          @NotNull IStackHandler target,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy,
                                          @NotNull TxContext tx)
    {
        return move(source, -1, target, -1, key, amount, fuzzy, tx);
    }

    /**
     * <b>T → T（整容器 → 指定槽位）</b>：在给定事务内原子转移资源到目标槽位。
     *
     * @param source     事务式源容器
     * @param target     事务式目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 等价于整容器）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @param fuzzy      是否允许源端按模糊匹配挑选具体资源变体
     * @param tx         所属事务上下文
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          @NotNull IStackHandler target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy,
                                          @NotNull TxContext tx)
    {
        return move(source, -1, target, targetSlot, key, amount, fuzzy, tx);
    }

    /**
     * <b>T → T（指定槽位 → 整容器）</b>：在给定事务内从源槽位原子转移资源到目标容器。
     *
     * @param source     事务式源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 等价于整容器）
     * @param target     事务式目标容器
     * @param key        期望从源槽位转移的资源键（槽位内容不匹配时不提取）
     * @param amount     期望转移的最大数量
     * @param fuzzy      源槽位校验是否使用模糊匹配
     * @param tx         所属事务上下文
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          int sourceSlot,
                                          @NotNull IStackHandler target,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy,
                                          @NotNull TxContext tx)
    {
        return move(source, sourceSlot, target, -1, key, amount, fuzzy, tx);
    }

    /**
     * <b>T → T（通用槽位/整容器）</b>：在给定事务内通过有界回滚缩量循环原子转移资源。
     * <p>
     * <b>执行流程：</b>
     * <ol>
     *     <li>开启嵌套子事务，从源端提取最多 {@code request} 个资源；若首轮开启 {@code fuzzy}，则在取出后锁定具体资源键；</li>
     *     <li>将取出的数量尝试写入目标端；若全部接收则提交子事务返回（2 次操作、0 回滚）；</li>
     *     <li>若目标全部拒收则回滚子事务并返回 0；</li>
     *     <li>若目标仅部分接收（{@code 0 < accepted < taken}），则离开子事务自动回滚两端（不向源端回插，
     *     避免破坏提取扣费或触发源端插入规则），并将 {@code request} 缩小为 {@code accepted} 重试；</li>
     *     <li>超过 {@value #MAX_TX_RETRIES} 轮仍未收敛（极端非单调/震荡规则）时干净回滚并返回数量 0。</li>
     * </ol>
     *
     * @param source     事务式源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param target     事务式目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @param fuzzy      是否允许首轮提取使用模糊匹配
     * @param tx         所属事务上下文
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          int sourceSlot,
                                          @NotNull IStackHandler target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy,
                                          @NotNull TxContext tx)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        Objects.requireNonNull(tx);
        if (key == null || key.isEmpty() || amount <= 0L)
            return EMPTY;

        IStackKey<?> concreteKey = key;
        long request = amount;
        boolean useFuzzy = fuzzy;

        for (int attempt = 0; attempt < MAX_TX_RETRIES; attempt++)
        {
            try (Tx sub = tx.openNested())
            {
                KeyAmount taken = extractHandler(source, sourceSlot, concreteKey, request, useFuzzy, sub);
                if (taken.isEmpty())
                    return EMPTY;

                concreteKey = taken.key();
                useFuzzy = false;

                long left = insertHandler(target, targetSlot, concreteKey, taken.amount(), sub).amount();
                long accepted = Math.clamp(taken.amount() - left, 0L, taken.amount());
                if (accepted == taken.amount())
                {
                    sub.commit();
                    return taken;
                }
                if (accepted <= 0L)
                {
                    return new KeyAmount(concreteKey, 0L);
                }
                // 部分接收：自动回滚两端，下一轮按 accepted 缩量重取
                request = accepted;
            }
        }
        return new KeyAmount(concreteKey, 0L);
    }

    /* ======================== 2. T -> S ======================== */

    /**
     * <b>T → S（整容器 → 整容器）</b>：从事务式源容器向模拟式外部容器零重叠转移资源。
     *
     * @param source 事务式源容器
     * @param target 模拟式外部目标容器
     * @param key    请求转移的资源键
     * @param amount 期望转移的最大数量
     * @param fuzzy  是否允许源端按模糊匹配挑选具体资源变体
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy)
    {
        return move(source, -1, target, -1, key, amount, fuzzy);
    }

    /**
     * <b>T → S（整容器 → 指定槽位）</b>：从事务式源容器向模拟式外部容器的指定槽位零重叠转移资源。
     *
     * @param source     事务式源容器
     * @param target     模拟式外部目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 等价于整容器）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @param fuzzy      是否允许源端按模糊匹配挑选具体资源变体
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy)
    {
        return move(source, -1, target, targetSlot, key, amount, fuzzy);
    }

    /**
     * <b>T → S（指定槽位 → 整容器）</b>：从事务式源容器的指定槽位向模拟式外部容器零重叠转移资源。
     *
     * @param source     事务式源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 等价于整容器）
     * @param target     模拟式外部目标容器
     * @param key        期望从源槽位转移的资源键
     * @param amount     期望转移的最大数量
     * @param fuzzy      源槽位校验是否使用模糊匹配
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          int sourceSlot,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy)
    {
        return move(source, sourceSlot, target, -1, key, amount, fuzzy);
    }

    /**
     * <b>T → S（通用槽位/整容器）</b>：从事务式源容器向模拟式外部容器执行零重叠转移。
     * <p>
     * <b>零重叠保证：</b>调用外部 S 的模拟与真实写入时，当前线程绝不持有未关闭的 {@link Tx}，
     * 从而彻底避免当外部 S 实际为另一个 BD 能力适配器时发生线程局部事务串扰或误回滚。
     * <p>
     * <b>执行流程：</b>
     * <ol>
     *     <li>若 {@code fuzzy == true}，先在独立根事务内模拟提取源端，确定具体键与最大可提供量；
     *     非模糊时跳过此步，直接以 {@code (key, amount)} 询问目标（目标已满时仅 1 次模拟、零事务开销）；</li>
     *     <li>模拟向目标 S 写入，得到目标声称的可接收量 {@code cap}；</li>
     *     <li>在独立根事务内从源端真实提取最多 {@code cap} 并提交；</li>
     *     <li>向目标 S 真实写入取出的堆叠；若目标模拟偏高导致剩余 {@code left > 0}，再另开根事务放回源端。</li>
     * </ol>
     *
     * @param source     事务式源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param target     模拟式外部目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @param fuzzy      是否允许源端按模糊匹配挑选具体资源变体
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandler source,
                                          int sourceSlot,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount,
                                          boolean fuzzy)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        if (key == null || key.isEmpty() || amount <= 0L)
            return EMPTY;
        if (!target.getTypeId().equals(key.getTypeId()))
            return new KeyAmount(key, 0L);

        IStackKey<?> concreteKey;
        long request;
        if (fuzzy)
        {
            KeyAmount offer = simulateRoot(tx -> extractHandler(source, sourceSlot, key, amount, true, tx));
            if (offer.isEmpty())
                return EMPTY;
            concreteKey = offer.key();
            request = offer.amount();
            if (!target.getTypeId().equals(concreteKey.getTypeId()))
                return new KeyAmount(concreteKey, 0L);
        }
        else
        {
            concreteKey = key;
            request = amount;
        }

        long cap = request - insertWrapper(target, targetSlot, concreteKey, request, true);
        if (cap <= 0L)
            return new KeyAmount(concreteKey, 0L);

        KeyAmount taken = commitRoot(tx -> extractHandler(source, sourceSlot, concreteKey, cap, false, tx));
        if (taken.isEmpty())
            return EMPTY;

        long left = insertWrapper(target, targetSlot, taken.key(), taken.amount(), false);
        if (left > 0L)
        {
            commitRoot(tx -> insertHandler(source, sourceSlot, taken.key(), left, tx));
        }
        return new KeyAmount(taken.key(), taken.amount() - left);
    }

    /* ======================== 3. S -> T ======================== */

    /**
     * <b>S → T（整容器 → 整容器）</b>：从模拟式外部源容器向事务式目标容器零重叠四步转移资源。
     *
     * @param source 模拟式外部源容器
     * @param target 事务式目标容器
     * @param key    请求转移的资源键（外部 S 不支持模糊匹配）
     * @param amount 期望转移的最大数量
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          @NotNull IStackHandler target,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, -1, target, -1, key, amount);
    }

    /**
     * <b>S → T（整容器 → 指定槽位）</b>：从模拟式外部源容器向事务式目标容器的指定槽位零重叠四步转移资源。
     *
     * @param source     模拟式外部源容器
     * @param target     事务式目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 等价于整容器）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          @NotNull IStackHandler target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, -1, target, targetSlot, key, amount);
    }

    /**
     * <b>S → T（指定槽位 → 整容器）</b>：从模拟式外部源容器的指定槽位向事务式目标容器零重叠四步转移资源。
     *
     * @param source     模拟式外部源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 等价于整容器）
     * @param target     事务式目标容器
     * @param key        期望从源槽位转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          int sourceSlot,
                                          @NotNull IStackHandler target,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, sourceSlot, target, -1, key, amount);
    }

    /**
     * <b>S → T（通用槽位/整容器）</b>：从模拟式外部源容器向事务式目标容器执行零重叠四步转移。
     * <p>
     * <b>执行流程：</b>
     * <ol>
     *     <li>模拟从外部源 S 提取，得到可提供量 {@code offered}（空源或不可提取槽仅 1 次模拟、零事务开销）；</li>
     *     <li>在独立根事务内模拟写入目标 T 并回滚，得到目标可接收量 {@code fits}；</li>
     *     <li>从外部源 S 真实提取最多 {@code fits}，并严格以实际取出的 {@code taken} 为准（防止源模拟偏高刷物）；</li>
     *     <li>在独立根事务内将 {@code taken} 写入目标 T 并提交；若仍有剩余 {@code left > 0}，
     *     则尝试回插回源 S（源 S 无独立 restore 接口，插不进则丢弃）。</li>
     * </ol>
     *
     * @param source     模拟式外部源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param target     事务式目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     * @throws IllegalStateException 若当前线程已存在未关闭的外层 {@link Tx}
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          int sourceSlot,
                                          @NotNull IStackHandler target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        if (key == null || key.isEmpty() || amount <= 0L)
            return EMPTY;
        if (!source.getTypeId().equals(key.getTypeId()))
            return new KeyAmount(key, 0L);

        long offered = extractWrapper(source, sourceSlot, key, amount, true);
        if (offered <= 0L)
            return new KeyAmount(key, 0L);

        long fits = simulateRootLong(tx -> {
            long left = insertHandler(target, targetSlot, key, offered, tx).amount();
            return Math.clamp(offered - left, 0L, offered);
        });
        if (fits <= 0L)
            return new KeyAmount(key, 0L);

        long taken = extractWrapper(source, sourceSlot, key, fits, false);
        if (taken <= 0L)
            return new KeyAmount(key, 0L);

        long left = commitRootLong(tx -> Math.clamp(insertHandler(target, targetSlot, key, taken, tx).amount(), 0L, taken));
        if (left > 0L)
        {
            insertWrapper(source, sourceSlot, key, left, false);
        }
        return new KeyAmount(key, taken - left);
    }

    /* ======================== 4. S -> S ======================== */

    /**
     * <b>S → S（整容器 → 整容器）</b>：在两个模拟式外部容器之间执行四步转移。
     *
     * @param source 模拟式外部源容器
     * @param target 模拟式外部目标容器
     * @param key    请求转移的资源键
     * @param amount 期望转移的最大数量
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, -1, target, -1, key, amount);
    }

    /**
     * <b>S → S（整容器 → 指定槽位）</b>：从模拟式外部源容器向目标容器的指定槽位执行四步转移。
     *
     * @param source     模拟式外部源容器
     * @param target     模拟式外部目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 等价于整容器）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, -1, target, targetSlot, key, amount);
    }

    /**
     * <b>S → S（指定槽位 → 整容器）</b>：从模拟式外部源容器的指定槽位向目标容器执行四步转移。
     *
     * @param source     模拟式外部源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 等价于整容器）
     * @param target     模拟式外部目标容器
     * @param key        期望从源槽位转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          int sourceSlot,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          IStackKey<?> key,
                                          long amount)
    {
        return move(source, sourceSlot, target, -1, key, amount);
    }

    /**
     * <b>S → S（通用槽位/整容器）</b>：在两个模拟式外部容器之间执行四步转移。
     * <p>
     * <b>执行流程：</b>
     * <ol>
     *     <li>模拟从源 S 提取，得到可提供量 {@code offered}；</li>
     *     <li>模拟向目标 S 写入，得到目标可接收量 {@code fits}；</li>
     *     <li>从源 S 真实提取最多 {@code fits}，严格以真实取出量 {@code taken} 为准（防止源模拟偏高刷物）；</li>
     *     <li>向目标 S 真实写入 {@code taken}；若目标模拟偏高导致剩余 {@code left > 0}，
     *     则尝试回插回源 S（插不进则丢弃）。</li>
     * </ol>
     *
     * @param source     模拟式外部源容器
     * @param sourceSlot 源槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param target     模拟式外部目标容器
     * @param targetSlot 目标槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        请求转移的资源键
     * @param amount     期望转移的最大数量
     * @return 实际转移的资源键与数量
     */
    public static @NotNull KeyAmount move(@NotNull IStackHandlerWrapper<?> source,
                                          int sourceSlot,
                                          @NotNull IStackHandlerWrapper<?> target,
                                          int targetSlot,
                                          IStackKey<?> key,
                                          long amount)
    {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        if (key == null || key.isEmpty() || amount <= 0L)
            return EMPTY;
        if (!source.getTypeId().equals(key.getTypeId()) || !target.getTypeId().equals(key.getTypeId()))
            return new KeyAmount(key, 0L);

        long offered = extractWrapper(source, sourceSlot, key, amount, true);
        if (offered <= 0L)
            return new KeyAmount(key, 0L);

        long fits = offered - insertWrapper(target, targetSlot, key, offered, true);
        if (fits <= 0L)
            return new KeyAmount(key, 0L);

        long taken = extractWrapper(source, sourceSlot, key, fits, false);
        if (taken <= 0L)
            return new KeyAmount(key, 0L);

        long left = insertWrapper(target, targetSlot, key, taken, false);
        if (left > 0L)
        {
            insertWrapper(source, sourceSlot, key, left, false);
        }
        return new KeyAmount(key, taken - left);
    }

    /* ======================== 内部原语适配 ======================== */

    /**
     * 事务容器（T）统一提取原语：根据 {@code sourceSlot} 分发到整容器提取或指定槽位提取。
     * <p>
     * 当 {@code sourceSlot >= 0} 时，会先核对槽位当前内容是否与 {@code key} 匹配（按 {@code fuzzy} 决定精确或模糊），
     * 避免底层按槽提取时误取到其他资源。
     *
     * @param source     事务式源容器
     * @param sourceSlot 槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        期望提取的资源键
     * @param amount     最大提取量
     * @param fuzzy      是否使用模糊匹配
     * @param tx         当前事务上下文
     * @return 实际提取到的资源键与数量（未取到时返回 {@link #EMPTY}）
     */
    private static KeyAmount extractHandler(IStackHandler source,
                                            int sourceSlot,
                                            IStackKey<?> key,
                                            long amount,
                                            boolean fuzzy,
                                            TxContext tx)
    {
        if (sourceSlot < 0)
        {
            return source.extract(key, amount, fuzzy, tx);
        }
        if (sourceSlot >= source.getSlots())
        {
            return EMPTY;
        }
        KeyAmount inSlot = source.getStackBySlot(sourceSlot);
        if (inSlot.isEmpty())
        {
            return EMPTY;
        }
        boolean matches = fuzzy ? inSlot.key().isSame(key) : inSlot.key().isSameTypeSameComponents(key);
        if (!matches)
        {
            return EMPTY;
        }
        return source.extract(sourceSlot, amount, tx);
    }

    /**
     * 事务容器（T）统一写入原语：根据 {@code targetSlot} 分发到整容器写入或指定槽位写入。
     *
     * @param target     事务式目标容器
     * @param targetSlot 槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key        要写入的资源键
     * @param amount     要写入的数量
     * @param tx         当前事务上下文
     * @return <b>未能写入的剩余量</b>（全部写入时数量为 0；槽位越界时原样返回 {@code amount}）
     */
    private static KeyAmount insertHandler(IStackHandler target,
                                           int targetSlot,
                                           IStackKey<?> key,
                                           long amount,
                                           TxContext tx)
    {
        if (targetSlot < 0)
        {
            return target.insert(key, amount, tx);
        }
        if (targetSlot >= target.getSlots())
        {
            return new KeyAmount(key, amount);
        }
        return target.insert(targetSlot, key, amount, tx);
    }

    /**
     * 模拟式外部容器（S）统一写入原语：将 {@code amount} 个 {@code key} 写入指定槽位或整容器。
     * <p>
     * <b>数量截断保护：</b>部分资源类型（如物品、流体）的堆叠对象内部数量为 {@code int}，
     * 本方法按 {@link IStackKey#getMaxStackObjectAmount()} 预先钳制本次发送量 {@code sent}，
     * 以 {@code accepted = sent - clampedLeft} 计算真实接收量并换算为相对 {@code amount} 的剩余量，
     * 防止大数请求下因堆叠截断而误算接收量。
     *
     * @param wrapper 模拟式外部容器
     * @param slot    槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key     要写入的资源键（类型 id 与 {@code wrapper} 不匹配时拒绝写入）
     * @param amount  期望写入的数量
     * @param sim     {@code true} 仅模拟，{@code false} 真实写入
     * @return <b>相对 {@code amount} 的未写入剩余量</b>（范围恒在 {@code [0, amount]}）
     */
    @SuppressWarnings({"unchecked", "deprecation"})
    private static long insertWrapper(IStackHandlerWrapper<?> wrapper,
                                      int slot,
                                      IStackKey<?> key,
                                      long amount,
                                      boolean sim)
    {
        if (amount <= 0L || key.isEmpty() || !wrapper.getTypeId().equals(key.getTypeId()))
            return amount;
        if (slot >= 0 && slot >= wrapper.getSlots())
            return amount;

        long sent = Math.min(amount, key.getMaxStackObjectAmount());
        if (sent <= 0L)
            return amount;

        Object stack = key.copyStackWithCount(sent);
        IStackHandlerWrapper<Object> raw = (IStackHandlerWrapper<Object>) wrapper;
        long rawLeft = slot >= 0 ? raw.insert(slot, stack, sim) : raw.insert(stack, sim);
        long clampedLeft = Math.clamp(rawLeft, 0L, sent);
        long accepted = sent - clampedLeft;
        return amount - accepted;
    }

    /**
     * 模拟式外部容器（S）统一提取原语：从指定槽位或整容器提取最多 {@code amount} 个 {@code key}。
     * <p>
     * 当 {@code slot >= 0} 时，会先读取 {@link IStackHandlerWrapper#getStackInSlot(int)} 校验槽内资源与 {@code key}
     * 精确一致后再提取；当 {@code slot < 0} 时，按 {@link IStackKey#getMaxStackObjectAmount()} 钳制请求量后
     * 执行整容器提取，并将结果钳制在合法区间内。
     *
     * @param wrapper 模拟式外部容器
     * @param slot    槽位索引（{@code < 0} 表示整容器，{@code >= 0} 表示指定槽位）
     * @param key     期望提取的资源键（精确匹配，不支持模糊）
     * @param amount  最大提取量
     * @param sim     {@code true} 仅模拟，{@code false} 真实提取
     * @return <b>实际提取到的数量</b>（范围恒在 {@code [0, amount]}）
     */
    @SuppressWarnings({"unchecked", "deprecation"})
    private static long extractWrapper(IStackHandlerWrapper<?> wrapper,
                                       int slot,
                                       IStackKey<?> key,
                                       long amount,
                                       boolean sim)
    {
        if (amount <= 0L || key.isEmpty() || !wrapper.getTypeId().equals(key.getTypeId()))
            return 0L;

        IStackHandlerWrapper<Object> raw = (IStackHandlerWrapper<Object>) wrapper;
        if (slot >= 0)
        {
            if (slot >= raw.getSlots())
                return 0L;
            KeyAmount inSlot = key.fromStackObject(raw.getStackInSlot(slot));
            if (inSlot == null || inSlot.isEmpty() || !inSlot.key().isSameTypeSameComponents(key))
                return 0L;
            long taken = raw.extract(slot, amount, sim);
            return Math.clamp(taken, 0L, amount);
        }

        long requested = Math.min(amount, key.getMaxStackObjectAmount());
        if (requested <= 0L)
            return 0L;
        Object stack = key.copyStackWithCount(requested);
        long taken = raw.extract(stack, sim);
        return Math.clamp(taken, 0L, requested);
    }

    /**
     * 在独立的根事务中执行只读试算并在返回前自动回滚。
     * 使用 {@link Tx#openRoot()} 而非嵌套事务，强制保证混合搬运不运行在未提交的外层事务内。
     */
    private static <R> R simulateRoot(Function<TxContext, R> action)
    {
        try (Tx tx = Tx.openRoot())
        {
            return action.apply(tx);
        }
    }

    /**
     * {@link #simulateRoot(Function)} 的无装箱 {@code long} 版本。
     */
    private static long simulateRootLong(ToLongFunction<TxContext> action)
    {
        try (Tx tx = Tx.openRoot())
        {
            return action.applyAsLong(tx);
        }
    }

    /**
     * 在独立的根事务中执行并立即提交，返回结果。
     * 提交完成后线程上不再持有活跃事务，确保后续对外部 S 的调用满足零重叠不变式。
     */
    private static <R> R commitRoot(Function<TxContext, R> action)
    {
        try (Tx tx = Tx.openRoot())
        {
            R result = action.apply(tx);
            tx.commit();
            return result;
        }
    }

    /**
     * {@link #commitRoot(Function)} 的无装箱 {@code long} 版本。
     */
    private static long commitRootLong(ToLongFunction<TxContext> action)
    {
        try (Tx tx = Tx.openRoot())
        {
            long result = action.applyAsLong(tx);
            tx.commit();
            return result;
        }
    }
}

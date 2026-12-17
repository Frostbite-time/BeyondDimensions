package com.wintercogs.beyonddimensions.integration;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface BDIntegrationModule
{
    String modId();

    /**
     * 模组版本的范围，Maven 写法，如 "[6.0.0,)"；为空时不限版本。版本不在范围内时不加载这个模块
     */
    String versionRange() default "";

    /**
     * 该模块依赖的其他联动模块 modid（例如桥接模块依赖两个主联动模块）。
     * 任一依赖未安装或被启动开关禁用时，本模块也会自动跳过加载。
     */
    String[] requires() default {};
}

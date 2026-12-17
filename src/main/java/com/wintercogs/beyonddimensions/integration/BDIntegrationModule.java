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
     * 该模块依赖的其他联动模块 modid（例如桥接模块依赖两个主联动模块）。
     * 任一依赖未安装或被启动开关禁用时，本模块也会自动跳过加载。
     */
    String[] requires() default {};
}

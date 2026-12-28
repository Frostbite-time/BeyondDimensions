package com.wintercogs.beyonddimensions.integration;

import java.util.List;

public record ModuleSpec(String modId, List<String> requires, String implClassName)
{
    public ModuleSpec
    {
        requires = requires == null ? List.of() : List.copyOf(requires);
    }

    public ModuleSpec(String modId, String implClassName)
    {
        this(modId, List.of(), implClassName);
    }
}

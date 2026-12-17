package com.wintercogs.beyonddimensions.integration;

import java.util.List;

public record ModuleSpec(String modId, String versionRange, List<String> requires, String implClassName)
{
    public ModuleSpec
    {
        versionRange = versionRange == null ? "" : versionRange;
        requires = requires == null ? List.of() : List.copyOf(requires);
    }

    public ModuleSpec(String modId, String versionRange, String implClassName)
    {
        this(modId, versionRange, List.of(), implClassName);
    }
}

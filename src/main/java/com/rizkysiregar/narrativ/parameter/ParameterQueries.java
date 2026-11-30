package com.rizkysiregar.narrativ.parameter;

import java.util.Map;

/** How other modules read app parameters (docs/modulith-migration.md, D31). */
public interface ParameterQueries {

    /** The key → value pairs of every parameter whose key starts with {@code prefix}. */
    Map<String, String> valuesByKeyPrefix(String prefix);
}

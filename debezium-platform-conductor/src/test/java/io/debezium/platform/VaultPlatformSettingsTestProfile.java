/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform;

import java.util.HashMap;
import java.util.Map;

/**
 * As {@link VaultEnabledPipelineTestProfile}, with references where the chart puts the
 * credentials of the offset store and of the schema history: in the settings of the conductor
 * itself, which every pipeline gets.
 *
 * <p>The chart sets them as environment variables of the conductor. A test cannot set a variable
 * of its own process, so they are given as properties of the same names: the expressions of
 * {@code application.yml} that read them, and expand what they find, do not tell the two apart.
 */
public class VaultPlatformSettingsTestProfile extends VaultEnabledPipelineTestProfile {

    public static final String OFFSET_VAULT = "offset-store";
    public static final String SCHEMA_HISTORY_VAULT = "history-store";

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("OFFSET_JDBC_USERNAME", "${vault::" + OFFSET_VAULT + "/username}");
        overrides.put("OFFSET_JDBC_PASSWORD", "${vault::" + OFFSET_VAULT + "/password}");
        overrides.put("SCHEMA_HISTORY_JDBC_USERNAME", "${vault::" + SCHEMA_HISTORY_VAULT + "/username}");
        overrides.put("SCHEMA_HISTORY_JDBC_PASSWORD", "${vault::" + SCHEMA_HISTORY_VAULT + "/password}");
        overrides.put("quarkus.oras.devservices.base-port", "25010");
        return overrides;
    }
}

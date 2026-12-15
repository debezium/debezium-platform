/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform;

import java.util.HashMap;
import java.util.Map;

/**
 * As {@link VaultEnabledTestProfile}, and the platform set up to read the secret store itself.
 * The tests put a secret store of their own in place of the real client.
 */
public class VaultDesignTimeTestProfile extends VaultEnabledTestProfile {

    public static final String LOG_FILE = "target/vault-design-time.log";

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("pipeline.vault.design-time.enabled", "true");
        overrides.put("pipeline.vault.design-time.auth-role", "conductor");
        overrides.put("quarkus.oras.devservices.base-port", "25011");
        // A second place the log goes to, beside the console: what a check writes must reach
        // neither with its text.
        overrides.put("quarkus.log.file.enable", "true");
        overrides.put("quarkus.log.file.path", LOG_FILE);
        return overrides;
    }
}

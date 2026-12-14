/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform;

import java.util.HashMap;
import java.util.Map;

/**
 * IAM off, and the vault integration switched on with the settings of the design's example.
 */
public class VaultEnabledTestProfile extends MinimalDevServicesTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("pipeline.vault.enabled", "true");
        overrides.put("pipeline.vault.address", "http://openbao.openbao.svc.cluster.local:8200");
        overrides.put("pipeline.vault.auth-role", "pipeline");
        overrides.put("quarkus.oras.devservices.base-port", "25008");
        return overrides;
    }
}

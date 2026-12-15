/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform;

import java.util.HashMap;
import java.util.Map;

/**
 * IAM on, and the vault integration switched on with the settings of the design's example.
 */
public class VaultEnabledIamTestProfile extends IamEnabledTestProfile {

    public static final String ADDRESS = "http://openbao.openbao.svc.cluster.local:8200";
    public static final String AUTH_ROLE = "pipeline";
    public static final String AUTH_MOUNT = "kubernetes-test";
    public static final String AUDIENCE = "openbao-test";

    @Override
    public Map<String, String> getConfigOverrides() {
        Map<String, String> overrides = new HashMap<>(super.getConfigOverrides());
        overrides.put("pipeline.vault.enabled", "true");
        overrides.put("pipeline.vault.address", ADDRESS);
        overrides.put("pipeline.vault.auth-role", AUTH_ROLE);
        overrides.put("pipeline.vault.auth-mount", AUTH_MOUNT);
        overrides.put("pipeline.vault.audience", AUDIENCE);
        return overrides;
    }
}

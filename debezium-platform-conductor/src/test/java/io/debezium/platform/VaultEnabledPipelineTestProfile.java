/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

/**
 * The vault integration switched on, with everything a pipeline needs to go from the API to its
 * deployment: unlike {@link VaultEnabledTestProfile}, the watcher that consumes the outbox events
 * is running.
 */
public class VaultEnabledPipelineTestProfile implements QuarkusTestProfile {

    @Override
    public String getConfigProfile() {
        return "test";
    }

    @Override
    public Map<String, String> getConfigOverrides() {
        return Map.of(
                "pipeline.vault.enabled", "true",
                "pipeline.vault.address", "http://openbao.openbao.svc.cluster.local:8200",
                "pipeline.vault.auth-role", "pipeline",
                "quarkus.oras.devservices.base-port", "25009");
    }
}

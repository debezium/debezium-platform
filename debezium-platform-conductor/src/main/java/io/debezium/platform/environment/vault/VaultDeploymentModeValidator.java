/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import io.debezium.platform.config.PipelineConfigGroup;
import io.quarkus.runtime.StartupEvent;

@ApplicationScoped
public class VaultDeploymentModeValidator {

    private final PipelineConfigGroup pipelineConfig;

    public VaultDeploymentModeValidator(PipelineConfigGroup pipelineConfig) {
        this.pipelineConfig = pipelineConfig;
    }

    void onStart(@Observes StartupEvent event) {
        if ("host".equals(pipelineConfig.deploymentMode()) && pipelineConfig.vault().enabled()) {
            throw new IllegalStateException("Vault integration is not supported in host deployment mode "
                    + "(pipeline.deployment.mode=host). Set pipeline.vault.enabled=false or use operator deployment mode. "
                    + "DDD-67 excludes host-mode token distribution.");
        }
    }
}

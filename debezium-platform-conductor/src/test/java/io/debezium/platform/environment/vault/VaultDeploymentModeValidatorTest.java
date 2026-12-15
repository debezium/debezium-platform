/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.VaultConfigGroup;

class VaultDeploymentModeValidatorTest {

    @Test
    void shouldRefuseHostModeWithVaultsEnabled() {
        VaultDeploymentModeValidator validator = validator("host", true);

        assertThatThrownBy(() -> validator.onStart(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Vault integration is not supported in host deployment mode")
                .hasMessageContaining("pipeline.vault.enabled=false");
    }

    @Test
    void shouldAllowOperatorModeWithVaultsEnabled() {
        VaultDeploymentModeValidator validator = validator("operator", true);

        assertThatCode(() -> validator.onStart(null)).doesNotThrowAnyException();
    }

    @Test
    void shouldAllowHostModeWithVaultsDisabled() {
        VaultDeploymentModeValidator validator = validator("host", false);

        assertThatCode(() -> validator.onStart(null)).doesNotThrowAnyException();
    }

    private static VaultDeploymentModeValidator validator(String deploymentMode, boolean vaultsEnabled) {
        PipelineConfigGroup pipelineConfig = mock(PipelineConfigGroup.class);
        VaultConfigGroup vaultConfig = mock(VaultConfigGroup.class);
        when(pipelineConfig.deploymentMode()).thenReturn(deploymentMode);
        when(pipelineConfig.vault()).thenReturn(vaultConfig);
        when(vaultConfig.enabled()).thenReturn(vaultsEnabled);
        return new VaultDeploymentModeValidator(pipelineConfig);
    }
}

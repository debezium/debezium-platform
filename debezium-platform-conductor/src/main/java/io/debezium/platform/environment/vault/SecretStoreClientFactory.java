/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.nio.file.Path;

import jakarta.enterprise.context.ApplicationScoped;

import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.VaultConfigGroup;

/**
 * Opens a session with the secret store under the identity of the platform itself.
 * <p>
 * A session is opened for one check and closed when the check is over. Nothing is kept
 * between two checks, neither the token of the store nor what was read with it.
 * </p>
 */
@ApplicationScoped
public class SecretStoreClientFactory {

    private final VaultConfigGroup config;

    public SecretStoreClientFactory(PipelineConfigGroup pipelineConfig) {
        this.config = pipelineConfig.vault();
    }

    /**
     * Whether the platform is set up to read the secret store.
     */
    public boolean available() {
        return config.enabled() && config.designTime().enabled();
    }

    /**
     * @return a session that the caller closes
     * @throws SecretStoreException when the address of the store or the role of the platform is
     *             not set
     */
    public SecretStoreClient open() {
        String address = config.address().filter(value -> !value.isBlank())
                .orElseThrow(() -> new SecretStoreException("The address of the secret store is not set (pipeline.vault.address)."));
        String role = config.designTime().authRole().filter(value -> !value.isBlank())
                .orElseThrow(() -> new SecretStoreException(
                        "The role the platform logs in to the secret store with is not set (pipeline.vault.design-time.auth-role)."));

        return new OpenBaoClient(address, config.authMount(), role, Path.of(config.designTime().tokenPath()));
    }
}

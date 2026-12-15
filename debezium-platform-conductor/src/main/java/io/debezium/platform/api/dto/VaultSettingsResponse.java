/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api.dto;

/**
 * The settings every vault shares, for a client that has to show them: whether the feature is on,
 * and what an administrator needs to write the secret store's side (the store a path is relative
 * to, the role pipelines log in with and the mount they log in at, the audience of their token).
 * Nothing here is a secret.
 */
public record VaultSettingsResponse(
        boolean enabled,
        String address,
        String authRole,
        String authMount,
        String audience,
        DesignTime designTime) {

    /**
     * Whether the platform itself reads the secret store to check a connection that holds
     * references, and the role it logs in with. The store binds that role to the service account
     * of the platform; it is not the role of the pipelines.
     */
    public record DesignTime(boolean enabled, String authRole) {
    }
}

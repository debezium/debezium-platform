/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.config;

import java.util.Optional;

import io.smallrye.config.WithDefault;
import io.smallrye.config.WithName;

/**
 * What every vault of a platform instance shares: whether pipelines resolve their credentials
 * from an external secret store at all, where that store is, and how a pipeline pod proves who
 * it is. What differs per vault, its name and its path, is on the vault itself.
 */
public interface VaultConfigGroup {

    /**
     * Whether pipelines are deployed with the coordinates of the vaults they are bound to. Off by
     * default: nothing about a pipeline changes until it is switched on.
     */
    @WithDefault("false")
    boolean enabled();

    /**
     * The address of the secret store as a pipeline pod reaches it.
     */
    Optional<String> address();

    /**
     * The role of the secret store's Kubernetes authentication that pipeline pods log in with.
     */
    @WithName("auth-role")
    Optional<String> authRole();

    /**
     * Where the secret store mounts the Kubernetes authentication of this cluster: pipelines log
     * in at {@code auth/<mount>/login}. A store that serves several clusters has one mount per
     * cluster, each under its own name.
     */
    @WithName("auth-mount")
    @WithDefault("kubernetes")
    String authMount();

    /**
     * The audience of the service account token a pipeline pod presents to the secret store. A
     * token for this audience is of no use against the Kubernetes API.
     */
    @WithDefault("openbao")
    String audience();

    /**
     * The lifetime of that token. The kubelet replaces it before it expires.
     */
    @WithName("token-expiration-seconds")
    @WithDefault("600")
    int tokenExpirationSeconds();

    /**
     * How the platform itself reads the secret store, for the time of one check.
     */
    @WithName("design-time")
    DesignTime designTime();

    /**
     * The identity of the platform towards the secret store. It is used to check a connection
     * that holds vault references, to list the collections behind it and to check a signal
     * collection, and for nothing else: a pipeline always logs in with its own identity.
     * <p>
     * The address, the login mount and the audience are those of the pipelines. The role is
     * another one: the secret store binds it to the service account of the platform, by name,
     * and gives it a policy of its own.
     * </p>
     */
    interface DesignTime {

        /**
         * Whether the platform reads the secret store at all. Off by default: a connection that
         * holds references is then saved without being checked.
         */
        @WithDefault("false")
        boolean enabled();

        /**
         * The role of the secret store's Kubernetes authentication that the platform logs in
         * with.
         */
        @WithName("auth-role")
        Optional<String> authRole();

        /**
         * The file that holds the service account token the platform presents at login: a
         * projected token of the platform's own pod, for the audience of the secret store.
         */
        @WithName("token-path")
        @WithDefault("/var/run/secrets/debezium/openbao/token")
        String tokenPath();
    }
}

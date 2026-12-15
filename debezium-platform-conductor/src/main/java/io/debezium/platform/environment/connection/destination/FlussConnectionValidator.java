/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.destination;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.ConnectionConfigUtils;
import io.debezium.platform.environment.connection.ConnectionValidator;
import io.debezium.util.Strings;

/**
 * Implementation of {@link ConnectionValidator} for Apache Fluss Sink connections.
 * <p>
 * Validates the connection configuration only: required properties must be present.
 * No connection is made to the Fluss cluster.
 * </p>
 */
@Named("FLUSS")
@ApplicationScoped
public class FlussConnectionValidator implements ConnectionValidator {

    private static final String BOOTSTRAP_SERVERS = "bootstrap.servers";
    private static final String DEFAULT_DATABASE = "default.database";

    @Override
    public ConnectionValidationResult validate(Connection connectionConfig) {
        if (connectionConfig == null) {
            return ConnectionValidationResult.failed("Connection configuration cannot be null");
        }

        Map<String, Object> config = connectionConfig.getConfig();
        String bootstrapServers = ConnectionConfigUtils.getString(config, BOOTSTRAP_SERVERS);
        if (Strings.isNullOrBlank(bootstrapServers)) {
            return ConnectionValidationResult.failed("Bootstrap servers must be specified for Fluss connection");
        }

        String defaultDatabase = ConnectionConfigUtils.getString(config, DEFAULT_DATABASE);
        if (Strings.isNullOrBlank(defaultDatabase)) {
            return ConnectionValidationResult.failed("Default database must be specified for Fluss connection");
        }

        return ConnectionValidationResult.successful();
    }
}

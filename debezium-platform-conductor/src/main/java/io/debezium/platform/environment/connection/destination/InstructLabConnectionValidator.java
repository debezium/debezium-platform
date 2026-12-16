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
 * Implementation of {@link ConnectionValidator} for InstructLab Sink connections.
 * <p>
 * Validates the connection configuration only: required properties must be present, including
 * the {@code question}, {@code answer} and {@code domain} mappings of every listed taxonomy.
 * The taxonomy directory is not accessed: the sink writes to the local filesystem of the pipeline
 * pod, which the conductor cannot reach, so there is nothing to connect to from here.
 * </p>
 */
@Named("INSTRUCTLAB")
@ApplicationScoped
public class InstructLabConnectionValidator implements ConnectionValidator {

    private static final String TAXONOMY_BASE_PATH = "taxonomy.base.path";
    private static final String TAXONOMIES = "taxonomies";
    private static final String TAXONOMY_PROPERTY_FORMAT = "taxonomy.%s.%s";
    private static final String[] REQUIRED_TAXONOMY_PROPERTIES = { "question", "answer", "domain" };

    @Override
    public ConnectionValidationResult validate(Connection connectionConfig) {
        if (connectionConfig == null) {
            return ConnectionValidationResult.failed("Connection configuration cannot be null");
        }

        Map<String, Object> config = connectionConfig.getConfig();
        String basePath = ConnectionConfigUtils.getString(config, TAXONOMY_BASE_PATH);
        if (Strings.isNullOrBlank(basePath)) {
            return ConnectionValidationResult.failed("Taxonomy base path must be specified for InstructLab connection");
        }

        String taxonomies = ConnectionConfigUtils.getString(config, TAXONOMIES);
        if (Strings.isNullOrBlank(taxonomies)) {
            return ConnectionValidationResult.failed("Taxonomies must be specified for InstructLab connection");
        }

        for (String taxonomy : taxonomies.split(",", -1)) {
            String name = taxonomy.trim();
            if (name.isEmpty()) {
                return ConnectionValidationResult.failed("Taxonomies must not contain empty names for InstructLab connection");
            }
            for (String property : REQUIRED_TAXONOMY_PROPERTIES) {
                String key = TAXONOMY_PROPERTY_FORMAT.formatted(name, property);
                if (Strings.isNullOrBlank(ConnectionConfigUtils.getString(config, key))) {
                    return ConnectionValidationResult.failed("Property '" + key + "' must be specified for InstructLab connection");
                }
            }
        }

        return ConnectionValidationResult.successful();
    }
}

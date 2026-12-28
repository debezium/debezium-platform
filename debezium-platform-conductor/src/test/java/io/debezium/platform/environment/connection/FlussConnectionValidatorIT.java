/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.debezium.platform.MinimalDevServicesTestProfile;
import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.destination.FlussConnectionValidator;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(MinimalDevServicesTestProfile.class)
@QuarkusTestResource(value = FlussTestResource.class, restrictToAnnotatedClass = true)
public class FlussConnectionValidatorIT {

    private FlussConnectionValidator validator;

    @BeforeEach
    void setUp() {
        validator = new FlussConnectionValidator(60);
    }

    @Test
    public void shouldValidateWithValidConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", FlussTestResource.getBootstrapServers());
        config.put("default.database", FlussTestResource.DATABASE);
        Connection connection = new TestConnectionView(ConnectionEntity.Type.FLUSS, config);
        ConnectionValidationResult result = validator.validate(connection);
        assertTrue(result.valid(), result.message());
    }

    @Test
    public void shouldFailValidationWhenDatabaseDoesNotExist() {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", FlussTestResource.getBootstrapServers());
        config.put("default.database", "missing_database");
        Connection connection = new TestConnectionView(ConnectionEntity.Type.FLUSS, config);
        ConnectionValidationResult result = validator.validate(connection);
        assertFalse(result.valid());
    }

    @Test
    public void shouldFailValidationWithInvalidConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("bootstrap.servers", "localhost:1");
        config.put("default.database", FlussTestResource.DATABASE);
        Connection connection = new TestConnectionView(ConnectionEntity.Type.FLUSS, config);
        ConnectionValidationResult result = new FlussConnectionValidator(2).validate(connection);
        assertFalse(result.valid());
    }
}

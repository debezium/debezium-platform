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
import io.debezium.platform.environment.connection.destination.SnsConnectionValidator;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(MinimalDevServicesTestProfile.class)
@QuarkusTestResource(value = SnsTestResource.class, restrictToAnnotatedClass = true)
public class SnsConnectionValidatorIT {

    private SnsConnectionValidator validator;

    @BeforeEach
    void setUp() {
        validator = new SnsConnectionValidator(60);
    }

    private Map<String, Object> baseConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("endpoint", SnsTestResource.getEndpoint());
        config.put("region", SnsTestResource.getRegion());
        return config;
    }

    @Test
    public void shouldValidateWithValidConfig() {
        Map<String, Object> config = baseConfig();
        config.put("topic.arn", SnsTestResource.getTopicArn());
        Connection connection = new TestConnectionView(ConnectionEntity.Type.SNS, config);
        ConnectionValidationResult result = validator.validate(connection);
        assertTrue(result.valid(), result.message());
    }

    @Test
    public void shouldValidateWithTopicArnPrefix() {
        Map<String, Object> config = baseConfig();
        config.put("topic.arn.prefix", "arn:aws:sns:" + SnsTestResource.getRegion() + ":000000000000:");
        Connection connection = new TestConnectionView(ConnectionEntity.Type.SNS, config);
        ConnectionValidationResult result = validator.validate(connection);
        assertTrue(result.valid(), result.message());
    }

    @Test
    public void shouldFailValidationWhenTopicDoesNotExist() {
        Map<String, Object> config = baseConfig();
        config.put("topic.arn", "arn:aws:sns:" + SnsTestResource.getRegion() + ":000000000000:missing-topic");
        Connection connection = new TestConnectionView(ConnectionEntity.Type.SNS, config);
        ConnectionValidationResult result = validator.validate(connection);
        assertFalse(result.valid());
    }

    @Test
    public void shouldFailValidationWithInvalidConfig() {
        Map<String, Object> config = baseConfig();
        config.put("endpoint", "http://localhost:1");
        config.put("topic.arn", SnsTestResource.getTopicArn());
        Connection connection = new TestConnectionView(ConnectionEntity.Type.SNS, config);
        ConnectionValidationResult result = new SnsConnectionValidator(2).validate(connection);
        assertFalse(result.valid());
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.debezium.doc.FixFor;
import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.environment.connection.destination.SnsConnectionValidator;

/**
 * Unit tests for {@link SnsConnectionValidator}. They cover the configuration checks and the
 * unreachable-endpoint failure; the success path against SNS is covered by
 * {@code SnsConnectionValidatorIT}.
 */
class SnsConnectionValidatorTest {

    private final SnsConnectionValidator validator = new SnsConnectionValidator(2);

    private ConnectionValidationResult validate(Map<String, Object> config) {
        return validator.validate(new TestConnectionView(ConnectionEntity.Type.SNS, config));
    }

    private static Map<String, Object> with(Map<String, Object> base, String key, Object value) {
        Map<String, Object> config = new HashMap<>(base);
        config.put(key, value);
        return config;
    }

    private static Map<String, Object> without(Map<String, Object> base, String key) {
        Map<String, Object> config = new HashMap<>(base);
        config.remove(key);
        return config;
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenConnectionIsNull() {
        ConnectionValidationResult result = validator.validate(null);

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("cannot be null");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenEndpointIsUnreachable() {
        // Static credentials keep the default provider chain from probing the instance metadata service
        String accessKey = System.getProperty("aws.accessKeyId");
        String secretKey = System.getProperty("aws.secretAccessKey");
        System.setProperty("aws.accessKeyId", "test");
        System.setProperty("aws.secretAccessKey", "test");
        try {
            ConnectionValidationResult result = validate(with(VALID, "endpoint", "http://localhost:1"));

            assertThat(result.valid()).isFalse();
            assertThat(result.message()).startsWith("SNS connection error");
        }
        finally {
            restore("aws.accessKeyId", accessKey);
            restore("aws.secretAccessKey", secretKey);
        }
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        }
        else {
            System.setProperty(key, value);
        }
    }

    private static final Map<String, Object> VALID = Map.of("region", "eu-west-1", "topic.arn", "arn:aws:sns:eu-west-1:123456789012:orders");

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenRegionIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "region"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Region must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenRegionIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "region", "  "));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Region must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTopicArnAndPrefixAreMissing() {
        ConnectionValidationResult result = validate(without(VALID, "topic.arn"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Topic ARN");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTopicArnIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "topic.arn", ""));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Topic ARN");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTopicArnIsMalformed() {
        ConnectionValidationResult result = validate(with(VALID, "topic.arn", "orders"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("must start with");
    }
}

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
 * Unit tests for {@link SnsConnectionValidator}. The validator only checks the configuration, so no
 * external service is required.
 */
class SnsConnectionValidatorTest {

    private final SnsConnectionValidator validator = new SnsConnectionValidator();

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
    void shouldSucceedWithValidConfig() {
        assertThat(validate(VALID).valid()).isTrue();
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

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldSucceedWithTopicArnPrefixOnly() {
        Map<String, Object> config = without(VALID, "topic.arn");
        config.put("topic.arn.prefix", "arn:aws:sns:eu-west-1:123456789012:");

        assertThat(validate(config).valid()).isTrue();
    }
}

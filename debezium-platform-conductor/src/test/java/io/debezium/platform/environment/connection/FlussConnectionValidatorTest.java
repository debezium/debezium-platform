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
import io.debezium.platform.environment.connection.destination.FlussConnectionValidator;

/**
 * Unit tests for {@link FlussConnectionValidator}. They cover the configuration checks and the
 * unreachable-cluster failure; the success path against a real cluster is covered by
 * {@code FlussConnectionValidatorIT}.
 */
class FlussConnectionValidatorTest {

    private final FlussConnectionValidator validator = new FlussConnectionValidator(2);

    private ConnectionValidationResult validate(Map<String, Object> config) {
        return validator.validate(new TestConnectionView(ConnectionEntity.Type.FLUSS, config));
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
    void shouldFailWhenClusterIsUnreachable() {
        ConnectionValidationResult result = validate(with(VALID, "bootstrap.servers", "localhost:1"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).startsWith("Fluss connection error");
    }

    private static final Map<String, Object> VALID = Map.of("bootstrap.servers", "localhost:9123", "default.database", "inventory");

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenBootstrapServersIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "bootstrap.servers"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Bootstrap servers must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenBootstrapServersIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "bootstrap.servers", " "));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Bootstrap servers must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenDefaultDatabaseIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "default.database"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Default database must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenDefaultDatabaseIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "default.database", ""));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Default database must be specified");
    }
}

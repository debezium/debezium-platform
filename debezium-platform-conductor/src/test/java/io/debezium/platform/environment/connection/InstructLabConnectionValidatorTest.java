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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.debezium.doc.FixFor;
import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.environment.connection.destination.InstructLabConnectionValidator;

/**
 * Unit tests for {@link InstructLabConnectionValidator}. The validator only checks the configuration, so no
 * external service is required.
 */
class InstructLabConnectionValidatorTest {

    private final InstructLabConnectionValidator validator = new InstructLabConnectionValidator();

    private ConnectionValidationResult validate(Map<String, Object> config) {
        return validator.validate(new TestConnectionView(ConnectionEntity.Type.INSTRUCTLAB, config));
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

    private static final Map<String, Object> VALID = Map.of(
            "taxonomy.base.path", "/data/taxonomy",
            "taxonomies", "faq, docs",
            "taxonomy.faq.question", "value:question",
            "taxonomy.faq.answer", "value:answer",
            "taxonomy.faq.domain", "knowledge/faq",
            "taxonomy.docs.question", "value:title",
            "taxonomy.docs.answer", "value:body",
            "taxonomy.docs.domain", "knowledge/docs");

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenBasePathIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "taxonomy.base.path"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Taxonomy base path must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenBasePathIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "taxonomy.base.path", " "));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Taxonomy base path must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomiesIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "taxonomies"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Taxonomies must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomiesIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "taxonomies", ""));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Taxonomies must be specified");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomiesContainsEmptyName() {
        ConnectionValidationResult result = validate(with(VALID, "taxonomies", "faq,,docs"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("empty names");
    }

    @ParameterizedTest
    @ValueSource(strings = { ",", "faq," })
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomiesHasOnlyDelimitersOrTrailingEmptyName(String taxonomies) {
        ConnectionValidationResult result = validate(with(VALID, "taxonomies", taxonomies));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("empty names");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomyQuestionIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "taxonomy.docs.question"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("taxonomy.docs.question");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomyAnswerIsBlank() {
        ConnectionValidationResult result = validate(with(VALID, "taxonomy.faq.answer", " "));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("taxonomy.faq.answer");
    }

    @Test
    @FixFor("debezium/dbz#2106")
    void shouldFailWhenTaxonomyDomainIsMissing() {
        ConnectionValidationResult result = validate(without(VALID, "taxonomy.faq.domain"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("taxonomy.faq.domain");
    }
}

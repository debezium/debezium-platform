/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.data.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import io.debezium.doc.FixFor;

class ConnectionEntityTypeTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * The UI sends the upper-cased Debezium Server sink name (e.g. {@code io.debezium.server.fluss...} becomes {@code FLUSS}).
     */
    @ParameterizedTest
    @CsvSource({
            "FLUSS, FLUSS",
            "INSTRUCTLAB, INSTRUCTLAB",
            "SNS, SNS"
    })
    @FixFor("debezium/dbz#2106")
    void shouldDeserializeNewDestinationTypes(String wireValue, ConnectionEntity.Type expected) throws Exception {
        var type = objectMapper.readValue("\"" + wireValue + "\"", ConnectionEntity.Type.class);

        assertThat(type).isEqualTo(expected);
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.watcher.events;

import java.time.Instant;

import io.debezium.platform.domain.views.flat.PipelineFlat;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

public final class PipelineEvent extends AbstractEvent {

    private static final String AGGREGATE_TYPE = "pipeline";

    private PipelineEvent(String aggregateId, EventType type, Instant timestamp, JsonNode payload) {
        super(AGGREGATE_TYPE, aggregateId, type, timestamp, payload);
    }

    public static PipelineEvent update(PipelineFlat pipeline, ObjectMapper objectMapper) {
        var payload = objectMapper.valueToTree(pipeline);
        return new PipelineEvent(pipeline.getId().toString(), EventType.UPDATE, Instant.now(), payload);
    }

    public static PipelineEvent delete(Long id) {
        return new PipelineEvent(id.toString(), EventType.DELETE, Instant.now(), null);
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import java.util.LinkedHashMap;
import java.util.Map;

import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.views.Connection;

/**
 * A connection whose configuration holds the values of its references, for one check. It is a
 * plain object, not a view of the database: it cannot be saved, and it is never returned.
 */
final class ResolvedConnection implements Connection {

    private final Long id;
    private final String name;
    private final String description;
    private final ConnectionEntity.Type type;
    private final Map<String, Object> config;

    ResolvedConnection(Connection written, Map<String, Object> config) {
        this.id = written.getId();
        this.name = written.getName();
        this.description = written.getDescription();
        this.type = written.getType();
        // A copy that can be changed: some checks work on the map they are given.
        this.config = new LinkedHashMap<>(config);
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String getDescription() {
        return description;
    }

    @Override
    public ConnectionEntity.Type getType() {
        return type;
    }

    @Override
    public Map<String, Object> getConfig() {
        return config;
    }

    @Override
    public void setName(String name) {
        throw readOnly();
    }

    @Override
    public void setDescription(String description) {
        throw readOnly();
    }

    @Override
    public void setType(ConnectionEntity.Type type) {
        throw readOnly();
    }

    @Override
    public void setConfig(Map<String, Object> config) {
        throw readOnly();
    }

    /**
     * Without the configuration: this object ends up in a log line more easily than a view does.
     */
    @Override
    public String toString() {
        return "ResolvedConnection[id=" + id + ", name=" + name + ", type=" + type + "]";
    }

    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("A connection resolved for a check is not changed.");
    }
}

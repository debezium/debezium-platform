/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.data.model;

import java.util.ArrayList;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.validation.constraints.NotEmpty;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * A reference to credentials kept in an external secret store. The record says where they are
 * and which keys they serve; it never holds a value.
 */
@Entity(name = "vault")
public class VaultEntity {
    @Id
    @GeneratedValue
    private Long id;
    @NotEmpty
    @Column(unique = true, nullable = false)
    private String name;
    private String description;
    /**
     * Where a pipeline reads the credentials in the secret store.
     */
    @NotEmpty
    private String path;
    /**
     * Where the conductor reads credentials for validation and discovery, when that differs from
     * {@link #path}. Never sent to a pipeline.
     */
    @Column(name = "design_time_path")
    private String designTimePath;
    /**
     * The key names a reference to this vault may use.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> items = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getDesignTimePath() {
        return designTimePath;
    }

    public void setDesignTimePath(String designTimePath) {
        this.designTimePath = designTimePath;
    }

    public List<String> getItems() {
        return items;
    }

    public void setItems(List<String> items) {
        this.items = items;
    }
}

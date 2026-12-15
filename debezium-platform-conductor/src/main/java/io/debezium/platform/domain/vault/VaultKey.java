/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

/**
 * What a {@code ${vault::<vault>/<key>}} expression points at: a vault of the catalog and one of
 * its keys.
 */
public record VaultKey(String vault, String key) {

    /**
     * The expression as a user writes it in a configuration value.
     */
    public String expression() {
        return "${vault::" + vault + "/" + key + "}";
    }
}

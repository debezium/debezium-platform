/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.config;

import io.smallrye.config.SecretKeysHandler;

/**
 * Keeps a {@code ${vault::<vault>/<key>}} expression in the configuration of the conductor as it
 * is written.
 *
 * <p>The settings of the offset store and of the schema history may hold such a reference (the
 * {@code OFFSET_JDBC_PASSWORD} variable set by the chart, for example). The conductor does not
 * resolve it: it copies the setting into the resource of every pipeline, and the pod of the
 * pipeline resolves the reference when it starts. But the configuration of the conductor expands
 * expressions when a setting is read, and {@code <name>::} asks for a handler of that name. Without
 * one, the conductor does not start. This handler answers with the expression itself.
 *
 * <p>The configuration has no way to limit a handler to some settings: this one acts on every
 * setting of the conductor. A reference in a setting the conductor uses itself, the password of
 * its own database for example, is kept as text too, and fails where that text is used.
 */
public class VaultReferenceKeysHandler implements SecretKeysHandler {

    public static final String NAME = "vault";

    @Override
    public String decode(String secret) {
        return "${" + NAME + "::" + secret + "}";
    }

    @Override
    public String getName() {
        return NAME;
    }
}

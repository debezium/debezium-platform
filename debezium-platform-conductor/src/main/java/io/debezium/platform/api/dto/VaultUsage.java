/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api.dto;

import java.util.List;

/**
 * The sources, destinations, transforms and connections whose configuration refers to a vault.
 * The platform derives it from the references; a client cannot set it.
 * <p>
 * {@code platformSettings} is true when the settings of the platform for the offset store or the
 * schema history refer to the vault. Nothing is bound to it then, and every pipeline uses it.
 */
public record VaultUsage(
        List<NamedRef> sources,
        List<NamedRef> destinations,
        List<NamedRef> transforms,
        List<NamedRef> connections,
        boolean platformSettings) {
}

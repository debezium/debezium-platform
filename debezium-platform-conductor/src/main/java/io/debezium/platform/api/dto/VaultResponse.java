/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api.dto;

import java.util.List;

/**
 * A vault as the API returns it. {@code items} are key names: no secret value is stored by the
 * platform, so none can be returned. {@code usedBy} is read-only: it lists what is bound to the
 * vault, which is also what keeps it from being renamed or deleted.
 */
public record VaultResponse(
        Long id,
        String name,
        String description,
        String path,
        String designTimePath,
        List<String> items,
        VaultUsage usedBy) {
}

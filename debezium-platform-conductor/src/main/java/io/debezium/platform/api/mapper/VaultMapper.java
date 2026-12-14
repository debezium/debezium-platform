/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

import io.debezium.platform.api.dto.VaultRequest;
import io.debezium.platform.api.dto.VaultResponse;
import io.debezium.platform.api.dto.VaultUsage;
import io.debezium.platform.domain.vault.VaultBindingService.Bindings;
import io.debezium.platform.domain.views.Vault;

@Mapper(componentModel = "cdi")
public interface VaultMapper {

    /**
     * @param view the vault
     * @param usedBy what uses it
     */
    @Mapping(target = "usedBy", source = "usedBy")
    VaultResponse toResponse(Vault view, VaultUsage usedBy);

    /**
     * @param bindings what is bound to the vault
     * @param platformSettings whether the settings of the platform refer to it
     */
    VaultUsage toUsage(Bindings bindings, boolean platformSettings);

    @Mapping(target = "id", ignore = true)
    void applyToView(VaultRequest request, @MappingTarget Vault view);
}

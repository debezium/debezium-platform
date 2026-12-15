/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static jakarta.ws.rs.core.MediaType.APPLICATION_JSON;

import java.net.URI;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.jboss.logging.Logger;

import io.debezium.platform.api.dto.VaultRequest;
import io.debezium.platform.api.dto.VaultResponse;
import io.debezium.platform.api.dto.VaultSettingsResponse;
import io.debezium.platform.api.mapper.VaultMapper;
import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.VaultConfigGroup;
import io.debezium.platform.config.security.Permissions;
import io.debezium.platform.domain.VaultService;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.vault.VaultBindingService.Bindings;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.error.NotFoundException;
import io.quarkus.security.PermissionsAllowed;

@Tag(name = "vaults")
@Path("/vaults")
public class VaultResource {

    Logger logger;
    VaultService vaultService;
    VaultMapper mapper;
    VaultBindingService vaultBindingService;
    VaultConfigGroup vaultConfig;

    public VaultResource(Logger logger, VaultService vaultService, VaultMapper mapper, VaultBindingService vaultBindingService,
                         PipelineConfigGroup pipelineConfig) {
        this.logger = logger;
        this.vaultService = vaultService;
        this.mapper = mapper;
        this.vaultBindingService = vaultBindingService;
        this.vaultConfig = pipelineConfig.vault();
    }

    @Operation(summary = "Returns the settings every vault shares")
    @APIResponse(responseCode = "200", content = @Content(mediaType = APPLICATION_JSON, schema = @Schema(implementation = VaultSettingsResponse.class, required = true)))
    @PermissionsAllowed(Permissions.VAULT_READ)
    @GET
    @Path("/settings")
    public Response getSettings() {
        return Response.ok(new VaultSettingsResponse(
                vaultConfig.enabled(),
                vaultConfig.address().orElse(null),
                vaultConfig.authRole().orElse(null),
                vaultConfig.authMount(),
                vaultConfig.audience(),
                new VaultSettingsResponse.DesignTime(
                        vaultConfig.enabled() && vaultConfig.designTime().enabled(),
                        vaultConfig.designTime().authRole().orElse(null))))
                .build();
    }

    @Operation(summary = "Returns all available vaults")
    @APIResponse(responseCode = "200", content = @Content(mediaType = APPLICATION_JSON, schema = @Schema(implementation = VaultResponse.class, required = true, type = SchemaType.ARRAY)))
    @PermissionsAllowed(Permissions.VAULT_READ)
    @GET
    public Response get() {
        List<Vault> vaults = vaultService.list();
        Map<Long, Bindings> bindings = vaultBindingService.boundTo(vaults);
        return Response.ok(vaults.stream().map(vault -> toResponse(vault, bindings.get(vault.getId()))).toList()).build();
    }

    @Operation(summary = "Returns a vault with given id")
    @APIResponse(responseCode = "200", content = @Content(mediaType = APPLICATION_JSON, schema = @Schema(implementation = VaultResponse.class, required = true)))
    @PermissionsAllowed(Permissions.VAULT_READ)
    @GET
    @Path("/{id}")
    public Response getById(@PathParam("id") Long id) {
        return vaultService.findById(id)
                .map(this::toResponse)
                .map(dto -> Response.ok(dto).build())
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
    }

    @Operation(summary = "Creates new vault")
    @APIResponse(responseCode = "201", content = @Content(mediaType = APPLICATION_JSON, schema = @Schema(implementation = URI.class, required = true)))
    @PermissionsAllowed(Permissions.VAULT_WRITE)
    @POST
    public Response post(@NotNull @Valid VaultRequest request, @Context UriInfo uriInfo) {
        var view = vaultService.createEmpty();
        mapper.applyToView(request, view);
        var created = vaultService.create(view);
        URI uri = uriInfo.getAbsolutePathBuilder()
                .path(Long.toString(created.getId()))
                .build();
        return Response.created(uri).entity(toResponse(created)).build();
    }

    @Operation(summary = "Updates an existing vault")
    @APIResponse(responseCode = "200", content = @Content(mediaType = APPLICATION_JSON, schema = @Schema(implementation = VaultResponse.class, required = true)))
    @PermissionsAllowed(Permissions.VAULT_WRITE)
    @PUT
    @Path("/{id}")
    public Response put(@PathParam("id") Long id, @NotNull @Valid VaultRequest request) {
        var view = vaultService.findById(id).orElseThrow(() -> new NotFoundException(id));
        mapper.applyToView(request, view);
        var updated = vaultService.update(view);
        return Response.ok(toResponse(updated)).build();
    }

    @Operation(summary = "Deletes an existing vault")
    @APIResponse(responseCode = "204")
    @PermissionsAllowed(Permissions.VAULT_WRITE)
    @DELETE
    @Path("/{id}")
    public Response delete(@PathParam("id") Long id) {
        vaultService.delete(id);
        return Response.status(Response.Status.NO_CONTENT).build();
    }

    /**
     * A vault is returned with what uses it, so that a client can show where it is used
     * without reading every source, destination and transform, and can tell beforehand that a
     * rename or a delete will be refused.
     */
    private VaultResponse toResponse(Vault view) {
        return toResponse(view, vaultBindingService.boundTo(view));
    }

    private VaultResponse toResponse(Vault view, Bindings bindings) {
        boolean platformSettings = !vaultBindingService.keysInPlatformSettings(view.getName()).isEmpty();
        return mapper.toResponse(view, mapper.toUsage(bindings, platformSettings));
    }
}

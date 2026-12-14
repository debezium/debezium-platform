/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.ClientErrorException;
import jakarta.ws.rs.core.Response;

import com.blazebit.persistence.CriteriaBuilderFactory;
import com.blazebit.persistence.view.EntityViewManager;
import com.blazebit.persistence.view.EntityViewSetting;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.debezium.outbox.quarkus.ExportedEvent;
import io.debezium.platform.data.model.VaultEntity;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.vault.VaultBindingService.Bindings;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.domain.views.refs.VaultReference;
import io.debezium.platform.environment.watcher.events.VaultEvent;
import io.debezium.platform.error.NotFoundException;

@ApplicationScoped
public class VaultService extends AbstractService<VaultEntity, Vault, VaultReference> {

    @Inject
    Event<ExportedEvent<?, ?>> event;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    VaultBindingService vaultBindingService;

    @Inject
    SourceService sourceService;

    @Inject
    DestinationService destinationService;

    @Inject
    TransformService transformService;

    public VaultService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm) {
        super(VaultEntity.class, Vault.class, VaultReference.class, em, cbf, evm);
    }

    /**
     * A vault in use keeps its name, because references embed it, and every key a bound
     * resource still refers to. A change of its runtime path redeploys the pipelines bound to
     * it: a pipeline resolves its references once, when its pod starts.
     * <p>
     * The settings of the platform for the offset store and the schema history count as a use:
     * every pipeline gets them. They are not redeployed on a change of path, as no pipeline is
     * when those settings themselves change: it reaches a pipeline the next time it is deployed.
     */
    @Override
    public Vault update(Vault view) {
        Vault before = findById(view.getId()).orElseThrow(() -> new NotFoundException(view.getId()));
        Bindings bindings = vaultBindingService.boundTo(before);
        Set<String> platformKeys = vaultBindingService.keysInPlatformSettings(before.getName());

        if (!bindings.isEmpty() || !platformKeys.isEmpty()) {
            if (!before.getName().equals(view.getName())) {
                throw inUse("Vault '" + before.getName() + "' cannot be renamed while it is in use", bindings, platformKeys);
            }

            Set<String> removedKeys = new LinkedHashSet<>(vaultBindingService.keysInUse(before.getName(), bindings));
            removedKeys.addAll(platformKeys);
            if (view.getItems() != null) {
                removedKeys.removeAll(view.getItems());
            }
            if (!removedKeys.isEmpty()) {
                throw inUse("The keys " + removedKeys + " of vault '" + before.getName()
                        + "' cannot be removed while they are in use", bindings, platformKeys);
            }
        }

        boolean pathChanged = !Objects.equals(before.getPath(), view.getPath());
        Vault updated = super.update(view);

        if (pathChanged) {
            bindings.sources().forEach(sourceService::onChange);
            bindings.destinations().forEach(destinationService::onChange);
            bindings.transforms().forEach(transformService::onChange);
        }

        return updated;
    }

    @Override
    public void delete(long id) {
        Vault before = findById(id).orElseThrow(() -> new NotFoundException(id));
        Bindings bindings = vaultBindingService.boundTo(before);
        Set<String> platformKeys = vaultBindingService.keysInPlatformSettings(before.getName());

        if (!bindings.isEmpty() || !platformKeys.isEmpty()) {
            throw inUse("The vault cannot be deleted while it is in use", bindings, platformKeys);
        }

        super.delete(id);
    }

    private static ClientErrorException inUse(String message, Bindings bindings, Set<String> platformKeys) {
        List<String> users = new ArrayList<>(bindings.describe());
        if (!platformKeys.isEmpty()) {
            users.add("the settings of the platform for the offset store or the schema history");
        }
        return new ClientErrorException(message + " by: " + String.join(", ", users) + ".", Response.Status.CONFLICT);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Vault view) {
        event.fire(VaultEvent.update(view, objectMapper));
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Long id) {
        event.fire(VaultEvent.delete(id));
    }

    /**
     * A registered vault by its name, for the deployment of a pipeline that refers to it.
     * <p>
     * The deployment runs on the thread that consumes pipeline events, where no request and no
     * transaction is open: the read gets a transaction of its own.
     */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<Vault> findRegistered(String name) {
        return evm.applySetting(EntityViewSetting.create(Vault.class), cb().where("name").eq(name))
                .getResultList().stream().findFirst();
    }
}

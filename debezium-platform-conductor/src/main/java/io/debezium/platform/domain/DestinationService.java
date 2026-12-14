/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain;

import static jakarta.transaction.Transactional.TxType.SUPPORTS;

import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import com.blazebit.persistence.CriteriaBuilderFactory;
import com.blazebit.persistence.view.EntityViewManager;

import io.debezium.platform.data.model.DestinationEntity;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.views.Destination;
import io.debezium.platform.domain.views.refs.DestinationReference;

@ApplicationScoped
public class DestinationService extends AbstractService<DestinationEntity, Destination, DestinationReference> {

    public static final String DESTINATION_REFERENCE_ATTRIBUTE = "destination";
    private final PipelineService pipelineService;
    private final VaultBindingService vaultBindingService;

    public DestinationService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm,
                              PipelineService pipelineService,
                              VaultBindingService vaultBindingService) {
        super(DestinationEntity.class, Destination.class, DestinationReference.class, em, cbf, evm);
        this.pipelineService = pipelineService;
        this.vaultBindingService = vaultBindingService;
    }

    @Override
    public Destination create(Destination view) {
        bindVaults(view);
        return super.create(view);
    }

    @Override
    public Destination update(Destination view) {
        bindVaults(view);
        return super.update(view);
    }

    /**
     * The vaults of a destination are those its own configuration and its connection refer to.
     */
    private void bindVaults(Destination view) {
        view.setVaults(vaultBindingService.bindingsFor(vaultBindingService.configsOf(view)));
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Destination destination) {
        pipelineService.findViewByReference(DESTINATION_REFERENCE_ATTRIBUTE, destination.getId())
                .forEach(pipelineService::onChange);
    }

    @Transactional(SUPPORTS)
    public Optional<DestinationReference> findReferenceById(Long id) {
        var result = evm.find(em, DestinationReference.class, id);
        return Optional.ofNullable(result);
    }
}

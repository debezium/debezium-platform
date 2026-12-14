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

import io.debezium.platform.data.model.TransformEntity;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.refs.TransformReference;

@ApplicationScoped
public class TransformService extends AbstractService<TransformEntity, Transform, TransformReference> {

    public static final String TRANSFORMS_REFERENCE_ATTRIBUTE = "transforms";
    private final PipelineService pipelineService;
    private final VaultBindingService vaultBindingService;

    public TransformService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm,
                            PipelineService pipelineService,
                            VaultBindingService vaultBindingService) {
        super(TransformEntity.class, Transform.class, TransformReference.class, em, cbf, evm);
        this.pipelineService = pipelineService;
        this.vaultBindingService = vaultBindingService;
    }

    @Override
    public Transform create(Transform view) {
        bindVaults(view);
        return super.create(view);
    }

    @Override
    public Transform update(Transform view) {
        bindVaults(view);
        return super.update(view);
    }

    /**
     * The vaults of a transform are those its own configuration and that of its predicate refer to.
     */
    private void bindVaults(Transform view) {
        view.setVaults(vaultBindingService.bindingsFor(vaultBindingService.configsOf(view)));
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Transform transform) {
        pipelineService.findViewByReference(TRANSFORMS_REFERENCE_ATTRIBUTE, transform.getId())
                .forEach(pipelineService::onChange);
    }

    @Transactional(SUPPORTS)
    public Optional<TransformReference> findReferenceById(Long id) {
        var result = evm.find(em, TransformReference.class, id);
        return Optional.ofNullable(result);
    }
}

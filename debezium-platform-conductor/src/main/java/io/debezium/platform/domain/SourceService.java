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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.blazebit.persistence.CriteriaBuilderFactory;
import com.blazebit.persistence.view.EntityViewManager;

import io.debezium.platform.data.dto.SignalCollectionVerifyRequest;
import io.debezium.platform.data.dto.SignalDataCollectionVerifyResponse;
import io.debezium.platform.data.model.SourceEntity;
import io.debezium.platform.domain.vault.DesignTimeResolver;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Source;
import io.debezium.platform.domain.views.refs.SourceReference;
import io.debezium.platform.environment.connection.source.SourceInspector;
import io.debezium.platform.environment.connection.source.SourceInspectorFactory;
import io.debezium.platform.error.NotFoundException;

@ApplicationScoped
public class SourceService extends AbstractService<SourceEntity, Source, SourceReference> {

    private static final Logger LOGGER = LoggerFactory.getLogger(SourceService.class);

    public static final String SOURCE_REFERENCE_ATTRIBUTE = "source";

    private static final String SIGNAL_DATA_COLLECTION_VERIFIED_MESSAGE = "Signal data collection correctly configured";
    private static final String SIGNAL_DATA_COLLECTION_NOT_VERIFIED_MESSAGE = "Signal data collection not found, not as expected or not reachable.";

    private final PipelineService pipelineService;
    private final SourceInspectorFactory sourceInspectorFactory;
    private final ConnectionService connectionService;
    private final VaultBindingService vaultBindingService;
    private final DesignTimeResolver designTimeResolver;

    public SourceService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm,
                         ConnectionService connectionService,
                         PipelineService pipelineService,
                         SourceInspectorFactory sourceInspectorFactory,
                         VaultBindingService vaultBindingService,
                         DesignTimeResolver designTimeResolver) {
        super(SourceEntity.class, Source.class, SourceReference.class, em, cbf, evm);
        this.pipelineService = pipelineService;
        this.sourceInspectorFactory = sourceInspectorFactory;
        this.connectionService = connectionService;
        this.vaultBindingService = vaultBindingService;
        this.designTimeResolver = designTimeResolver;
    }

    @Override
    public Source create(Source view) {
        bindVaults(view);
        return super.create(view);
    }

    @Override
    public Source update(Source view) {
        bindVaults(view);
        return super.update(view);
    }

    /**
     * The vaults of a source are those its own configuration and its connection refer to.
     */
    private void bindVaults(Source view) {
        view.setVaults(vaultBindingService.bindingsFor(vaultBindingService.configsOf(view)));
    }

    @Transactional(SUPPORTS)
    public Optional<SourceReference> findReferenceById(Long id) {
        var result = evm.find(em, SourceReference.class, id);
        return Optional.ofNullable(result);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Source source) {
        pipelineService.findViewByReference(SOURCE_REFERENCE_ATTRIBUTE, source.getId())
                .forEach(pipelineService::onChange);
    }

    public SignalDataCollectionVerifyResponse verifySignalDataCollection(SignalCollectionVerifyRequest signalCollectionVerifyRequest) {

        try {
            Connection connection = connectionService.findById(signalCollectionVerifyRequest.connectionId())
                    .orElseThrow(() -> new NotFoundException(signalCollectionVerifyRequest.connectionId()));

            SourceInspector sourceInspector = sourceInspectorFactory.getSourceInspector(connection.getType());

            // The values of the connection's vault references are read for this one call.
            try (DesignTimeResolver.Resolved resolved = designTimeResolver.resolve(connection)) {
                return resolved.fromVault()
                        ? verifyWithVaultValues(sourceInspector, resolved.connection(), signalCollectionVerifyRequest.fullyQualifiedTableName())
                        : sourceInspector.verifyDataCollectionStructure(connection, signalCollectionVerifyRequest.fullyQualifiedTableName());
            }
        }
        catch (Exception e) {
            LOGGER.error("Failed to verify signal data collection structure: {}", e.getMessage(), e);
            return new SignalDataCollectionVerifyResponse(false, e.getMessage());
        }
    }

    /**
     * Checks the signal collection of a connection that holds values read from a vault. The
     * answer tells whether the collection is there, and not the message of the check: it may
     * quote a value.
     */
    private SignalDataCollectionVerifyResponse verifyWithVaultValues(SourceInspector sourceInspector, Connection resolved, String tableName) {
        try {
            boolean exists = sourceInspector.verifyDataCollectionStructure(resolved, tableName).exists();
            return new SignalDataCollectionVerifyResponse(exists, exists
                    ? SIGNAL_DATA_COLLECTION_VERIFIED_MESSAGE
                    : SIGNAL_DATA_COLLECTION_NOT_VERIFIED_MESSAGE + " " + DesignTimeResolver.Resolved.MESSAGE_NOT_SHOWN);
        }
        catch (RuntimeException e) {
            // Logged here, on the thread whose log lines are written without their text.
            LOGGER.error("Failed to verify signal data collection structure", e);
            return new SignalDataCollectionVerifyResponse(false,
                    SIGNAL_DATA_COLLECTION_NOT_VERIFIED_MESSAGE + " " + DesignTimeResolver.Resolved.MESSAGE_NOT_SHOWN);
        }
    }
}

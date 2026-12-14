/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.operator;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

import io.debezium.operator.api.model.vault.VaultBuilder;
import io.debezium.operator.api.model.vault.VaultStore;
import io.debezium.operator.api.model.vault.VaultStoreBuilder;
import io.debezium.platform.config.VaultConfigGroup;
import io.debezium.platform.domain.vault.VaultKey;
import io.debezium.platform.domain.vault.VaultReferenceParser;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.domain.views.flat.PipelineFlat;

/**
 * The {@code vault} block of a pipeline's {@code DebeziumServer} resource: what its pod needs to
 * resolve its {@code ${vault::<vault>/<key>}} references by itself.
 *
 * <p>The vaults are those the configuration of the pipeline refers to, wherever a reference can
 * reach the resource from: the source and its connection, the destination and its connection,
 * the transforms and their predicates, and the settings of the platform for the offset store and
 * the schema history, which are the same for every pipeline. The store, the role and the token
 * settings are those of the platform ({@link VaultConfigGroup}). No credential passes through
 * here: the resource carries coordinates and the name of a role. The operator turns the block
 * into a service account token for the secret store and the settings Debezium Server reads.
 *
 * <p>The references are read from the configuration itself, at the moment the pipeline is
 * deployed, and each vault is looked up in the catalog by its name. The settings of the platform
 * are checked nowhere else: this is where a reference in them to a vault or a key that does not
 * exist is refused, before a resource is made.
 */
final class PipelineVaults {

    private PipelineVaults() {
    }

    /**
     * @param platformConfigs the settings every pipeline gets from the platform: offset store and
     *            schema history
     * @param catalog finds a registered vault by its name
     * @return the vault block of a pipeline, empty for a pipeline without a reference
     * @throws IllegalStateException when the pipeline holds references and the integration is off,
     *             when it is on and the platform does not say where the store is or which role
     *             pipelines log in with, when a reference is not complete, or when it names a
     *             vault or a key that is not registered
     */
    static Optional<io.debezium.operator.api.model.vault.Vault> of(VaultConfigGroup config, PipelineFlat pipeline,
                                                                   List<Map<String, String>> platformConfigs,
                                                                   Function<String, Optional<Vault>> catalog) {
        List<Map<String, ?>> configs = configurations(pipeline, platformConfigs);
        Set<VaultKey> references = new LinkedHashSet<>();
        Set<String> malformed = new LinkedHashSet<>();
        configs.forEach(each -> {
            references.addAll(VaultReferenceParser.parse(each));
            malformed.addAll(VaultReferenceParser.malformed(each));
        });

        if (references.isEmpty() && malformed.isEmpty()) {
            return Optional.empty();
        }
        if (!config.enabled()) {
            // Such a pipeline was saved while the integration was on, or the reference is in the
            // settings of the platform. Deployed now, its pod would be given nothing to resolve
            // the reference with and would fail at startup: the deployment is refused instead,
            // and the message reaches the pipeline's status.
            throw new IllegalStateException("Pipeline '" + pipeline.getName() + "' uses the vault references " + expressions(references, malformed)
                    + " and vault integration is not enabled on this platform (pipeline.vault.enabled is false)");
        }
        if (!malformed.isEmpty()) {
            throw new IllegalStateException("Pipeline '" + pipeline.getName() + "' holds " + malformed
                    + ", which is not a complete vault reference (${vault::<vault>/<key>})");
        }

        String address = config.address()
                .orElseThrow(() -> new IllegalStateException("pipeline.vault.address must be set when pipeline.vault.enabled is true"));
        String authRole = config.authRole()
                .orElseThrow(() -> new IllegalStateException("pipeline.vault.auth-role must be set when pipeline.vault.enabled is true"));

        List<VaultStore> stores = registered(pipeline, references, catalog).values().stream()
                .map(vault -> new VaultStoreBuilder()
                        .withName(vault.getName())
                        .withAddress(address)
                        .withPath(vault.getPath())
                        .withAuthRole(authRole)
                        .withAuthMount(config.authMount())
                        .build())
                .toList();

        return Optional.of(new VaultBuilder()
                .withEnabled(true)
                .withNewProjectedToken()
                .withAudience(config.audience())
                .withExpirationSeconds(config.tokenExpirationSeconds())
                .endProjectedToken()
                .withStores(stores)
                .build());
    }

    /**
     * Every configuration of the pipeline that ends up in its resource.
     */
    private static List<Map<String, ?>> configurations(PipelineFlat pipeline, List<Map<String, String>> platformConfigs) {
        List<Map<String, ?>> configs = new ArrayList<>();

        var source = pipeline.getSource();
        if (source != null) {
            configs.add(source.getConfig());
            if (source.getConnection() != null) {
                configs.add(source.getConnection().getConfig());
            }
        }
        var destination = pipeline.getDestination();
        if (destination != null) {
            configs.add(destination.getConfig());
            if (destination.getConnection() != null) {
                configs.add(destination.getConnection().getConfig());
            }
        }
        if (pipeline.getTransforms() != null) {
            for (Transform transform : pipeline.getTransforms()) {
                configs.add(transform.getConfig());
                if (transform.getPredicate() != null) {
                    configs.add(transform.getPredicate().getConfig());
                }
            }
        }
        configs.addAll(platformConfigs);

        configs.removeIf(Objects::isNull);
        return configs;
    }

    /**
     * The vaults the references name, by name and in the order of their names, so that the same
     * pipeline always gives the same resource.
     */
    private static Map<String, Vault> registered(PipelineFlat pipeline, Set<VaultKey> references, Function<String, Optional<Vault>> catalog) {
        Map<String, Vault> vaults = new TreeMap<>();
        for (VaultKey reference : references) {
            Vault vault = vaults.computeIfAbsent(reference.vault(), name -> catalog.apply(name)
                    .orElseThrow(() -> new IllegalStateException("Pipeline '" + pipeline.getName() + "' uses the reference "
                            + reference.expression() + " and no vault named '" + name + "' is registered")));
            if (vault.getItems() == null || !vault.getItems().contains(reference.key())) {
                throw new IllegalStateException("Pipeline '" + pipeline.getName() + "' uses the reference " + reference.expression()
                        + " and vault '" + vault.getName() + "' has no key '" + reference.key() + "'");
            }
        }
        return vaults;
    }

    private static List<String> expressions(Set<VaultKey> references, Set<String> malformed) {
        List<String> expressions = new ArrayList<>();
        references.forEach(reference -> expressions.add(reference.expression()));
        expressions.addAll(malformed);
        return expressions;
    }
}

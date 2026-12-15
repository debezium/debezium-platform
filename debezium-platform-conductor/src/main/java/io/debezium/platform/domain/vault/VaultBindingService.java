/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import static jakarta.transaction.Transactional.TxType.SUPPORTS;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;

import com.blazebit.persistence.CriteriaBuilderFactory;
import com.blazebit.persistence.view.EntityViewManager;
import com.blazebit.persistence.view.EntityViewSetting;

import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.VaultConfigGroup;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.data.model.DestinationEntity;
import io.debezium.platform.data.model.SourceEntity;
import io.debezium.platform.data.model.TransformEntity;
import io.debezium.platform.data.model.VaultEntity;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Destination;
import io.debezium.platform.domain.views.PipelineComponent;
import io.debezium.platform.domain.views.Source;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.domain.views.refs.ConnectionReference;
import io.debezium.platform.domain.views.refs.VaultReference;

/**
 * Derives the vaults a source, destination or transform is bound to from the
 * {@code ${vault::<vault>/<key>}} expressions in its configuration, and the connections that use
 * a vault directly. Users never maintain a binding themselves: saving a configuration is what
 * creates, changes or removes it.
 *
 * <p>Known limit: two requests are not kept apart. A resource saved at the very moment its
 * connection changes, or the vault it refers to is renamed or deleted, can be left with the
 * bindings of the state before that change. The bindings serve "used in" and the refusal of a
 * rename or a delete; the resource of a pipeline is not built from them, so a pipeline is never
 * deployed with the wrong vaults: at worst its deployment is refused, with the name of the vault.
 * The bindings are worked out again the next time the resource or its connection is saved.
 */
@ApplicationScoped
@Transactional(SUPPORTS)
public class VaultBindingService {

    private final EntityManager em;
    private final CriteriaBuilderFactory cbf;
    private final EntityViewManager evm;
    private final VaultConfigGroup vaultConfig;
    private final PipelineConfigGroup pipelineConfig;

    public VaultBindingService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm, PipelineConfigGroup pipelineConfig) {
        this.em = em;
        this.cbf = cbf;
        this.evm = evm;
        this.vaultConfig = pipelineConfig.vault();
        this.pipelineConfig = pipelineConfig;
    }

    /**
     * The resources bound to one vault.
     */
    public record Bindings(List<Source> sources, List<Destination> destinations, List<Transform> transforms,
            List<Connection> connections) {

        public boolean isEmpty() {
            return sources.isEmpty() && destinations.isEmpty() && transforms.isEmpty() && connections.isEmpty();
        }

        /**
         * The bound resources by kind and name, for a message to the user.
         */
        public List<String> describe() {
            List<String> names = new ArrayList<>();
            sources.forEach(source -> names.add("source '" + source.getName() + "'"));
            destinations.forEach(destination -> names.add("destination '" + destination.getName() + "'"));
            transforms.forEach(transform -> names.add("transform '" + transform.getName() + "'"));
            connections.forEach(connection -> names.add("connection '" + connection.getName() + "'"));
            return names;
        }
    }

    /**
     * Checks that every reference in a configuration names a vault of the catalog and one of
     * its keys.
     *
     * @throws BadRequestException for a vault or a key the catalog does not have, for an
     *             expression that starts a reference and does not finish it, and for any
     *             reference while vault integration is not enabled
     */
    public void validate(Map<String, ?> config) {
        resolve(Collections.singletonList(config));
    }

    /**
     * The vaults the given configurations refer to, as the set a resource is bound to.
     *
     * @throws BadRequestException as {@link #validate}
     */
    public Set<VaultReference> bindingsFor(List<Map<String, Object>> configs) {
        Set<VaultReference> bindings = new LinkedHashSet<>();
        // Converted rather than referenced by id alone, so that the saved resource can be returned
        // with the names of its vaults.
        resolve(configs).values().forEach(vault -> bindings.add(evm.convert(vault, VaultReference.class)));
        return bindings;
    }

    /**
     * The vaults a configuration refers to, by name, as the catalog has them.
     *
     * @throws BadRequestException as {@link #validate}
     */
    public Map<String, Vault> catalogFor(Map<String, ?> config) {
        return resolve(Collections.singletonList(config));
    }

    /**
     * The configurations a reference can reach a source from: its own and that of its
     * connection.
     */
    public List<Map<String, Object>> configsOf(Source source) {
        return List.of(orEmpty(source.getConfig()), connectionConfig(source.getConnection()));
    }

    /**
     * The configurations a reference can reach a destination from: its own and that of its
     * connection.
     */
    public List<Map<String, Object>> configsOf(Destination destination) {
        return List.of(orEmpty(destination.getConfig()), connectionConfig(destination.getConnection()));
    }

    /**
     * The configurations a reference can reach a transform from: its own and that of its
     * predicate.
     */
    public List<Map<String, Object>> configsOf(Transform transform) {
        return List.of(orEmpty(transform.getConfig()),
                transform.getPredicate() == null ? Map.of() : orEmpty(transform.getPredicate().getConfig()));
    }

    private Map<String, Object> connectionConfig(ConnectionReference connection) {
        if (connection == null || connection.getId() == null) {
            return Map.of();
        }
        Connection view = evm.find(em, Connection.class, connection.getId());
        return view == null ? Map.of() : orEmpty(view.getConfig());
    }

    private static Map<String, Object> orEmpty(Map<String, Object> config) {
        return config == null ? Map.of() : config;
    }

    /**
     * The sources, destinations, transforms and connections that refer to a vault.
     */
    public Bindings boundTo(Vault vault) {
        return boundTo(List.of(vault)).get(vault.getId());
    }

    /**
     * What refers to each of the given vaults, by the id of the vault. Every kind of resource is
     * read once, whatever the number of vaults.
     */
    public Map<Long, Bindings> boundTo(List<Vault> vaults) {
        Map<Long, List<Source>> sources = byVault(all(Source.class, SourceEntity.class));
        Map<Long, List<Destination>> destinations = byVault(all(Destination.class, DestinationEntity.class));
        Map<Long, List<Transform>> transforms = byVault(all(Transform.class, TransformEntity.class));
        Map<String, List<Connection>> connections = byVaultName(all(Connection.class, ConnectionEntity.class));

        Map<Long, Bindings> bindings = new LinkedHashMap<>();
        for (Vault vault : vaults) {
            bindings.put(vault.getId(), new Bindings(
                    sources.getOrDefault(vault.getId(), List.of()),
                    destinations.getOrDefault(vault.getId(), List.of()),
                    transforms.getOrDefault(vault.getId(), List.of()),
                    connections.getOrDefault(vault.getName(), List.of())));
        }
        return bindings;
    }

    private <E, V> List<V> all(Class<V> view, Class<E> entity) {
        return evm.applySetting(EntityViewSetting.create(view), cbf.create(em, entity)).getResultList();
    }

    /**
     * A source, destination or transform is saved with the vaults it is bound to.
     */
    private static <T extends PipelineComponent> Map<Long, List<T>> byVault(List<T> components) {
        Map<Long, List<T>> byVault = new HashMap<>();
        for (T component : components) {
            for (VaultReference vault : component.getVaults()) {
                byVault.computeIfAbsent(vault.getId(), id -> new ArrayList<>()).add(component);
            }
        }
        return byVault;
    }

    /**
     * A connection is bound to nothing: the vaults it uses are those its configuration names.
     */
    private static Map<String, List<Connection>> byVaultName(List<Connection> connections) {
        Map<String, List<Connection>> byVaultName = new HashMap<>();
        for (Connection connection : connections) {
            Set<String> names = new LinkedHashSet<>();
            VaultReferenceParser.parse(connection.getConfig()).forEach(reference -> names.add(reference.vault()));
            names.forEach(name -> byVaultName.computeIfAbsent(name, n -> new ArrayList<>()).add(connection));
        }
        return byVaultName;
    }

    /**
     * The keys of a vault that the resources bound to it still use.
     */
    public Set<String> keysInUse(String vaultName, Bindings bindings) {
        List<Map<String, Object>> configs = new ArrayList<>();
        bindings.sources().forEach(source -> configs.addAll(configsOf(source)));
        bindings.destinations().forEach(destination -> configs.addAll(configsOf(destination)));
        bindings.transforms().forEach(transform -> configs.addAll(configsOf(transform)));
        bindings.connections().forEach(connection -> configs.add(orEmpty(connection.getConfig())));

        Set<VaultKey> references = new LinkedHashSet<>();
        configs.forEach(config -> references.addAll(VaultReferenceParser.parse(config)));

        return keysOf(vaultName, references);
    }

    private static Set<String> keysOf(String vaultName, Set<VaultKey> references) {
        Set<String> keys = new LinkedHashSet<>();
        references.stream()
                .filter(reference -> reference.vault().equals(vaultName))
                .forEach(reference -> keys.add(reference.key()));
        return keys;
    }

    private Map<String, Vault> resolve(Collection<? extends Map<String, ?>> configs) {
        Map<String, Vault> vaults = new HashMap<>();

        for (Map<String, ?> config : configs) {
            if (config == null) {
                continue;
            }
            Set<String> malformed = VaultReferenceParser.malformed(config);
            Set<VaultKey> references = VaultReferenceParser.parse(config);
            if (malformed.isEmpty() && references.isEmpty()) {
                continue;
            }
            if (!vaultConfig.enabled()) {
                // Off means the feature does not exist: a pipeline deployed with this reference
                // would be given nothing to resolve it with, so it is refused where it is typed.
                String first = malformed.isEmpty() ? references.iterator().next().expression() : malformed.iterator().next();
                throw new BadRequestException("Vault integration is not enabled on this platform (pipeline.vault.enabled is false): "
                        + "the reference " + first + " cannot be used.");
            }
            if (!malformed.isEmpty()) {
                throw new BadRequestException("'" + malformed.iterator().next() + "' is not a complete vault reference. "
                        + "Write ${vault::<vault>/<key>}, or put a backslash before the dollar sign to keep the text as it is.");
            }
            for (VaultKey reference : references) {
                Vault vault = vaults.computeIfAbsent(reference.vault(), name -> findByName(name, reference));
                if (vault.getItems() == null || !vault.getItems().contains(reference.key())) {
                    throw new BadRequestException("Vault '" + vault.getName() + "' has no key '" + reference.key()
                            + "' (referenced by " + reference.expression() + "). Its keys are: " + vault.getItems());
                }
            }
        }

        return vaults;
    }

    /**
     * The keys of a vault that the settings of the platform refer to. The settings for the
     * offset store and the schema history are copied into the resource of every pipeline, so a
     * reference in them is a use of the vault by all of them, with no binding to show it.
     */
    public Set<String> keysInPlatformSettings(String vaultName) {
        Set<VaultKey> references = new LinkedHashSet<>();
        references.addAll(VaultReferenceParser.parse(pipelineConfig.offset().storage().config()));
        references.addAll(VaultReferenceParser.parse(pipelineConfig.schema().config()));

        return keysOf(vaultName, references);
    }

    private Vault findByName(String name, VaultKey reference) {
        List<Vault> found = evm.applySetting(EntityViewSetting.create(Vault.class),
                cbf.create(em, VaultEntity.class).where("name").eq(name)).getResultList();

        if (found.isEmpty()) {
            throw new BadRequestException("No vault named '" + name + "' is registered (referenced by "
                    + reference.expression() + ").");
        }
        return found.getFirst();
    }
}

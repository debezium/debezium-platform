/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.operator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.debezium.operator.api.model.vault.VaultStore;
import io.debezium.platform.config.VaultConfigGroup;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Predicate;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.domain.views.flat.DestinationFlat;
import io.debezium.platform.domain.views.flat.PipelineFlat;
import io.debezium.platform.domain.views.flat.SourceFlat;

/**
 * What the resource of a pipeline that uses references says: which vaults, where the secret
 * store is and how to log in to it, and never a value.
 */
public class PipelineVaultsTest {

    private static final String ADDRESS = "http://openbao.openbao.svc.cluster.local:8200";
    private static final List<Map<String, String>> NO_PLATFORM_CONFIGS = List.of();

    private final Map<String, Vault> registered = new HashMap<>();
    private final Function<String, Optional<Vault>> catalog = name -> Optional.ofNullable(registered.get(name));

    private VaultConfigGroup config;
    private PipelineFlat pipeline;
    private SourceFlat source;
    private DestinationFlat destination;

    @BeforeEach
    void setUp() {
        config = mock(VaultConfigGroup.class);
        when(config.enabled()).thenReturn(true);
        when(config.address()).thenReturn(Optional.of(ADDRESS));
        when(config.authRole()).thenReturn(Optional.of("pipeline"));
        when(config.authMount()).thenReturn("kubernetes");
        when(config.audience()).thenReturn("openbao");
        when(config.tokenExpirationSeconds()).thenReturn(600);

        pipeline = mock(PipelineFlat.class);
        source = mock(SourceFlat.class);
        destination = mock(DestinationFlat.class);
        when(pipeline.getName()).thenReturn("orders");
        when(pipeline.getSource()).thenReturn(source);
        when(pipeline.getDestination()).thenReturn(destination);
        when(pipeline.getTransforms()).thenReturn(List.of());
        when(source.getConfig()).thenReturn(Map.of("topic.prefix", "inventory"));
        when(destination.getConfig()).thenReturn(Map.of());
    }

    @Test
    public void shouldGiveNothingToAPipelineWithoutAReference() {
        assertThat(PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog)).isEmpty();
    }

    /**
     * A pipeline saved while the integration was on, deployed after it was switched off: refused
     * with the reason, rather than deployed to fail at startup.
     */
    @Test
    public void shouldRefuseToDeployReferencesWhenTheIntegrationIsOff() {
        when(config.enabled()).thenReturn(false);
        vault("ecommerce", "db/ecommerce/creds/pipeline", "password");
        sourceConnection(Map.of("password", "${vault::ecommerce/password}"));

        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'orders'")
                .hasMessageContaining("${vault::ecommerce/password}")
                .hasMessageContaining("not enabled");
    }

    @Test
    public void shouldGiveNothingToAPipelineWithoutAReferenceWhenTheIntegrationIsOff() {
        when(config.enabled()).thenReturn(false);

        assertThat(PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog)).isEmpty();
    }

    @Test
    public void shouldNameTheVaultAndSayWhereAndHowToReadIt() {
        vault("ecommerce", "db/ecommerce/creds/pipeline", "username", "password");
        sourceConnection(Map.of("username", "${vault::ecommerce/username}", "password", "${vault::ecommerce/password}"));

        var vault = PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog).orElseThrow();

        assertThat(vault.isEnabled()).isTrue();
        assertThat(vault.getStores())
                .extracting(VaultStore::getName, VaultStore::getAddress, VaultStore::getPath, VaultStore::getAuthRole, VaultStore::getAuthMount)
                .containsExactly(tuple("ecommerce", ADDRESS, "db/ecommerce/creds/pipeline", "pipeline", "kubernetes"));
    }

    @Test
    public void shouldAskForATokenForTheAudienceOfTheStoreOnly() {
        vault("ecommerce", "db/ecommerce/creds/pipeline", "password");
        sourceConnection(Map.of("password", "${vault::ecommerce/password}"));
        when(config.audience()).thenReturn("vault");
        when(config.tokenExpirationSeconds()).thenReturn(3600);

        var vault = PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog).orElseThrow();

        assertThat(vault.getProjectedToken().getAudience()).isEqualTo("vault");
        assertThat(vault.getProjectedToken().getExpirationSeconds()).isEqualTo(3600L);
    }

    /**
     * A secret store that serves several clusters mounts the Kubernetes authentication of each
     * under its own name.
     */
    @Test
    public void shouldLogInAtTheMountOfThisCluster() {
        vault("ecommerce", "db/ecommerce/creds/pipeline", "password");
        sourceConnection(Map.of("password", "${vault::ecommerce/password}"));
        when(config.authMount()).thenReturn("kubernetes-ocp1");

        var vault = PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog).orElseThrow();

        assertThat(vault.getStores()).extracting(VaultStore::getAuthMount).containsExactly("kubernetes-ocp1");
    }

    /**
     * A reference reaches the resource from the configuration of a source, a destination, their
     * connections, a transform or its predicate. Each vault is listed once, in the order of the
     * names.
     */
    @Test
    public void shouldCollectTheVaultsOfEveryConfigurationOnceEachInNameOrder() {
        vault("ecommerce", "db/ecommerce/creds/pipeline", "username", "password");
        vault("kafka", "secret/data/kafka", "password", "truststore");
        vault("api", "secret/data/api", "token");
        vault("flags", "secret/data/flags", "tenant");
        vault("replica", "secret/data/replica", "slot");

        sourceConnection(Map.of("username", "${vault::ecommerce/username}", "password", "${vault::ecommerce/password}"));
        when(source.getConfig()).thenReturn(Map.of("slot.name", "${vault::replica/slot}"));

        var destinationConnection = mock(Connection.class);
        when(destinationConnection.getConfig()).thenReturn(Map.of("sasl.password", "${vault::kafka/password}"));
        when(destination.getConnection()).thenReturn(destinationConnection);
        when(destination.getConfig()).thenReturn(Map.of("producer.ssl.truststore.password", "${vault::kafka/truststore}"));

        var predicate = mock(Predicate.class);
        when(predicate.getConfig()).thenReturn(Map.of("pattern", "${vault::flags/tenant}"));
        var transform = mock(Transform.class);
        when(transform.getConfig()).thenReturn(Map.of("header.value", "Bearer ${vault::api/token}"));
        when(transform.getPredicate()).thenReturn(predicate);
        when(pipeline.getTransforms()).thenReturn(List.of(transform));

        var vault = PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog).orElseThrow();

        assertThat(vault.getStores())
                .extracting(VaultStore::getName, VaultStore::getPath)
                .containsExactly(
                        tuple("api", "secret/data/api"),
                        tuple("ecommerce", "db/ecommerce/creds/pipeline"),
                        tuple("flags", "secret/data/flags"),
                        tuple("kafka", "secret/data/kafka"),
                        tuple("replica", "secret/data/replica"));
    }

    /**
     * The settings of the offset store and of the schema history are those of the platform and
     * are copied into every resource: a reference in them needs its vault as any other does.
     */
    @Test
    public void shouldCollectTheVaultsOfTheOffsetStoreAndOfTheSchemaHistory() {
        vault("offset-store", "secret/data/platform/offsets", "username", "password");
        vault("history-store", "secret/data/platform/history", "password");

        var offset = Map.of(
                "jdbc.connection.url", "jdbc:postgresql://offsets:5432/offsets",
                "jdbc.connection.user", "${vault::offset-store/username}",
                "jdbc.connection.password", "${vault::offset-store/password}");
        var schemaHistory = Map.of(
                "jdbc.connection.user", "history",
                "jdbc.connection.password", "${vault::history-store/password}");

        var vault = PipelineVaults.of(config, pipeline, List.of(offset, schemaHistory), catalog).orElseThrow();

        assertThat(vault.getStores())
                .extracting(VaultStore::getName, VaultStore::getPath)
                .containsExactly(
                        tuple("history-store", "secret/data/platform/history"),
                        tuple("offset-store", "secret/data/platform/offsets"));
    }

    @Test
    public void shouldRefuseAReferenceInThePlatformSettingsWhenTheIntegrationIsOff() {
        when(config.enabled()).thenReturn(false);
        var offset = Map.of("jdbc.connection.password", "${vault::offset-store/password}");

        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, List.of(offset), catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("${vault::offset-store/password}")
                .hasMessageContaining("not enabled");
    }

    @Test
    public void shouldRefuseAReferenceToAVaultThatIsNotRegistered() {
        var offset = Map.of("jdbc.connection.password", "${vault::offset-store/password}");

        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, List.of(offset), catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'orders'")
                .hasMessageContaining("${vault::offset-store/password}")
                .hasMessageContaining("no vault named 'offset-store'");
    }

    @Test
    public void shouldRefuseAReferenceToAKeyTheVaultDoesNotHave() {
        vault("offset-store", "secret/data/platform/offsets", "username");
        var schemaHistory = Map.of("jdbc.connection.password", "${vault::offset-store/password}");

        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, List.of(Map.of(), schemaHistory), catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("${vault::offset-store/password}")
                .hasMessageContaining("no key 'password'");
    }

    @Test
    public void shouldRefuseAReferenceThatIsNotComplete() {
        var offset = Map.of("jdbc.connection.password", "${vault::offset-store}");

        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, List.of(offset), catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("${vault::offset-store}")
                .hasMessageContaining("not a complete vault reference");
    }

    /**
     * An escaped expression is text for Debezium Server too: it asks for no vault.
     */
    @Test
    public void shouldGiveNothingForAnEscapedExpression() {
        when(source.getConfig()).thenReturn(Map.of("note", "\\${vault::ecommerce/password}"));

        assertThat(PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog)).isEmpty();
    }

    @Test
    public void shouldRefuseToDeployWithoutAStoreAddressOrARole() {
        vault("ecommerce", "db/ecommerce/creds/pipeline", "password");
        sourceConnection(Map.of("password", "${vault::ecommerce/password}"));

        when(config.address()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pipeline.vault.address");

        when(config.address()).thenReturn(Optional.of(ADDRESS));
        when(config.authRole()).thenReturn(Optional.empty());
        assertThatThrownBy(() -> PipelineVaults.of(config, pipeline, NO_PLATFORM_CONFIGS, catalog))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pipeline.vault.auth-role");
    }

    private void sourceConnection(Map<String, Object> connectionConfig) {
        var connection = mock(Connection.class);
        when(connection.getConfig()).thenReturn(connectionConfig);
        when(source.getConnection()).thenReturn(connection);
    }

    /**
     * Registers a vault in the catalog.
     */
    private void vault(String name, String path, String... keys) {
        var vault = mock(Vault.class);
        when(vault.getName()).thenReturn(name);
        when(vault.getPath()).thenReturn(path);
        when(vault.getItems()).thenReturn(List.of(keys));
        registered.put(name, vault);
    }
}

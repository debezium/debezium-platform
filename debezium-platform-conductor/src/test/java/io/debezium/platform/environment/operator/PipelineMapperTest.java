/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.operator;

import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.DATABASE;
import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.USERNAME;
import static io.debezium.platform.environment.operator.OperatorPipelineController.LABEL_DBZ_CONDUCTOR_ID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import io.debezium.doc.FixFor;
import io.debezium.operator.api.model.runtime.metrics.Metrics;
import io.debezium.operator.api.model.runtime.metrics.MetricsBuilder;
import io.debezium.operator.api.model.runtime.templates.ContainerEnvVar;
import io.debezium.operator.api.model.vault.VaultStore;
import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.SecurityConfigGroup;
import io.debezium.platform.config.SnapshotMonitoringConfigGroup;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.InternalCredentialService;
import io.debezium.platform.domain.VaultService;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.flat.DestinationFlat;
import io.debezium.platform.domain.views.flat.PipelineFlat;
import io.debezium.platform.domain.views.flat.SourceFlat;
import io.debezium.platform.environment.operator.configuration.TableNameResolver;
import io.debezium.platform.environment.operator.metrics.OpenTelemetryExporterStrategy;
import io.fabric8.kubernetes.api.model.LocalObjectReference;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
public class PipelineMapperTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    PipelineConfigGroup pipelineConfigGroup;

    @Mock
    TableNameResolver tableNameResolver;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    SnapshotMonitoringConfigGroup snapshotMonitoringConfigGroup;

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    SecurityConfigGroup securityConfigGroup;

    @Mock
    InternalCredentialService internalCredentialService;

    @Mock
    VaultService vaultService;

    private PipelineMapper pipelineMapper;

    @BeforeEach
    void setUp() {

        when(tableNameResolver.resolve(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));

        when(snapshotMonitoringConfigGroup.notification().channels()).thenReturn("log,http");
        when(snapshotMonitoringConfigGroup.notification().serviceName()).thenReturn("conductor");
        when(snapshotMonitoringConfigGroup.notification().port()).thenReturn(8080);
        when(snapshotMonitoringConfigGroup.notification().timeoutMs()).thenReturn(5000);
        when(snapshotMonitoringConfigGroup.notification().retries()).thenReturn(2);

        when(pipelineConfigGroup.labels()).thenReturn(Map.of());
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(false);
        when(pipelineConfigGroup.monitoring().otel().jmxIntervalMs()).thenReturn(1000);
        when(pipelineConfigGroup.monitoring().otel().metricExportIntervalMs()).thenReturn(5000);

        when(pipelineConfigGroup.health().liveness().initialDelaySeconds()).thenReturn(30);
        when(pipelineConfigGroup.health().liveness().periodSeconds()).thenReturn(10);
        when(pipelineConfigGroup.health().liveness().timeoutSeconds()).thenReturn(10);
        when(pipelineConfigGroup.health().liveness().failureThreshold()).thenReturn(3);
        when(pipelineConfigGroup.health().readiness().initialDelaySeconds()).thenReturn(10);
        when(pipelineConfigGroup.health().readiness().periodSeconds()).thenReturn(10);
        when(pipelineConfigGroup.health().readiness().timeoutSeconds()).thenReturn(10);
        when(pipelineConfigGroup.health().readiness().failureThreshold()).thenReturn(3);

        when(securityConfigGroup.internalCredential().secret()).thenReturn(Optional.empty());

        pipelineMapper = createMapper();
    }

    @Test
    public void testMapper_ShouldUseNamesForSqlServer() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.SQLSERVER, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("database.names", "customers")
                .containsEntry("database.user", "sa");
    }

    @Test
    public void testMapper_ShouldUseDbNameForPostgreSql() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("database.dbname", "customers")
                .containsEntry("database.user", "sa");
    }

    @Test
    public void testMapper_ShouldMergeConfiguredLabelsWithConductorLabel() {
        when(pipelineConfigGroup.labels()).thenReturn(Map.of("argocd.argoproj.io/instance", "debezium-platform"));

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));
        when(pipeline.getName()).thenReturn("pipeline-a");

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getMetadata().getLabels())
                .containsEntry("argocd.argoproj.io/instance", "debezium-platform")
                .containsEntry(LABEL_DBZ_CONDUCTOR_ID, "1");
    }

    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldLeaveAPipelineBoundToNoVaultUnchanged() {
        when(pipelineConfigGroup.vault().enabled()).thenReturn(true);

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getVault().isEnabled()).isFalse();
        assertThat(result.getSpec().getVault().getStores()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldCarryReferencesAndVaultCoordinatesButNoValue() {
        when(pipelineConfigGroup.vault().enabled()).thenReturn(true);
        when(pipelineConfigGroup.vault().address()).thenReturn(Optional.of("http://openbao.openbao.svc.cluster.local:8200"));
        when(pipelineConfigGroup.vault().authRole()).thenReturn(Optional.of("pipeline"));
        when(pipelineConfigGroup.vault().authMount()).thenReturn("kubernetes");
        when(pipelineConfigGroup.vault().audience()).thenReturn("openbao");
        when(pipelineConfigGroup.vault().tokenExpirationSeconds()).thenReturn(600);
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "${vault::ecommerce/username}",
                "password", "${vault::ecommerce/password}"));
        registerVault("ecommerce", "db/ecommerce/creds/pipeline", "username", "password");

        var result = pipelineMapper.map(pipeline);

        // The references travel as they were typed: the pod resolves them, not the platform.
        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("database.user", "${vault::ecommerce/username}")
                .containsEntry("database.password", "${vault::ecommerce/password}");

        // The resource names the vault and the way to log in; the operator does the rest.
        var vaultBlock = result.getSpec().getVault();
        assertThat(vaultBlock.isEnabled()).isTrue();
        assertThat(vaultBlock.getProjectedToken().getAudience()).isEqualTo("openbao");
        assertThat(vaultBlock.getStores())
                .extracting(VaultStore::getName, VaultStore::getAddress, VaultStore::getPath, VaultStore::getAuthRole)
                .containsExactly(tuple("ecommerce", "http://openbao.openbao.svc.cluster.local:8200", "db/ecommerce/creds/pipeline", "pipeline"));

        // What the mapper set before is still there, and nothing of the vault is added to it.
        assertThat(result.getSpec().getRuntime().getEnvironment().getVars())
                .extracting(ContainerEnvVar::getName)
                .contains("OTEL_TRACES_EXPORTER")
                .noneMatch(name -> name.startsWith("DEBEZIUM_VAULT_"));
        assertThat(result.getSpec().getRuntime().getStorage().getExternal()).isEmpty();
    }

    /**
     * The settings of the offset store and of the schema history come from the platform (the
     * chart) and are copied into every resource. A reference in them stays a reference, and its
     * vault is in the vault block.
     */
    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldGiveTheVaultOfAReferenceInTheOffsetSettings() {
        enableVault();
        when(pipelineConfigGroup.offset().storage().config()).thenReturn(Map.of(
                "jdbc.connection.user", "${vault::offset-store/username}",
                "jdbc.connection.password", "${vault::offset-store/password}"));
        pipelineMapper = createMapper();
        registerVault("offset-store", "secret/data/platform/offsets", "username", "password");

        var result = pipelineMapper.map(mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(DATABASE, "customers", USERNAME, "sa")));

        assertThat(result.getSpec().getSource().getOffset().getStore().getConfig().getProps())
                .containsEntry("jdbc.connection.user", "${vault::offset-store/username}")
                .containsEntry("jdbc.connection.password", "${vault::offset-store/password}");
        assertThat(result.getSpec().getVault().getStores())
                .extracting(VaultStore::getName, VaultStore::getPath)
                .containsExactly(tuple("offset-store", "secret/data/platform/offsets"));
    }

    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldGiveTheVaultOfAReferenceInTheSchemaHistorySettings() {
        enableVault();
        when(pipelineConfigGroup.schema().config()).thenReturn(Map.of(
                "jdbc.connection.password", "${vault::history-store/password}"));
        pipelineMapper = createMapper();
        registerVault("history-store", "secret/data/platform/history", "password");

        var result = pipelineMapper.map(mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(DATABASE, "customers", USERNAME, "sa")));

        assertThat(result.getSpec().getSource().getSchemaHistory().getStore().getConfig().getProps())
                .containsEntry("jdbc.connection.password", "${vault::history-store/password}");
        assertThat(result.getSpec().getVault().getStores())
                .extracting(VaultStore::getName, VaultStore::getPath)
                .containsExactly(tuple("history-store", "secret/data/platform/history"));
    }

    /**
     * Nothing checks the settings of the platform before a pipeline is deployed: a vault or a
     * key that does not exist is refused here, and no resource is made.
     */
    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldRefuseAReferenceInTheOffsetSettingsToAnUnknownVaultOrKey() {
        enableVault();
        when(pipelineConfigGroup.offset().storage().config()).thenReturn(Map.of(
                "jdbc.connection.password", "${vault::offset-store/password}"));
        pipelineMapper = createMapper();
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(DATABASE, "customers", USERNAME, "sa"));

        assertThatThrownBy(() -> pipelineMapper.map(pipeline))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no vault named 'offset-store'");

        registerVault("offset-store", "secret/data/platform/offsets", "username");

        assertThatThrownBy(() -> pipelineMapper.map(pipeline))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no key 'password'");
    }

    @Test
    @FixFor("debezium/dbz#2596")
    public void testMapper_ShouldRefuseAReferenceInTheSchemaHistorySettingsWhenTheIntegrationIsOff() {
        when(pipelineConfigGroup.vault().enabled()).thenReturn(false);
        when(pipelineConfigGroup.schema().config()).thenReturn(Map.of(
                "jdbc.connection.password", "${vault::history-store/password}"));
        pipelineMapper = createMapper();
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(DATABASE, "customers", USERNAME, "sa"));

        assertThatThrownBy(() -> pipelineMapper.map(pipeline))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("${vault::history-store/password}")
                .hasMessageContaining("not enabled");
    }

    private void enableVault() {
        when(pipelineConfigGroup.vault().enabled()).thenReturn(true);
        when(pipelineConfigGroup.vault().address()).thenReturn(Optional.of("http://openbao.openbao.svc.cluster.local:8200"));
        when(pipelineConfigGroup.vault().authRole()).thenReturn(Optional.of("pipeline"));
        when(pipelineConfigGroup.vault().authMount()).thenReturn("kubernetes");
        when(pipelineConfigGroup.vault().audience()).thenReturn("openbao");
        when(pipelineConfigGroup.vault().tokenExpirationSeconds()).thenReturn(600);
    }

    private void registerVault(String name, String path, String... keys) {
        var registered = mock(io.debezium.platform.domain.views.Vault.class);
        when(registered.getName()).thenReturn(name);
        when(registered.getPath()).thenReturn(path);
        when(registered.getItems()).thenReturn(List.of(keys));
        when(vaultService.findRegistered(name)).thenReturn(Optional.of(registered));
    }

    @Test
    public void testResolveSinkType_ShouldReturnShortNameAlreadyShort() {
        assertThat(PipelineMapper.resolveSinkType("kafka")).isEqualTo("kafka");
        assertThat(PipelineMapper.resolveSinkType("kinesis")).isEqualTo("kinesis");
    }

    @Test
    public void testResolveSinkType_ShouldExtractFromFqcn() {
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.kafka.KafkaChangeConsumer")).isEqualTo("kafka");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.kinesis.KinesisChangeConsumer")).isEqualTo("kinesis");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.eventhubs.EventHubsChangeConsumer")).isEqualTo("eventhubs");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.http.HttpChangeConsumer")).isEqualTo("http");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.infinispan.InfinispanSinkConsumer")).isEqualTo("infinispan");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.instructlab.InstructLabSinkConsumer")).isEqualTo("instructlab");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.jdbc.JdbcChangeConsumer")).isEqualTo("jdbc");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.milvus.MilvusChangeConsumer")).isEqualTo("milvus");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.pravega.PravegaChangeConsumer")).isEqualTo("pravega");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.pubsub.PubSubChangeConsumer")).isEqualTo("pubsub");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.pulsar.PulsarChangeConsumer")).isEqualTo("pulsar");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.qdrant.QdrantChangeConsumer")).isEqualTo("qdrant");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.rabbitmq.RabbitMqStreamChangeConsumer")).isEqualTo("rabbitmq");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.redis.RedisStreamChangeConsumer")).isEqualTo("redis");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.rocketmq.RocketMqChangeConsumer")).isEqualTo("rocketmq");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.sns.SnsChangeConsumer")).isEqualTo("sns");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.sqs.SqsChangeConsumer")).isEqualTo("sqs");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.fluss.FlussChangeConsumer")).isEqualTo("fluss");
    }

    @Test
    public void testResolveSinkType_ShouldHandleOverrides() {
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.nats.jetstream.NatsJetStreamChangeConsumer")).isEqualTo("nats-jetstream");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.nats.streaming.NatsStreamingChangeConsumer")).isEqualTo("nats-streaming");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.pubsub.PubSubLiteChangeConsumer")).isEqualTo("pubsublite");
        assertThat(PipelineMapper.resolveSinkType("io.debezium.server.rabbitmq.RabbitMqStreamNativeChangeConsumer")).isEqualTo("rabbitmqstream");
    }

    @Test
    public void testResolveSinkType_ShouldHandleNullAndUnknown() {
        assertThat(PipelineMapper.resolveSinkType(null)).isNull();
        assertThat(PipelineMapper.resolveSinkType("com.custom.MySink")).isEqualTo("com.custom.MySink");
    }

    @Test
    public void testMapper_ShouldEnableOpenTelemetryWhenConfigured() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var otel = result.getSpec().getRuntime().getMetrics().getOpenTelemetry();
        assertThat(otel.isEnabled()).isTrue();
        assertThat(otel.getCollector().getEndpoint()).isEqualTo("http://otel-collector:4318");
    }

    @Test
    public void testMapper_ShouldNotEnableOpenTelemetryWhenDisabled() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var otel = result.getSpec().getRuntime().getMetrics().getOpenTelemetry();
        assertThat(otel.isEnabled()).isFalse();
    }

    @Test
    @FixFor("debezium/dbz#3042")
    public void testMapper_ShouldTurnOffTracesAndLogsExportersWhenOpenTelemetryIsEnabled() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getEnvironment().getVars())
                .extracting(ContainerEnvVar::getName, ContainerEnvVar::getValue)
                .containsExactlyInAnyOrder(
                        tuple("OTEL_TRACES_EXPORTER", "none"),
                        tuple("OTEL_LOGS_EXPORTER", "none"));
    }

    @Test
    @FixFor("debezium/dbz#3042")
    public void testMapper_ShouldKeepTracesExporterWhenTracesAreEnabled() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        when(pipelineConfigGroup.monitoring().otel().tracesEnabled()).thenReturn(true);
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getEnvironment().getVars())
                .extracting(ContainerEnvVar::getName, ContainerEnvVar::getValue)
                .containsExactly(tuple("OTEL_LOGS_EXPORTER", "none"));
    }

    @Test
    @FixFor("debezium/dbz#3042")
    public void testMapper_ShouldKeepLogsExporterWhenLogsAreEnabled() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        when(pipelineConfigGroup.monitoring().otel().logsEnabled()).thenReturn(true);
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getEnvironment().getVars())
                .extracting(ContainerEnvVar::getName, ContainerEnvVar::getValue)
                .containsExactly(tuple("OTEL_TRACES_EXPORTER", "none"));
    }

    @Test
    @FixFor("debezium/dbz#3042")
    public void testMapper_ShouldKeepBothExportersWhenTracesAndLogsAreEnabled() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        when(pipelineConfigGroup.monitoring().otel().tracesEnabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().logsEnabled()).thenReturn(true);
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getEnvironment().getVars()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#3042")
    public void testMapper_ShouldNotSetOpenTelemetryEnvironmentWhenDisabled() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getEnvironment().getVars()).isEmpty();
    }

    @Test
    public void testMapper_ShouldEnableOpenTelemetryWithoutEndpointWhenNotConfigured() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.empty());
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var otel = result.getSpec().getRuntime().getMetrics().getOpenTelemetry();
        assertThat(otel.isEnabled()).isTrue();
        assertThat(otel.getCollector().getEndpoint()).isNull();
    }

    @Test
    @FixFor("debezium/dbz#2168")
    public void testMapper_ShouldSetOtelIntervalsOnCollectorWhenEnabled() {
        when(pipelineConfigGroup.monitoring().otel().enabled()).thenReturn(true);
        when(pipelineConfigGroup.monitoring().otel().endpoint()).thenReturn(Optional.of("http://otel-collector:4318"));
        when(pipelineConfigGroup.monitoring().otel().jmxIntervalMs()).thenReturn(2000);
        when(pipelineConfigGroup.monitoring().otel().metricExportIntervalMs()).thenReturn(10000);
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var collector = result.getSpec().getRuntime().getMetrics().getOpenTelemetry().getCollector();
        assertThat(collector.getJmxIntervalMs()).isEqualTo(2000);
        assertThat(collector.getMetricExportIntervalMs()).isEqualTo(10000);
    }

    @Test
    @FixFor("debezium/dbz#2168")
    public void testMapper_ShouldNotSetOtelIntervalsWhenDisabled() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var otel = result.getSpec().getRuntime().getMetrics().getOpenTelemetry();
        assertThat(otel.isEnabled()).isFalse();
    }

    @Test
    @FixFor("debezium/dbz#1963")
    public void testMapper_ShouldExtractFormatFromSourceAdditionalProperties() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL,
                Map.of(
                        DATABASE, "customers",
                        USERNAME, "sa"),
                Map.of(
                        "debezium.format.key", "json",
                        "debezium.format.key.schemas.enable", "false",
                        "debezium.format.value", "json",
                        "debezium.format.value.schemas.enable", "false",
                        "snapshot.mode", "when_needed"));

        var result = pipelineMapper.map(pipeline);

        var format = result.getSpec().getFormat();
        assertThat(format.getKey().getType()).isEqualTo("json");
        assertThat(format.getKey().getConfig().getProps()).containsEntry("schemas.enable", "false");
        assertThat(format.getValue().getType()).isEqualTo("json");
        assertThat(format.getValue().getConfig().getProps()).containsEntry("schemas.enable", "false");

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("snapshot.mode", "when_needed")
                .doesNotContainKeys(
                        "debezium.format.key",
                        "debezium.format.key.schemas.enable",
                        "debezium.format.value",
                        "debezium.format.value.schemas.enable");
    }

    @Test
    @FixFor("debezium/dbz#1963")
    public void testMapper_ShouldDefaultFormatWhenNotConfigured() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        var format = result.getSpec().getFormat();
        assertThat(format.getKey().getType()).isEqualTo("json");
        assertThat(format.getKey().getConfig().getProps()).isEmpty();
        assertThat(format.getValue().getType()).isEqualTo("json");
        assertThat(format.getValue().getConfig().getProps()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#1963")
    public void testMapper_ShouldNotExtractFormatOptionsWithoutParentConfiguration() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL,
                Map.of(
                        DATABASE, "customers",
                        USERNAME, "sa"),
                Map.of(
                        "debezium.format.value.schemas.enable", "false",
                        "snapshot.mode", "when_needed"));

        var result = pipelineMapper.map(pipeline);

        var format = result.getSpec().getFormat();
        assertThat(format.getValue().getType()).isEqualTo("json");
        assertThat(format.getValue().getConfig().getProps()).isEmpty();

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("debezium.format.value.schemas.enable", "false")
                .containsEntry("snapshot.mode", "when_needed");
    }

    @Test
    @FixFor("debezium/dbz#2112")
    public void testMapper_ShouldHandleTransformWithEmptyPredicate() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var predicate = mock(io.debezium.platform.domain.views.Predicate.class);
        when(predicate.getType()).thenReturn(null);
        when(predicate.getConfig()).thenReturn(null);
        when(predicate.isNegate()).thenReturn(false);

        var transform = mock(Transform.class);
        when(transform.getId()).thenReturn(1L);
        when(transform.getType()).thenReturn("io.debezium.transforms.ExtractNewRecordState");
        when(transform.getConfig()).thenReturn(Map.of("delete.handling.mode", "none"));
        when(transform.getPredicate()).thenReturn(predicate);
        when(pipeline.getTransforms()).thenReturn(List.of(transform));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getTransforms()).hasSize(1);
        assertThat(result.getSpec().getTransforms().get(0).getType())
                .isEqualTo("io.debezium.transforms.ExtractNewRecordState");
        assertThat(result.getSpec().getPredicates()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#1851")
    public void testMapper_ShouldSetPodImagePullSecretsWhenConfigured() {
        when(pipelineConfigGroup.server().imagePullSecrets()).thenReturn(Optional.of(List.of("regcred", "srv")));
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getTemplates().getPod().getImagePullSecrets())
                .extracting(LocalObjectReference::getName)
                .containsExactly("regcred", "srv");
    }

    @Test
    @FixFor("debezium/dbz#1851")
    public void testMapper_ShouldNotSetPodImagePullSecretsWhenEmpty() {
        when(pipelineConfigGroup.server().imagePullSecrets()).thenReturn(Optional.of(List.of()));
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getTemplates().getPod().getImagePullSecrets()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#1851")
    public void testMapper_ShouldNotSetPodImagePullSecretsWhenNotConfigured() {
        when(pipelineConfigGroup.server().imagePullSecrets()).thenReturn(Optional.empty());
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getRuntime().getTemplates().getPod().getImagePullSecrets()).isEmpty();
    }

    @Test
    @FixFor("debezium/dbz#2536")
    public void testMapperShouldEnableHttpNotificationChannelWithCallbackUrl() {
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("notification.enabled.channels", "log,http")
                .containsEntry("notification.http.url",
                        "http://conductor:8080/api/internal/pipelines/1/notifications")
                .containsEntry("notification.http.timeout.ms", "5000")
                .containsEntry("notification.http.retries", "2")
                .containsEntry("notification.http.allow.private.networks", "true");
    }

    @Test
    @FixFor("debezium/dbz#3003")
    public void testMapperDoesNotSetAuthorizationPropertyWhenSecretUnconfigured() {
        // Default setUp(): no secret configured. The generated resource must carry no such
        // property, byte-identical to the pre-feature output (NFR-5).
        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .doesNotContainKey("notification.http.authorization");
    }

    @Test
    @FixFor("debezium/dbz#3003")
    public void testMapperSetsAuthorizationPropertyWhenSecretConfigured() {
        when(securityConfigGroup.internalCredential().secret()).thenReturn(Optional.of("shhh"));
        when(internalCredentialService.mintAuthorizationHeader(1L)).thenReturn("Bearer minted-credential");
        pipelineMapper = createMapper();

        var pipeline = mockPipelineWithSource(ConnectionEntity.Type.POSTGRESQL, Map.of(
                DATABASE, "customers",
                USERNAME, "sa"));

        var result = pipelineMapper.map(pipeline);

        assertThat(result.getSpec().getSource().getConfig().getProps())
                .containsEntry("notification.http.authorization", "Bearer minted-credential")
                // The callback URL itself must still carry no credential.
                .containsEntry("notification.http.url",
                        "http://conductor:8080/api/internal/pipelines/1/notifications");
    }

    private PipelineMapper createMapper() {
        return new PipelineMapper(pipelineConfigGroup, tableNameResolver, buildMetrics(pipelineConfigGroup),
                snapshotMonitoringConfigGroup, securityConfigGroup, internalCredentialService, vaultService);
    }

    private static Metrics buildMetrics(PipelineConfigGroup config) {
        var metricsBuilder = new MetricsBuilder();
        var otelStrategy = new OpenTelemetryExporterStrategy();
        if (otelStrategy.isApplicable(config)) {
            otelStrategy.apply(metricsBuilder, config);
        }
        return metricsBuilder.build();
    }

    private PipelineFlat mockPipelineWithSource(ConnectionEntity.Type type, Map<String, Object> connectionConfig) {
        return mockPipelineWithSource(type, connectionConfig, Map.of());
    }

    private PipelineFlat mockPipelineWithSource(ConnectionEntity.Type type, Map<String, Object> connectionConfig,
                                                Map<String, Object> sourceConfig) {
        var pipeline = mock(PipelineFlat.class);
        var source = mock(SourceFlat.class);
        var destination = mock(DestinationFlat.class);
        var connection = mock(Connection.class);

        when(connection.getType()).thenReturn(type);
        when(connection.getConfig()).thenReturn(connectionConfig);

        when(source.getConnection()).thenReturn(connection);
        when(source.getConfig()).thenReturn(sourceConfig);

        when(pipeline.getSource()).thenReturn(source);
        when(pipeline.getDestination()).thenReturn(destination);
        when(pipeline.getDefaultLogLevel()).thenReturn("INFO");
        when(pipeline.getLogLevels()).thenReturn(Map.of());
        when(pipeline.getId()).thenReturn(1L);

        return pipeline;
    }
}

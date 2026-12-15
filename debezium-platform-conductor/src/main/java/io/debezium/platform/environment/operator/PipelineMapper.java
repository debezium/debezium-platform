/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.operator;

import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.DATABASE;
import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.DEBEZIUM_DATABASE_NAME_CONFIG;
import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.DEBEZIUM_DATABASE_USERNAME_CONFIG;
import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.DEBEZIUM_SQLSERVER_DATABASE_NAME_CONFIG;
import static io.debezium.platform.environment.database.DatabaseConnectionConfiguration.USERNAME;
import static io.debezium.platform.environment.database.DatabaseConnectionFactory.DATABASE_CONNECTION_CONFIGURATION_PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;

import io.debezium.operator.api.model.ConfigProperties;
import io.debezium.operator.api.model.DebeziumServer;
import io.debezium.operator.api.model.DebeziumServerBuilder;
import io.debezium.operator.api.model.DebeziumServerSpecBuilder;
import io.debezium.operator.api.model.Format;
import io.debezium.operator.api.model.FormatBuilder;
import io.debezium.operator.api.model.FormatType;
import io.debezium.operator.api.model.FormatTypeBuilder;
import io.debezium.operator.api.model.Predicate;
import io.debezium.operator.api.model.PredicateBuilder;
import io.debezium.operator.api.model.Quarkus;
import io.debezium.operator.api.model.QuarkusBuilder;
import io.debezium.operator.api.model.Sink;
import io.debezium.operator.api.model.SinkBuilder;
import io.debezium.operator.api.model.Transformation;
import io.debezium.operator.api.model.TransformationBuilder;
import io.debezium.operator.api.model.runtime.Runtime;
import io.debezium.operator.api.model.runtime.RuntimeApiBuilder;
import io.debezium.operator.api.model.runtime.RuntimeBuilder;
import io.debezium.operator.api.model.runtime.RuntimeEnvironment;
import io.debezium.operator.api.model.runtime.metrics.Metrics;
import io.debezium.operator.api.model.runtime.templates.ContainerEnvVar;
import io.debezium.operator.api.model.runtime.templates.ContainerTemplate;
import io.debezium.operator.api.model.runtime.templates.PodTemplate;
import io.debezium.operator.api.model.runtime.templates.Probe;
import io.debezium.operator.api.model.runtime.templates.Probes;
import io.debezium.operator.api.model.runtime.templates.Templates;
import io.debezium.operator.api.model.source.Offset;
import io.debezium.operator.api.model.source.OffsetBuilder;
import io.debezium.operator.api.model.source.SchemaHistory;
import io.debezium.operator.api.model.source.SchemaHistoryBuilder;
import io.debezium.operator.api.model.source.Source;
import io.debezium.operator.api.model.source.SourceBuilder;
import io.debezium.operator.api.model.source.storage.CustomStoreBuilder;
import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.SecurityConfigGroup;
import io.debezium.platform.config.SnapshotMonitoringConfigGroup;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.InternalCredentialService;
import io.debezium.platform.domain.VaultService;
import io.debezium.platform.domain.views.Transform;
import io.debezium.platform.domain.views.flat.PipelineFlat;
import io.debezium.platform.environment.operator.configuration.TableNameResolver;
import io.fabric8.kubernetes.api.model.LocalObjectReference;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;

@ApplicationScoped
public class PipelineMapper {

    private static final String SIGNAL_ENABLED_CHANNELS_CONFIG = "signal.enabled.channels";
    private static final String NOTIFICATION_ENABLED_CHANNELS_CONFIG = "notification.enabled.channels";
    private static final String NOTIFICATION_HTTP_URL_CONFIG = "notification.http.url";
    private static final String NOTIFICATION_HTTP_TIMEOUT_CONFIG = "notification.http.timeout.ms";
    private static final String NOTIFICATION_HTTP_RETRIES_CONFIG = "notification.http.retries";
    private static final String NOTIFICATION_HTTP_ALLOW_PRIVATE_NETWORKS_CONFIG = "notification.http.allow.private.networks";
    private static final String FORMAT_KEY_CONFIG = "debezium.format.key";
    private static final String FORMAT_VALUE_CONFIG = "debezium.format.value";
    private static final String FORMAT_HEADER_CONFIG = "debezium.format.header";
    private static final String NOTIFICATION_HTTP_AUTHORIZATION_CONFIG = "notification.http.authorization";
    private static final String DEFAULT_SIGNAL_CHANNELS = "source,in-process";
    private static final String CALLBACK_URL_FORMAT = "http://%s:%d/api/internal/pipelines/%d/notifications";
    private static final String PREDICATE_PREFIX = "p";
    private static final String PREDICATE_ALIAS_FORMAT = "%s%s";
    private static final String QUARKUS_LOG_CATEGORY_FORMAT = "log.category.\"%s\".level";
    private static final String MIN_LOG_LEVEL = "TRACE";
    private static final String LOG_MIN_LEVEL_PROP_NAME = "log.min-level";
    private static final String LOG_LEVEL_PROP_NAME = "log.level";
    private static final String LOG_CONSOLE_JSON_PROP_NAME = "log.console.json";
    private static final String OTEL_TRACES_EXPORTER_ENV = "OTEL_TRACES_EXPORTER";
    private static final String OTEL_LOGS_EXPORTER_ENV = "OTEL_LOGS_EXPORTER";
    private static final String OTEL_EXPORTER_NONE = "none";
    private static final List<String> RESOLVABLE_CONFIGS = List.of("jdbc.schema.history.table.name", "jdbc.offset.table.name");

    private static final String KAFKA_CONNECTION_CONFIGURATION_PREFIX = "producer.";
    private static final String MONGODB_CONNECTION_CONFIGURATION_PREFIX = "mongodb.";
    private static final String PULSAR_CONNECTION_CONFIGURATION_PREFIX = "pulsar.client.";
    private static final String RABBITMQ_CONNECTION_CONFIGURATION_PREFIX = "rabbitmq.connection.";
    private static final String RABBITMQ_STREAM_CONNECTION_CONFIGURATION_PREFIX = "rabbitmqstream.connection.";
    private static final String JDBC_CONNECTION_CONFIGURATION_PREFIX = "connection.";

    private static final String SERVER_SINK_FQCN_PREFIX = "io.debezium.server.";
    private static final Map<String, String> SINK_TYPE_OVERRIDES = Map.of(
            "io.debezium.server.pubsub.PubSubLiteChangeConsumer", "pubsublite",
            "io.debezium.server.rabbitmq.RabbitMqStreamNativeChangeConsumer", "rabbitmqstream",
            "io.debezium.server.nats.jetstream.NatsJetStreamChangeConsumer", "nats-jetstream",
            "io.debezium.server.nats.streaming.NatsStreamingChangeConsumer", "nats-streaming");

    final PipelineConfigGroup pipelineConfigGroup;
    final TableNameResolver tableNameResolver;
    final Metrics metrics;
    final SnapshotMonitoringConfigGroup snapshotMonitoringConfigGroup;
    final SecurityConfigGroup securityConfigGroup;
    final InternalCredentialService internalCredentialService;
    final VaultService vaultService;

    public PipelineMapper(PipelineConfigGroup pipelineConfigGroup,
                          TableNameResolver tableNameResolver,
                          Metrics metrics,
                          SnapshotMonitoringConfigGroup snapshotMonitoringConfigGroup,
                          SecurityConfigGroup securityConfigGroup,
                          InternalCredentialService internalCredentialService,
                          VaultService vaultService) {
        this.pipelineConfigGroup = pipelineConfigGroup;
        this.tableNameResolver = tableNameResolver;
        this.metrics = metrics;
        this.snapshotMonitoringConfigGroup = snapshotMonitoringConfigGroup;
        this.securityConfigGroup = securityConfigGroup;
        this.internalCredentialService = internalCredentialService;
        this.vaultService = vaultService;
    }

    public DebeziumServer map(PipelineFlat pipeline) {

        var dsQuarkus = createQuarkus(pipeline);

        var dsRuntime = createRuntime();

        var dsSourceMapping = createSource(pipeline);

        var dsSink = createSink(pipeline);

        List<Transformation> transformations = pipeline.getTransforms().stream()
                .map(this::buildTransformation)
                .toList();

        Map<String, Predicate> predicates = pipeline.getTransforms().stream()
                .filter(this::hasPredicate)
                .collect(Collectors.toMap(
                        this::getPredicateName,
                        this::buildPredicate));

        var specBuilder = new DebeziumServerSpecBuilder()
                .withQuarkus(dsQuarkus)
                .withRuntime(dsRuntime)
                .withSource(dsSourceMapping.source())
                .withSink(dsSink)
                .withFormat(dsSourceMapping.format())
                .withTransforms(transformations)
                .withPredicates(predicates);

        // Only set image if configured, otherwise let operator's ServerImageProvider determine it
        pipelineConfigGroup.server().image().ifPresent(specBuilder::withImage);

        // debezium/dbz#2596: a pipeline whose configuration holds vault references says which
        // vaults and how to log in to the secret store; the operator gives its pod the token and
        // the settings. One without a reference is unchanged. The offset store and the schema
        // history are part of it: their settings are copied into every resource.
        PipelineVaults.of(pipelineConfigGroup.vault(), pipeline,
                List.of(pipelineConfigGroup.offset().storage().config(), pipelineConfigGroup.schema().config()),
                vaultService::findRegistered)
                .ifPresent(specBuilder::withVault);

        return new DebeziumServerBuilder()
                .withMetadata(new ObjectMetaBuilder()
                        .withName(pipeline.getName())
                        .withLabels(createLabels(pipeline))
                        .build())
                .withSpec(specBuilder.build())
                .build();
    }

    private Map<String, String> createLabels(PipelineFlat pipeline) {
        Map<String, String> labels = new HashMap<>(pipelineConfigGroup.labels());
        labels.put(OperatorPipelineController.LABEL_DBZ_CONDUCTOR_ID, pipeline.getId().toString());
        return labels;
    }

    private Quarkus createQuarkus(PipelineFlat pipeline) {
        var quarkusConfig = new ConfigProperties();

        Map<String, Object> basicLogProperties = Map.of(
                LOG_LEVEL_PROP_NAME, pipeline.getDefaultLogLevel(),
                LOG_MIN_LEVEL_PROP_NAME, MIN_LOG_LEVEL,
                LOG_CONSOLE_JSON_PROP_NAME, false);

        quarkusConfig.setAllProps(basicLogProperties);
        quarkusConfig.setAllProps(extractCategoriesLogs(pipeline));

        return new QuarkusBuilder()
                .withConfig(quarkusConfig)
                .build();
    }

    private Runtime createRuntime() {
        var healthConfig = pipelineConfigGroup.health();

        var livenessProbe = new Probe();
        livenessProbe.setInitialDelaySeconds(healthConfig.liveness().initialDelaySeconds());
        livenessProbe.setPeriodSeconds(healthConfig.liveness().periodSeconds());
        livenessProbe.setTimeoutSeconds(healthConfig.liveness().timeoutSeconds());
        livenessProbe.setFailureThreshold(healthConfig.liveness().failureThreshold());

        var readinessProbe = new Probe();
        readinessProbe.setInitialDelaySeconds(healthConfig.readiness().initialDelaySeconds());
        readinessProbe.setPeriodSeconds(healthConfig.readiness().periodSeconds());
        readinessProbe.setTimeoutSeconds(healthConfig.readiness().timeoutSeconds());
        readinessProbe.setFailureThreshold(healthConfig.readiness().failureThreshold());

        var probes = new Probes();
        probes.setLiveness(livenessProbe);
        probes.setReadiness(readinessProbe);

        var container = new ContainerTemplate();
        container.setProbes(probes);

        var templates = new Templates();
        templates.setContainer(container);

        pipelineConfigGroup.server().imagePullSecrets()
                .map(names -> names.stream()
                        .filter(name -> name != null && !name.isBlank())
                        .toList())
                .filter(names -> !names.isEmpty())
                .ifPresent(names -> templates.setPod(createPodTemplate(names)));

        var runtimeBuilder = new RuntimeBuilder()
                .withApi(new RuntimeApiBuilder().withEnabled().build())
                .withMetrics(metrics)
                .withTemplates(templates);

        if (metrics.getOpenTelemetry().isEnabled()) {
            runtimeBuilder.withEnvironment(createOpenTelemetryEnvironment());
        }

        return runtimeBuilder.build();
    }

    /**
     * The OpenTelemetry agent attached to Debezium Server exports traces and logs by default, next to
     * the metrics the operator asks it for. A collector without a pipeline for these two signals
     * rejects them, and the agent then logs an export failure for every batch. The exporter of each
     * signal is therefore turned off, unless the signal is enabled in the configuration.
     */
    private RuntimeEnvironment createOpenTelemetryEnvironment() {
        var otelConfig = pipelineConfigGroup.monitoring().otel();
        var vars = new ArrayList<ContainerEnvVar>();

        if (!otelConfig.tracesEnabled()) {
            vars.add(createEnvVar(OTEL_TRACES_EXPORTER_ENV, OTEL_EXPORTER_NONE));
        }
        if (!otelConfig.logsEnabled()) {
            vars.add(createEnvVar(OTEL_LOGS_EXPORTER_ENV, OTEL_EXPORTER_NONE));
        }

        var environment = new RuntimeEnvironment();
        environment.setVars(vars);
        return environment;
    }

    private static ContainerEnvVar createEnvVar(String name, String value) {
        var envVar = new ContainerEnvVar();
        envVar.setName(name);
        envVar.setValue(value);
        return envVar;
    }

    private Sink createSink(PipelineFlat pipeline) {

        var sink = pipeline.getDestination();
        var sinkConfig = new ConfigProperties();

        if (sink.getConnection() != null) { // backward compatibility
            String configPrefix = prefixResolver(sink.getConnection().getType());
            sink.getConnection().getConfig().forEach((configName, configValue) -> sinkConfig.setProps(configPrefix + configName, configValue));
        }

        sinkConfig.setAllProps(sink.getConfig());

        return new SinkBuilder()
                .withType(resolveSinkType(sink.getType()))
                .withConfig(sinkConfig)
                .build();
    }

    /**
     * Result of mapping a pipeline's source: the {@link Source} spec itself, plus the
     * {@link Format} extracted from its {@code debezium.format.*} additional properties
     * (see {@link #extractFormat(Map)}).
     */
    private record SourceMapping(Source source, Format format) {
    }

    private SourceMapping createSource(PipelineFlat pipeline) {

        var source = pipeline.getSource();
        var sourceConfig = new ConfigProperties();

        if (source.getConnection() != null) { // backward compatibility
            ConnectionEntity.Type connectionType = source.getConnection().getType();
            String configPrefix = prefixResolver(connectionType);
            source.getConnection().getConfig()
                    .forEach((configName, configValue) -> sourceConfig.setProps(getName(connectionType, configName, configPrefix), configValue));
        }

        Map<String, Object> additionalProperties = new HashMap<>(source.getConfig());
        Format dsFormat = extractFormat(additionalProperties);

        sourceConfig.setAllProps(additionalProperties);
        sourceConfig.setProps(SIGNAL_ENABLED_CHANNELS_CONFIG, DEFAULT_SIGNAL_CHANNELS);
        configureSnapshotNotifications(sourceConfig, pipeline);

        var dsSource = new SourceBuilder()
                .withSourceClass(source.getType())
                .withOffset(getOffset(pipeline))
                .withSchemaHistory(getSchemaHistory(pipeline))
                .withConfig(sourceConfig)
                .build();

        return new SourceMapping(dsSource, dsFormat);
    }

    /**
     * Extracts {@code debezium.format.(key|value|header)} and, when that parent property is
     * present, its {@code debezium.format.(key|value|header).*} entries from the source's
     * additional properties into a {@link Format}, removing them from
     * {@code additionalProperties} so they are not also emitted under
     * {@code debezium.source.*} (see debezium/dbz#1963).
     *
     * <p>This is an interim solution: it lets users configure the message format (e.g. Avro
     * with a schema registry, or disabling the JSON schema envelope) per-pipeline today,
     * through the source's additional properties, until format becomes a first-class,
     * reusable resource of its own.
     */
    private static Format extractFormat(Map<String, Object> additionalProperties) {
        var formatBuilder = new FormatBuilder();

        extractFormatType(additionalProperties, FORMAT_KEY_CONFIG).ifPresent(formatBuilder::withKey);
        extractFormatType(additionalProperties, FORMAT_VALUE_CONFIG).ifPresent(formatBuilder::withValue);
        extractFormatType(additionalProperties, FORMAT_HEADER_CONFIG).ifPresent(formatBuilder::withHeader);

        return formatBuilder.build();
    }

    private static Optional<FormatType> extractFormatType(Map<String, Object> additionalProperties, String parentConfig) {
        Object type = additionalProperties.remove(parentConfig);
        if (type == null) {
            return Optional.empty();
        }

        var formatConfig = new ConfigProperties();
        String nestedPrefix = parentConfig + ".";

        Iterator<Map.Entry<String, Object>> iterator = additionalProperties.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Object> entry = iterator.next();
            if (entry.getKey().startsWith(nestedPrefix)) {
                String nestedKey = entry.getKey().substring(nestedPrefix.length());
                formatConfig.setProps(nestedKey, entry.getValue());
                iterator.remove();
            }
        }

        return Optional.of(new FormatTypeBuilder()
                .withType(type.toString())
                .withConfig(formatConfig)
                .build());
    }

    /**
     * Enables the snapshot-monitoring notification channels on the source and injects the callback
     * URL pointing back at this Conductor's internal ingestion endpoint (DDD-68). The values
     * come from {@link SnapshotMonitoringConfigGroup} so they can be overridden per deployment; the
     * pipeline id is baked into the URL as a path parameter.
     */
    private void configureSnapshotNotifications(ConfigProperties sourceConfig, PipelineFlat pipeline) {
        var notification = snapshotMonitoringConfigGroup.notification();
        sourceConfig.setProps(NOTIFICATION_ENABLED_CHANNELS_CONFIG, notification.channels());
        sourceConfig.setProps(NOTIFICATION_HTTP_URL_CONFIG, callbackUrl(notification, pipeline.getId()));
        sourceConfig.setProps(NOTIFICATION_HTTP_TIMEOUT_CONFIG, String.valueOf(notification.timeoutMs()));
        sourceConfig.setProps(NOTIFICATION_HTTP_RETRIES_CONFIG, String.valueOf(notification.retries()));
        // The callback always targets the in-cluster Conductor Service (a site-local ClusterIP), so the
        // channel's SSRF guard must permit private networks; otherwise it rejects the callback URL. This
        // is intrinsic to how the platform wires the callback and is not a per-pipeline option.
        sourceConfig.setProps(NOTIFICATION_HTTP_ALLOW_PRIVATE_NETWORKS_CONFIG, Boolean.TRUE.toString());

        // debezium/dbz#3003: provisioned whenever the secret is configured, NOT when IAM is
        // enabled. A credential nothing is yet verifying is inert, so this can be staged ahead of
        // enforcement, and pipeline pod rolls happen on the operator's own schedule rather than
        // being forced by the moment enforcement is switched on. With no secret configured, the
        // generated resource carries no such property and is unchanged from before this feature.
        if (securityConfigGroup.internalCredential().secret().isPresent()) {
            sourceConfig.setProps(NOTIFICATION_HTTP_AUTHORIZATION_CONFIG,
                    internalCredentialService.mintAuthorizationHeader(pipeline.getId()));
        }
    }

    /**
     * Builds the callback URL from the bare Conductor service name. The Debezium Server pipeline runs
     * in the same namespace as the Conductor (the operator applies the DebeziumServer resource in the
     * Conductor's own namespace), so Kubernetes DNS resolves the bare service name from the pipeline
     * pod without needing a fully qualified name.
     */
    private String callbackUrl(SnapshotMonitoringConfigGroup.NotificationConfigGroup notification, Long pipelineId) {
        return String.format(CALLBACK_URL_FORMAT,
                notification.serviceName(),
                notification.port(),
                pipelineId);
    }

    private static String getName(ConnectionEntity.Type connectionType, String configName, String configPrefix) {
        return switch (configName) {
            case USERNAME -> configPrefix + DEBEZIUM_DATABASE_USERNAME_CONFIG;
            case DATABASE -> configPrefix + databaseNameConfig(connectionType);
            default -> configPrefix + configName;
        };
    }

    private static String databaseNameConfig(ConnectionEntity.Type connectionType) {
        if (connectionType == ConnectionEntity.Type.SQLSERVER) {
            return DEBEZIUM_SQLSERVER_DATABASE_NAME_CONFIG;
        }
        return DEBEZIUM_DATABASE_NAME_CONFIG;
    }

    /**
     * Resolves the Debezium Server sink type from a fully qualified class name to the short
     * {@code @Named} identifier expected by {@code debezium.sink.type}.
     *
     * <p>The general rule extracts the first package segment after {@code io.debezium.server.}:
     * <ul>
     *   <li>{@code io.debezium.server.kafka.KafkaChangeConsumer} &rarr; {@code kafka}</li>
     *   <li>{@code io.debezium.server.kinesis.KinesisChangeConsumer} &rarr; {@code kinesis}</li>
     *   <li>{@code io.debezium.server.fluss.FlussChangeConsumer} &rarr; {@code fluss}</li>
     * </ul>
     *
     * <p>A few consumers use multi-level packages or share a package with another consumer,
     * making the heuristic insufficient. These are handled via {@link #SINK_TYPE_OVERRIDES}:
     * <ul>
     *   <li>{@code io.debezium.server.nats.jetstream.NatsJetStreamChangeConsumer} &rarr; {@code nats-jetstream}</li>
     *   <li>{@code io.debezium.server.pubsub.PubSubLiteChangeConsumer} &rarr; {@code pubsublite}</li>
     *   <li>{@code io.debezium.server.rabbitmq.RabbitMqStreamNativeChangeConsumer} &rarr; {@code rabbitmqstream}</li>
     * </ul>
     *
     * <p>If the type is already a short name (no dots), it is returned as-is for backward compatibility.
     *
     * @param type the sink type, either a FQCN or an already-resolved short name
     * @return the short sink type identifier
     */
    static String resolveSinkType(String type) {
        if (type == null || !type.contains(".")) {
            return type;
        }

        String override = SINK_TYPE_OVERRIDES.get(type);
        if (override != null) {
            return override;
        }

        if (type.startsWith(SERVER_SINK_FQCN_PREFIX)) {
            String afterPrefix = type.substring(SERVER_SINK_FQCN_PREFIX.length());
            int dotIndex = afterPrefix.indexOf('.');
            if (dotIndex > 0) {
                return afterPrefix.substring(0, dotIndex);
            }
        }

        return type;
    }

    private String prefixResolver(ConnectionEntity.Type connectionType) {
        return switch (connectionType) {
            case ORACLE, MYSQL, MARIADB, SQLSERVER, POSTGRESQL -> DATABASE_CONNECTION_CONFIGURATION_PREFIX;
            case MONGODB -> MONGODB_CONNECTION_CONFIGURATION_PREFIX;
            case KAFKA -> KAFKA_CONNECTION_CONFIGURATION_PREFIX;
            case AMAZON_KINESIS, APACHE_ROCKETMQ, QDRANT, MILVUS, INFINISPAN, PRAVEGA, NATS_JETSTREAM, NATS_STREAMING, REDIS, AZURE_EVENTS_HUBS, HTTP, GOOGLE_PUB_SUB,
                    AMAZON_SQS ->
                "";
            case APACHE_PULSAR -> PULSAR_CONNECTION_CONFIGURATION_PREFIX;
            case JDBC -> JDBC_CONNECTION_CONFIGURATION_PREFIX;
            case RABBITMQ_STREAM -> RABBITMQ_CONNECTION_CONFIGURATION_PREFIX;
            case RABBITMQ_NATIVE_STREAM -> RABBITMQ_STREAM_CONNECTION_CONFIGURATION_PREFIX;
        };
    }

    private Map<String, Object> extractCategoriesLogs(PipelineFlat pipeline) {
        return pipeline.getLogLevels().entrySet().stream()
                .collect(Collectors.toMap(
                        entry -> toQuarkusFormat(entry.getKey()),
                        Map.Entry::getValue,
                        (v1, v2) -> v1,
                        HashMap::new));
    }

    private Predicate buildPredicate(Transform transform) {

        var predicateConfig = new ConfigProperties();
        predicateConfig.setAllProps(transform.getPredicate().getConfig());

        return new PredicateBuilder()
                .withType(transform.getPredicate().getType())
                .withConfig(predicateConfig)
                .build();
    }

    private Transformation buildTransformation(Transform transform) {

        var transformConfig = new ConfigProperties();
        transformConfig.setAllProps(transform.getConfig());

        var builder = new TransformationBuilder()
                .withType(transform.getType())
                .withConfig(transformConfig);

        if (hasPredicate(transform)) {
            builder.withPredicate(getPredicateName(transform))
                    .withNegate(transform.getPredicate().isNegate());
        }

        return builder.build();
    }

    private boolean hasPredicate(Transform transform) {
        return transform.getPredicate() != null && transform.getPredicate().getType() != null;
    }

    private String getPredicateName(Transform transform) {
        return String.format(PREDICATE_ALIAS_FORMAT, PREDICATE_PREFIX, transform.getId());
    }

    private SchemaHistory getSchemaHistory(PipelineFlat pipeline) {

        var pipelineSchemaHistoryConfigs = pipelineConfigGroup.schema().config();
        var schemaHistoryType = pipelineConfigGroup.schema().internal();

        Map<String, String> schemaHistoryStorageConfigs = new HashMap<>(pipelineSchemaHistoryConfigs);
        ConfigProperties schemaHistoryProps = new ConfigProperties();
        schemaHistoryStorageConfigs.forEach(schemaHistoryProps::setProps);

        RESOLVABLE_CONFIGS.forEach(
                prop -> schemaHistoryProps.setProps(prop, tableNameResolver.resolve(pipeline, schemaHistoryStorageConfigs.get(prop))));

        return new SchemaHistoryBuilder().withStore(new CustomStoreBuilder()
                .withType(schemaHistoryType)
                .withConfig(schemaHistoryProps)
                .build()).build();
    }

    private Offset getOffset(PipelineFlat pipeline) {

        var pipelineOffsetConfigs = pipelineConfigGroup.offset().storage().config();
        var offsetType = pipelineConfigGroup.offset().storage().type();

        Map<String, String> offsetStorageConfigs = new HashMap<>(pipelineOffsetConfigs);
        ConfigProperties offsetStorageProps = new ConfigProperties();
        offsetStorageConfigs.forEach(offsetStorageProps::setProps);

        RESOLVABLE_CONFIGS.forEach(
                prop -> offsetStorageProps.setProps(prop, tableNameResolver.resolve(pipeline, pipelineOffsetConfigs.get(prop))));

        return new OffsetBuilder().withStore(new CustomStoreBuilder()
                .withType(offsetType)
                .withConfig(offsetStorageProps)
                .build()).build();
    }

    private static String toQuarkusFormat(String key) {
        return String.format(PipelineMapper.QUARKUS_LOG_CATEGORY_FORMAT, key);
    }

    private static PodTemplate createPodTemplate(List<String> imagePullSecretNames) {
        var pod = new PodTemplate();
        pod.setImagePullSecrets(imagePullSecretNames.stream()
                .map(LocalObjectReference::new)
                .toList());
        return pod;
    }
}

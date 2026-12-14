This chart will install the components required to run the Debezium Platform.

1. Conductor: The back-end component which provides a set of APIs to orchestrate and control Debezium deployments.
2. Stage: The front-end component which provides a user interface to interact with the Conductor.
3. Debezium operator: operator that manages the creation of Debezium Server custom resource.
4. [Optional] PostgreSQL database used by conductor to store its data.
5. [Optional] Strimzi operator: operator for creating Kakfa cluster. In case you want to use a Kafka destination in you
   pipeline.

When monitoring is enabled, the chart also creates:
1. An `OpenTelemetryCollector` custom resource, which requires the OpenTelemetry Operator to already be installed.
2. [Optional] A `ServiceMonitor`, which requires the Prometheus Operator to already be installed.

More details in the [Monitoring](#monitoring) section. 

# Prerequisites

The chart use an ingress to expose `debezium-stage (UI)` and `debezium-conductor (backend)`,
this will require to have
an [ingress controller](https://kubernetes.io/docs/concepts/services-networking/ingress-controllers/) installed in you
cluster.
You need also to have domain that must point to the cluster IP and then configure the `domain.name` property in
you `values.yaml` with your domain.

### Monitoring

The platform's built-in monitoring features require an OpenTelemetry Collector to collect metrics from Debezium Server instances. 
The following operators must be installed in the cluster **before** deploying the chart with monitoring enabled (`monitoring.otel.enabled: true`):

1. **[OpenTelemetry Operator](https://github.com/open-telemetry/opentelemetry-operator)** — manages the `OpenTelemetryCollector` custom resource that the chart creates.
   Install via Helm:
   ```shell
   helm repo add open-telemetry https://open-telemetry.github.io/opentelemetry-helm-charts
   helm install opentelemetry-operator open-telemetry/opentelemetry-operator
   ```

2. **[Prometheus Operator](https://github.com/prometheus-operator/prometheus-operator)** (optional) — required only if you want the chart to create a `ServiceMonitor` for automatic Prometheus scraping (`monitoring.prometheus.serviceMonitor.enabled: true`). 
3. Commonly installed via the [kube-prometheus-stack](https://github.com/prometheus-community/helm-charts/tree/main/charts/kube-prometheus-stack) chart:
   ```shell
   helm repo add prometheus-community https://prometheus-community.github.io/helm-charts
   helm install kube-prometheus-stack prometheus-community/kube-prometheus-stack
   ```

> **Note:** When monitoring is enabled you must set `monitoring.prometheus.url` to point to your Prometheus instance
> so that the conductor can query metrics. This is required regardless of how Prometheus was installed (operator, standalone, etc.).
> For example, if you installed `kube-prometheus-stack` in the `monitoring` namespace with default settings:
> ```yaml
> monitoring:
>   prometheus:
>     url: "http://kube-prometheus-stack-prometheus.monitoring.svc.cluster.local:9090"
> ```

> **Note:** The OTel Collector must include the **Prometheus exporter**. The base `otelcol` distribution
> includes it, but when the OTel Operator is installed via Helm it defaults to the `otelcol-k8s` distribution
> which does **not**. If your operator uses the `k8s` distribution, set `monitoring.otel.collector.image`
> to override it with the base or contrib image, e.g.:
> - Base: `ghcr.io/open-telemetry/opentelemetry-collector-releases/opentelemetry-collector:0.152.0`
> - Contrib: `ghcr.io/open-telemetry/opentelemetry-collector-releases/opentelemetry-collector-contrib:0.152.0`
>
> See [opentelemetry-collector-releases](https://github.com/open-telemetry/opentelemetry-collector-releases) for available distributions and their included components.

### Configurations

| Name                                       | Description                                                                                                                                                                           | Default                                    |
|:-------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------|
| domain.name                                | domain used as ingress host                                                                                                                                                           | ""                                         |
| domain.url                                 | domain used as ingress host (DEPRECATED). Use `domain.name` instead.)                                                                                                                 | ""                                         |
| domain.scheme                              | Scheme for the conductor URL and CORS origin. Overrides the scheme derived from `ingress.tls.enabled`; set to `https` when TLS terminates outside the chart's ingress                 | ""              |
| ingress.enabled                            | Enable ingress resource for conductor/stage                                                                                                                                           | true                                       |
| ingress.className                          | Optional ingress class name                                                                                                                                                           | ""                                         |
| ingress.annotations                        | Extra ingress annotations                                                                                                                                                             | {}                                         |
| ingress.tls.enabled                        | Enable TLS section on ingress                                                                                                                                                         | false                                      |
| ingress.tls.secretName                     | Secret name used when TLS is enabled                                                                                                                                                  | ""                                         |
| imagePullSecrets                           | Global list of image pull secrets, applied to the conductor, stage and pipeline pods. See [Image pull secrets](#image-pull-secrets).                                                   | []                                         |
| stage.image                                | Image for the stage (UI)                                                                                                                                                              | quay.io/debezium/platform-stage:latest     |
| stage.imagePullPolicy                      | Image pull policy for the stage container (UI). If empty it will default to IfNotPresent.                                                                                             | IfNotPresent                               |
| stage.imagePullSecrets                     | Replaces the global `imagePullSecrets` for the stage pod. Leave empty to inherit it.                                                                                                  | []                                         |
| stage.oidc.issuer                          | OIDC issuer URL for the stage UI login. Empty (default) keeps the UI unauthenticated. Register `<platform origin>/callback` and `<platform origin>` (post-logout) on the client             | ""                                         |
| stage.oidc.clientId                        | Public PKCE client id used by the browser. Required when `stage.oidc.issuer` is set. This is not `conductor.oidc.clientId`, which is the resource server                              | ""                                         |
| conductor.image                            | Image for the conductor                                                                                                                                                               | quay.io/debezium/platform-conductor:latest |
| conductor.imagePullPolicy                  | Image pull policy for the conductor container. If empty it will default to IfNotPresent.                                                                                              | IfNotPresent                               |
| conductor.imagePullSecrets                 | Replaces the global `imagePullSecrets` for the conductor pod. Leave empty to inherit it.                                                                                              | []                                         |
| conductor.offset.existingConfigMap         | Name of the config map used to store conductor offsets. If empty it will be automatically created.                                                                                    | ""                                         |
| conductor.descriptors.official.enabled     | Enable official Debezium descriptors (downloaded via ORAS at startup)                                                                                                                 | true                                       |
| conductor.descriptors.official.registry    | Registry hosting the descriptor OCI artifact                                                                                                                                          | quay.io                                    |
| conductor.descriptors.official.image       | Image name for the descriptor OCI artifact                                                                                                                                            | debezium/debezium-descriptors              |
| conductor.descriptors.official.tag         | Image tag for the descriptor OCI artifact                                                                                                                                             | nightly                                    |
| conductor.descriptors.official.mountPath   | Path where descriptors will be downloaded inside the container                                                                                                                        | /opt/descriptors                           |
| conductor.descriptors.official.auth.existingSecret | Name of an existing K8s Secret containing `username` and `password` keys for the descriptors registry                                                                                 | ""                                         |
| conductor.extraVolumes                     | Extra volumes to add to the conductor deployment                                                                                                                                      | []                                         |
| conductor.extraVolumeMounts                | Extra volume mounts to add to the conductor container                                                                                                                                 | []                                         |
| conductor.otel.enabled                     | Enable the OpenTelemetry SDK of the conductor itself. Only traces are exported today. When `false`, the whole SDK is turned off (`QUARKUS_OTEL_SDK_DISABLED=true`). Independent of `monitoring.otel.enabled`. | true                                       |
| conductor.oidc.enabled                     | **Deprecated**, use `conductor.security.enabled`. Left `null` by default; setting both to disagreeing values fails `helm template`                                                    | null                                       |
| conductor.oidc.authServerUrl               | OIDC issuer / realm URL (e.g. https://keycloak.example.com/realms/dmp). Required when `conductor.security.enabled=true`                                                               | ""                                         |
| conductor.oidc.clientId                    | Keycloak client id whose roles are read from `resource_access.<clientId>`. Must match a client in the realm; realm roles resolve regardless                                           | conductor                                  |
| conductor.oidc.audience                    | Expected `aud` claim. Required when `conductor.security.enabled=true`: without it, a token minted for another client in the same realm is accepted                                    | ""                                         |
| conductor.oidc.roleClaimPath               | Claim path for roles, for identity providers that do not use Keycloak's `realm_access.roles` / `resource_access.<clientId>.roles` shape (e.g. Entra ID app roles)                      | ""                                         |
| conductor.security.enabled                 | The single IAM switch: authentication, authorization, and the internal callback credential. Left `null` by default (see `conductor.oidc.enabled` above)                                | null                                       |
| conductor.security.bootstrapAdminRole      | A role always granted every permission, evaluated ahead of the role-mapping lookup. The recovery path for a misconfigured mapping                                                     | ""                                         |
| conductor.security.roleMappings            | List of `{role, permissions}`. Empty means the shipped default bundles apply (`dmp-admin`/`dmp-editor`/`dmp-operator`/`dmp-viewer`). Rendered into a mounted ConfigMap, never env vars  | []                                         |
| conductor.security.internalCredential.existingSecret | Name of a Secret holding key `secret` (and, during rotation, key `previous-secret`) for authenticating Debezium Server's snapshot-notification callbacks                    | ""                                         |
| server.image                               | Image for Debezium Server instances created by pipelines. If empty, the operator's ServerImageProvider determines the image                                                           | ""                                         |
| server.imagePullSecrets                    | Replaces the global `imagePullSecrets` for Debezium Server pods created by pipelines. Leave empty to inherit it.                                                                      | []                                         |
| database.enabled                           | Enable the installation of PostgreSQL by the chart                                                                                                                                    | false                                      |
| database.name                              | Database name                                                                                                                                                                         | postgres                                   |
| database.host                              | Database host                                                                                                                                                                         | postgres                                   |
| database.auth.existingSecret               | Name of the secret to where `username` and `password` are stored. If empty a secret will be created using the `username` and `password` properties                                    | ""                                         |
| database.auth.username                     | Database username                                                                                                                                                                     | user                                       |
| database.auth.password                     | Database password                                                                                                                                                                     | password                                   |
| debezium-operator.enabled                  | Enable the installation of the debezium-operator by the chart                                                                                                                         | true                                       |
| offset.reusePlatformDatabase               | Pipelines will use database to store offsets. By default the database used by the conductor service is used.<br/> If you want to use a dedicated one set this property to false       | true                                       |
| offset.database.name                       | Database name                                                                                                                                                                         | postgres                                   |
| offset.database.host                       | Database host                                                                                                                                                                         | postgres                                   |
| offset.database.port                       | Database port                                                                                                                                                                         | 5432                                       |                                                                                                                                                                              |                                             |
| offset.database.auth.existingSecret        | Name of the secret to where `username` and `password` are stored. If not set `offset.database.auth.username` and `offset.database.auth.password` will be used.                        | ""                                         |
| offset.database.auth.username              | Database username                                                                                                                                                                     | user                                       |
| offset.database.auth.password              | Database password                                                                                                                                                                     | password                                   |                                                                                                                                                                  |                                             |
| schemaHistory.reusePlatformDatabase        | Pipelines will use database to store schema history. By default the database used by the conductor service is used.<br/> If you want to use a dedicated one set this property to false | true                                       |
| schemaHistory.database.name                | Database name                                                                                                                                                                         | postgres                                   |
| schemaHistory.database.host                | Database host                                                                                                                                                                         | postgres                                   |
| schemaHistory.database.port                | Database port                                                                                                                                                                         | 5432                                       |                                                                                                                                                                              |                                             |
| schemaHistory.database.auth.existingSecret | Name of the secret to where `username` and `password` are stored. If not set `schemaHistory.database.auth.username` and `schemaHistory.database.auth.password` will be used.          | ""                                         |
| schemaHistory.database.auth.username       | Database username                                                                                                                                                                     | user                                       |
| schemaHistory.database.auth.password       | Database password                                                                                                                                                                     | password                                   |                                                                                                                                                                       |                                                                                                                                                                                 |                                             |
| env                                        | List of env variable to pass to the conductor                                                                                                                                         | []                                         |
| pipeline.labels                            | Map of labels to apply to DebeziumServer custom resources created by pipelines. These labels are merged with the internal `debezium.io/conductor-id` label.                           | {}                                         |
| pipeline.health.liveness.initialDelaySeconds | Seconds before the first liveness probe on Debezium Server pods                                                                                                                      | 30                                         |
| pipeline.health.liveness.periodSeconds     | Interval in seconds between liveness probes                                                                                                                                           | 10                                         |
| pipeline.health.liveness.timeoutSeconds    | Timeout in seconds for each liveness probe                                                                                                                                            | 10                                         |
| pipeline.health.liveness.failureThreshold  | Consecutive liveness failures before the container is restarted                                                                                                                        | 3                                          |
| pipeline.health.readiness.initialDelaySeconds | Seconds before the first readiness probe on Debezium Server pods                                                                                                                     | 10                                         |
| pipeline.health.readiness.periodSeconds    | Interval in seconds between readiness probes                                                                                                                                          | 10                                         |
| pipeline.health.readiness.timeoutSeconds   | Timeout in seconds for each readiness probe                                                                                                                                           | 10                                         |
| pipeline.health.readiness.failureThreshold | Consecutive readiness failures before the container is marked unready                                                                                                                  | 3                                          |
| pipeline.vault.enabled                     | Resolve the credentials of pipelines from an external secret store (OpenBao or HashiCorp Vault) when a pipeline starts. See DDD-67.                                                    | false                                      |
| pipeline.vault.address                     | Address of the secret store as a pipeline pod reaches it. Required when `pipeline.vault.enabled` is true.                                                                              | ""                                         |
| pipeline.vault.authRole                    | Role of the store's Kubernetes authentication that pipeline pods log in with. Required when `pipeline.vault.enabled` is true.                                                          | ""                                         |
| pipeline.vault.authMount                   | Where the store mounts the Kubernetes authentication of this cluster: pipelines log in at `auth/<mount>/login`. A store serving several clusters has one mount per cluster.            | kubernetes                                 |
| pipeline.vault.audience                    | Audience of the service account token a pipeline pod presents to the store.                                                                                                            | openbao                                    |
| pipeline.vault.tokenExpirationSeconds      | Lifetime of that token in seconds (Kubernetes accepts no less than 600).                                                                                                               | 600                                        |
| monitoring.panels.additionalPanelsPath     | Path to a YAML file with additional monitoring panels. Panels are merged with built-in defaults; matching IDs override built-in panels.                                               | ""                                         |
| monitoring.panels.refreshInterval          | How often the conductor reloads panels from the additional panels file. Accepts duration strings (e.g. `1s`, `30s`, `5m`).                                                            | 30s                                        |
| monitoring.otel.enabled                    | Enable OpenTelemetry monitoring infrastructure. Requires the OpenTelemetry Operator to be installed (see Prerequisites).                                                              | false                                      |
| monitoring.otel.traces.enabled             | Let pipelines export traces. The collector deployed by this chart has a metrics pipeline only and rejects them, so enable it only when the collector has a traces pipeline.           | false                                      |
| monitoring.otel.logs.enabled               | Let pipelines export logs. The collector deployed by this chart has a metrics pipeline only and rejects them, so enable it only when the collector has a logs pipeline.               | false                                      |
| monitoring.otel.collector.image            | OTel Collector image. Must be the **contrib** distribution to include the Prometheus exporter. If empty, the operator's default is used (which lacks the Prometheus exporter).        | ""                                         |
| monitoring.otel.collector.replicas         | Number of OTel Collector replicas                                                                                                                                                     | 1                                          |
| monitoring.otel.collector.receivers.grpc.port | OTLP gRPC receiver port                                                                                                                                                               | 4317                                       |
| monitoring.otel.collector.receivers.http.port | OTLP HTTP receiver port                                                                                                                                                               | 4318                                       |
| monitoring.otel.collector.processors.batch.timeout | Batch processor flush timeout                                                                                                                                                         | 5s                                         |
| monitoring.otel.collector.processors.batch.sendBatchSize | Maximum number of metrics per batch                                                                                                                                                   | 512                                        |
| monitoring.otel.collector.exporters.prometheus.port | Prometheus exporter listen port                                                                                                                                                       | 8889                                       |
| monitoring.otel.collector.exporters.prometheus.resourceToTelemetryConversion | Convert OTel resource attributes to Prometheus labels                                                                                                                                 | true                                       |
| monitoring.otel.collector.exporters.prometheus.constLabels | Static labels added to all exported metrics                                                                                                                                           | {platform: debezium}                       |
| monitoring.prometheus.url                  | URL of the Prometheus instance used by the conductor to query metrics. **Required** when `monitoring.otel.enabled` is `true`.                                                         | ""                                         |
| monitoring.prometheus.auth.bearerToken.serviceAccount | Send the conductor's service account token with every Prometheus query. The token file is re-read on each request, so rotation needs no restart. See [Querying an authenticated Prometheus](#querying-an-authenticated-prometheus). | false                                      |
| monitoring.prometheus.auth.bearerToken.existingSecret | Name of a Secret holding a static bearer token for Prometheus                                                                                                                         | ""                                         |
| monitoring.prometheus.auth.bearerToken.secretKey | Key of the bearer token in `auth.bearerToken.existingSecret`                                                                                                                          | token                                      |
| monitoring.prometheus.auth.basic.existingSecret | Name of a Secret with `username` and `password` keys for Prometheus basic authentication                                                                                              | ""                                         |
| monitoring.prometheus.auth.allowInsecureTransport | Allow the credentials to be sent to an `http://` Prometheus URL. Without it the chart fails to render when credentials are set for such a URL, as they would travel in clear text. For connections encrypted by other means, e.g. a service mesh. | false                                      |
| monitoring.prometheus.tls.caFile           | Path of a PEM CA bundle already present in the conductor container, trusted for an `https` Prometheus URL                                                                              | ""                                         |
| monitoring.prometheus.tls.caConfigMap      | Name of a ConfigMap holding the PEM CA bundle; the chart mounts it into the conductor                                                                                                  | ""                                         |
| monitoring.prometheus.tls.caSecret         | Name of a Secret holding the PEM CA bundle; the chart mounts it into the conductor                                                                                                     | ""                                         |
| monitoring.prometheus.tls.caKey            | Key of the PEM CA bundle in `tls.caConfigMap` or `tls.caSecret`                                                                                                                        | ca.crt                                     |
| monitoring.prometheus.tls.insecureSkipVerify | Disable certificate and host name verification for the Prometheus URL. For testing only.                                                                                                           | false                                      |
| monitoring.prometheus.rbac.clusterRole     | Name of an existing ClusterRole to bind to the conductor service account so it may query Prometheus, e.g. `cluster-monitoring-view` on OpenShift. Creates a ClusterRoleBinding; empty creates none. | ""                                         |
| monitoring.prometheus.serviceMonitor.enabled | Create a ServiceMonitor for automatic Prometheus scraping. Requires the Prometheus Operator to be installed (see Prerequisites).                                                      | true                                       |
| monitoring.prometheus.serviceMonitor.scrapeInterval | Prometheus scrape interval                                                                                                                                                            | 15s                                        |
| monitoring.prometheus.serviceMonitor.labels | Labels for Prometheus Operator ServiceMonitor discovery                                                                                                                               | {prometheus: kube-prometheus}              |
| monitoring.prometheus.serviceMonitor.scrapeInterval | Prometheus scrape interval                                                                                                                                                    | 15s                                        |
| alerting.evaluation.interval               | How often the alert evaluation engine runs. Accepts duration strings (e.g. `30s`, `60s`, `5m`).                                                                                        | 60s                                        |
| alerting.history.retention                 | How long resolved alert events are kept before cleanup                                                                                                                                  | 30d                                        |
| alerting.history.cleanup.interval          | How often the history cleanup job runs                                                                                                                                                  | 24h                                        |
| alerting.webhook.allowPrivateNetworks      | Allow webhook URLs to resolve to private/loopback/link-local IPs (SSRF protection)                                                                                                      | false                                      |
| alerting.webhook.maxAttempts               | Maximum number of delivery attempts for webhook notifications                                                                                                                           | 3                                          |
| alerting.webhook.connectTimeout            | Connection timeout for webhook HTTP calls (ISO 8601 duration)                                                                                                                           | 5S                                         |
| alerting.webhook.readTimeout               | Read timeout for webhook HTTP calls (ISO 8601 duration)                                                                                                                                 | 10S                                        |
| alerting.email.host                        | SMTP server hostname                                                                                                                                                                    | ""                                         |
| alerting.email.port                        | SMTP server port                                                                                                                                                                        | 587                                        |
| alerting.email.from                        | Sender email address for alert notifications                                                                                                                                            | ""                                         |
| alerting.email.startTls                    | STARTTLS mode (`DISABLED`, `OPTIONAL`, `REQUIRED`)                                                                                                                                      | REQUIRED                                   |
| alerting.email.auth.existingSecret         | Name of an existing K8s Secret containing `username` and `password` keys for SMTP authentication                                                                                        | ""                                         |

## Server-Sent Events and ingress proxy timeouts

The conductor exposes a Server-Sent Events endpoint for live snapshot progress:

```
GET /api/pipelines/{pipelineId}/snapshots/progress/stream
```

SSE connections are long-lived and can stay idle for long stretches — there are no events to send between progress updates, and a stream opened against a pipeline that is not snapshotting emits a single `IDLE` event and then sits quiet. Most ingress controllers apply an idle read timeout to proxied responses and will close the connection when it expires, which clients see as a truncated stream rather than a clean close:

```
curl: (18) transfer closed with outstanding read data remaining
```

Response buffering causes a second, subtler problem: events are held in the proxy buffer instead of being flushed to the client as they are produced, so progress appears to arrive in bursts or not at all.

**If you intend to use the snapshot progress stream, check two settings on your ingress controller:**

1. the **idle / read timeout** applied to proxied responses — it must be long enough to tolerate a quiet stream, or disabled;
2. **response buffering** — it must be off, so events reach the client as they are produced.

Both are controller-specific, in the setting names, the configuration mechanism and the defaults, and some are tuned on the controller itself rather than per-ingress. Consult your controller's documentation and verify its configured values; the chart cannot infer them. `ingress.annotations` is the hook for applying per-ingress overrides where your controller supports them.

As an illustration, `ingress-nginx` exposes both as annotations and defaults `proxy_read_timeout` to `60s`, which closes an idle stream after a minute:

```yaml
ingress:
  enabled: true
  className: nginx
  annotations:
    nginx.ingress.kubernetes.io/proxy-read-timeout: "3600"
    nginx.ingress.kubernetes.io/proxy-send-timeout: "3600"
    nginx.ingress.kubernetes.io/proxy-buffering: "off"
```

This is an example, not a recommended or default configuration — the chart sets no ingress class and ships no annotations. Substitute the equivalents for whatever controller you run.

Finally, the ingress is not necessarily the only hop. If TLS terminates on an external reverse proxy or a cloud load balancer in front of the cluster, check its timeouts too — whichever hop has the shortest idle timeout is the one that closes the stream.

> Clients should treat a dropped SSE connection as expected and reconnect; the stream is designed to re-send the full current state as its first event, so a reconnect loses no information. Raising the proxy timeout reduces reconnect churn, it does not remove the need to handle it.

## Querying an authenticated Prometheus

The conductor queries Prometheus for the monitoring panels and for alert evaluation. By default it sends plain, unauthenticated requests to `monitoring.prometheus.url`, which is what an in-cluster Prometheus such as the one from `kube-prometheus-stack` expects.

A managed or hardened Prometheus usually requires TLS and credentials. Three settings cover that, and they apply only when `monitoring.otel.enabled` is `true`:

- `monitoring.prometheus.auth`: the credentials. Pick at most one of the conductor's own service account token (`bearerToken.serviceAccount`), a static bearer token from a Secret (`bearerToken.existingSecret`), or basic authentication from a Secret (`basic.existingSecret`).
- `monitoring.prometheus.tls`: the CA to trust for an `https` URL. Pick at most one of a file already in the container (`caFile`), a ConfigMap (`caConfigMap`) or a Secret (`caSecret`). When none is set, the JVM default trust store is used, which is enough for a publicly trusted certificate.
- `monitoring.prometheus.rbac.clusterRole`: an existing ClusterRole to bind to the conductor service account, for a Prometheus that authorizes service account tokens through Kubernetes RBAC.

Credentials require an `https` URL. With an `http://` URL they would travel in clear text, so the chart fails to render and the conductor refuses to start. If the connection is encrypted by other means, a service mesh for example, set `monitoring.prometheus.auth.allowInsecureTransport: true`.

Basic authentication against a Prometheus behind an ingress, for example:

```shell
kubectl create secret generic prometheus-credentials \
  --from-literal=username=myuser \
  --from-literal=password=mypassword
```

```yaml
monitoring:
  prometheus:
    url: "https://prometheus.example.com"
    auth:
      basic:
        existingSecret: prometheus-credentials
```

### OpenShift

On OpenShift, the metrics scraped through the chart's `ServiceMonitor` are stored by the user workload monitoring Prometheus. It does not accept plain HTTP on port 9090 from other pods: the endpoints a workload can reach all sit behind `kube-rbac-proxy` and require TLS and a service account token. Point the conductor at the Thanos querier on port **9091**, which serves both platform and user workload metrics:

```yaml
monitoring:
  otel:
    enabled: true
  prometheus:
    url: "https://thanos-querier.openshift-monitoring.svc:9091"
    auth:
      bearerToken:
        serviceAccount: true
    tls:
      caFile: /var/run/secrets/kubernetes.io/serviceaccount/service-ca.crt
    rbac:
      clusterRole: cluster-monitoring-view
    serviceMonitor:
      enabled: true
      labels: {}
```

- The Thanos querier certificate is issued by the OpenShift service CA, which every pod already has at the `caFile` path above. Setting `tls.caConfigMap: openshift-service-ca.crt` with `tls.caKey: service-ca.crt` is equivalent.
- `cluster-monitoring-view` is the ClusterRole the Thanos querier requires for queries on port 9091. Binding it is cluster-scoped: it lets the conductor read every metric of the cluster, and installing the chart then requires permission to create a ClusterRoleBinding. Leave `rbac.clusterRole` empty to create the binding yourself.
- User workload monitoring must be enabled on the cluster for the `ServiceMonitor` to be scraped.

## Alerting

The platform includes a built-in alerting engine that evaluates rules against Prometheus metrics and sends notifications via webhook or email channels. The evaluation loop runs on the configured interval and is a no-op when no rules exist, so no toggle is needed.

Alert rules and notification channels (webhook, email) are managed from the UI. The Helm values configure the infrastructure that supports them: evaluation timing, history retention, webhook retry policy, and SMTP server settings for email delivery.

### Email Notifications

To enable email notifications, configure the SMTP server settings. Email channels are created and enabled from the UI; the Helm values provide the underlying transport configuration. The mailer settings, including `auth.existingSecret`, are only passed to the conductor when `alerting.email.host` is set; leave it empty to keep email disabled.

```yaml
alerting:
  email:
    host: smtp.example.com
    port: 587
    from: alerts@example.com
    startTls: REQUIRED
    auth:
      existingSecret: smtp-credentials
```

The `existingSecret` must be a Kubernetes Secret with `username` and `password` keys:

```shell
kubectl create secret generic smtp-credentials \
  --from-literal=username=myuser \
  --from-literal=password=mypassword
```

If no SMTP host is configured, email channels will report a clear error when tested or triggered from the UI.

### Webhook Notifications

Webhook channels are configured entirely from the UI (URL, headers, etc.). The Helm values control retry and timeout behavior:

```yaml
alerting:
  webhook:
    maxAttempts: 5
    connectTimeout: "10S"
    readTimeout: "30S"
```

**Security (SSRF protection):** By default, webhook URLs that resolve to private (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), loopback (`127.0.0.0/8`), or link-local (`169.254.0.0/16`) addresses are blocked. This prevents user-supplied URLs from probing internal cluster services. If you need to send webhooks to internal endpoints (e.g., an in-cluster Slack relay), set:

```yaml
alerting:
  webhook:
    allowPrivateNetworks: true
```

## Image pull secrets

To pull the conductor and stage images from a private registry, create a `docker-registry` secret in
the release namespace and reference it from `imagePullSecrets`:

```shell
kubectl create secret docker-registry my-registry-secret \
  --docker-server=registry.example.com \
  --docker-username=<username> \
  --docker-password=<password> \
  --namespace <release-namespace>
```

If you have already authenticated to the registry with `docker login`, `podman login`, or `skopeo
login`, the credentials can be taken from the resulting file instead. Despite the name, this format
is not specific to Docker, and no container runtime is required to create the secret:

```shell
# scope the credentials to a single registry first
podman login --authfile ./pull-auth.json registry.example.com

kubectl create secret docker-registry my-registry-secret \
  --from-file=.dockerconfigjson=./pull-auth.json \
  --namespace <release-namespace>
```

The intermediate `--authfile` matters. The default credential store
(`$XDG_RUNTIME_DIR/containers/auth.json` for Podman, `~/.docker/config.json` for Docker) accumulates
an entry for every registry you have ever logged into, and `--from-file` copies the file verbatim.
Pointing it at the default store would hand the cluster credentials for registries unrelated to this
deployment.

Then reference the secret:

```yaml
imagePullSecrets:
  - name: my-registry-secret
```

The global list is applied to the pods this chart renders itself: conductor, stage, and the Debezium
Server pods created by pipelines. To use a different secret for a single
component, set its own `imagePullSecrets`:

```yaml
imagePullSecrets:
  - name: shared-registry-secret

conductor:
  imagePullSecrets:
    - name: conductor-registry-secret   # conductor uses this one only
# stage has no imagePullSecrets, so it inherits shared-registry-secret
```

A per-component list **replaces** the global one, it is not merged with it. This follows the usual
Helm chart convention. Two consequences worth knowing:

- Leaving a component's `imagePullSecrets` empty means *inherit the global list*, so there is no way
  to explicitly opt a single component out of a configured global list. Move the secret from the
  global list to the components that need it instead.
- `imagePullSecrets` is a pod-level field, so a component's list applies to every image the pod
  pulls. If those images come from different registries, list one secret per registry; the kubelet
  selects by registry host.

The secret must live in the same namespace as the release. Nothing is rendered into the pod spec
when both lists are empty, so existing installations are unaffected.

The operator pod is not covered, since it is rendered by the `debezium-operator` subchart, and Helm gives a
parent chart no way to pass its own values into a subchart, so the global list never reaches it. Set
the secret on the operator chart directly. With the bundled operator (`debezium-operator.enabled: true`)
that is the subchart's own value in this chart's `values.yaml`:

```yaml
debezium-operator:
  app:
    imagePullSecrets:
      - name: my-registry-secret
```

This requires an operator chart with `app.imagePullSecrets`, that is 3.7.0 or later
([debezium/dbz#2461](https://github.com/debezium/dbz/issues/2461)). With a separately installed operator
(`debezium-operator.enabled: false`) set the value on that installation instead, nothing under
`debezium-operator` here is applied.

The descriptors bundle is an exception: it is not pulled by the kubelet but downloaded by the
conductor itself at start-up, so it needs registry credentials from
`conductor.descriptors.official.auth.existingSecret` instead of `imagePullSecrets`.

Debezium Server pods created for pipelines are not covered by the pod lists above either; they
inherit the global `imagePullSecrets` unless `server.imagePullSecrets` overrides it.

## Descriptor OCI Artifacts

The conductor uses OCI artifacts containing component descriptors (JSON files) for connectors and transformations. This enables the platform to:
- Discover available connectors and transformations
- Render UI forms for configuration
- Validate pipeline configurations

### How it Works

At conductor startup, the OCI artifact is downloaded using **ORAS** (OCI Registry as Storage):
- Downloads the descriptor OCI artifact to local filesystem
- Extracts all descriptor JSON files
- Adds ~5-15 seconds to startup time
- Works on any Kubernetes version

### Configuration

The official Debezium descriptors are enabled by default:

```yaml
conductor:
  descriptors:
    official:
      enabled: true
      registry: quay.io
      image: debezium/debezium-descriptors
      tag: nightly
      mountPath: /opt/descriptors
```

To use a specific version:

```yaml
conductor:
  descriptors:
    official:
      enabled: true
      tag: 3.5.0  # Override just the tag
```

To disable descriptors:

```yaml
conductor:
  descriptors:
    official:
      enabled: false
```

### OCI Artifact Structure

Descriptor OCI artifacts should follow this structure:

```
debezium-descriptors:nightly
└── <version>/
    ├── manifest.json
    ├── source-connector/
    │   └── io.debezium.connector.mysql.MySqlConnector.json
    └── transformation/
        └── io.debezium.transforms.ExtractNewRecordState.json
```

The artifact contents are extracted to the configured `mountPath`.

## Extra Conductor Volumes

Additional volumes and volume mounts can be configured for the conductor container. This can be used, for example, to mount a ConfigMap containing a custom truststore.

```yaml
conductor:
  extraVolumes: 
    - name: truststore 
      configMap: 
        name: conductor-truststore
  extraVolumeMounts: 
    - name: truststore 
      mountPath: /etc/truststore 
      readOnly: true
```

## Identity and Access Management (IAM)

`conductor.security.enabled` is the single switch for authentication, authorization and the internal
service-to-service credential. `conductor.oidc.enabled` is a deprecated alias kept for one minor
release; setting both to disagreeing values fails `helm template` rather than silently picking one.

```yaml
conductor:
  security:
    enabled: true
    roleMappings:
      - role: platform-engineering   # an existing directory group
        permissions: ["*"]
      - role: sre-oncall
        permissions: [pipeline:read, pipeline:operate, pipeline:logs, monitoring:read]
    internalCredential:
      existingSecret: conductor-internal-credential   # keys: secret, previous-secret
  oidc:
    authServerUrl: https://keycloak.example.com/realms/dmp
    audience: conductor   # required; every client calling the conductor needs an Audience mapper
```

Leaving `roleMappings` empty uses the shipped default bundles (`dmp-admin`, `dmp-editor`,
`dmp-operator`, `dmp-viewer`). Role names are matched against identity-provider claim values
byte-for-byte and are rendered into a mounted ConfigMap rather than environment variables, so they
are never mangled by the usual map-key-to-env-var transformation.

**Staged enablement**, for deployments with pipelines already running: configure
`internalCredential.existingSecret` first and leave `security.enabled` off. Pipelines re-provision
and roll, at a time of your choosing, carrying a credential nothing yet verifies. Only once every
pipeline has rolled, set `security.enabled: true`. Enabling both in the same step is not wrong, but
snapshot-progress notifications are rejected for any pipeline that has not yet rolled.

## Debezium Server Image Configuration

By default, when pipelines are created, the Debezium Operator's `ServerImageProvider` automatically determines which Debezium Server image to use based on the configured version and connector type.

However, you can override this behavior and specify a custom Debezium Server image that will be used for all pipelines:

```yaml
server:
  image: quay.io/debezium/server:3.0.0.Final
```

### Use Cases

- **Pinning to a specific version**: Ensure all pipelines use a specific Debezium Server version
  ```yaml
  server:
    image: quay.io/debezium/server:3.0.0.Final
  ```

- **Using custom server image**: Deploy pipelines with a customized Debezium Server image
  ```yaml
  server:
    image: myregistry.io/custom-debezium-server:latest
  ```

- **Default behavior**: Leave empty to let the operator decide
  ```yaml
  server:
    image: ""  # Operator's ServerImageProvider determines the image
  ```

## Pipeline Labels

You can configure labels that will be applied to all DebeziumServer custom resources created by pipelines. These labels are merged with the internal `debezium.io/conductor-id` label that is always set automatically.

This is useful for integrating with tools like ArgoCD that rely on labels to track and group resources.

### Configuration

```yaml
pipeline:
  labels:
    argocd.argoproj.io/instance: debezium-platform
    team: data-engineering
```

The labels are automatically converted to environment variables for the Conductor pod (e.g., `PIPELINE_LABELS_ARGOCD_ARGOPROJ_IO_INSTANCE`).

## Additional Monitoring Panels

The platform ships with built-in monitoring panels. You can add custom panels or override built-in ones by providing an additional panels file via a ConfigMap.

### Configuration

1. Create a ConfigMap with your custom panels:

```shell
kubectl create configmap custom-panels --from-file=panels.yml
```

Where `panels.yml` follows this format:

```yaml
panels:
  - id: my-custom-panel
    title: "Custom Metric"
    description: "My custom monitoring panel"
    category: streaming
    query: 'rate(my_custom_metric_total{service_name="{{pipeline_id}}"}[5m])'
    unit: ops/s
    visualization:
      type: line
      suggestedStep: 15s
```

2. Mount it and set the path in your Helm values:

```yaml
conductor:
  extraVolumes:
    - name: custom-panels
      configMap:
        name: custom-panels
  extraVolumeMounts:
    - name: custom-panels
      mountPath: /opt/config/panels.yml
      subPath: panels.yml
      readOnly: true

monitoring:
  panels:
    additionalPanelsPath: /opt/config/panels.yml
```

Panels with matching `id` values override the built-in defaults. New `id` values are added alongside the built-in panels.

# Install

```shell
helm dependency build
```

Thi will download the required [Debezium Operator](https://github.com/debezium/debezium-operator) chart.

```shell
helm install <release_name> .
```

# Uninstall

Find the release name you want to uninstall

```shell
helm list --all
```

then uninstall it

```shell
helm uninstall <release_name>
```

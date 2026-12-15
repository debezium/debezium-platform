/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.debezium.operator.api.model.DebeziumServer;
import io.debezium.operator.api.model.vault.VaultStore;
import io.debezium.platform.VaultEnabledPipelineTestProfile;
import io.debezium.platform.environment.operator.actions.DebeziumKubernetesAdapter;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/**
 * The whole way of a pipeline that uses references: saved through the API, carried by the
 * outbox event to the deployment, and mapped into its {@code DebeziumServer} resource. Only the
 * call to the cluster is replaced.
 *
 * <p>This is the test that tells whether the name and the path of a bound vault reach the
 * resource: on the way, the pipeline is written to an event and read back, and a bound vault
 * comes back as an identifier only.
 */
@QuarkusTest
@TestProfile(VaultEnabledPipelineTestProfile.class)
public class VaultPipelineDeploymentIT {

    @InjectMock
    DebeziumKubernetesAdapter k8sAdapter;

    @Test
    public void shouldDeployAPipelineWithTheCoordinatesOfTheVaultItsConnectionRefersTo() {
        String suffix = String.valueOf(System.nanoTime());
        String vault = "inventory-db-" + suffix;
        String pipeline = "orders-" + suffix;

        create("api/vaults", """
                { "name": "%s", "path": "secret/data/pipelines/inventory-db", "items": ["username", "password"] }
                """.formatted(vault));

        long sourceConnection = create("api/connections", """
                {
                  "name": "postgres-%s",
                  "type": "POSTGRESQL",
                  "config": {
                    "hostname": "postgresql",
                    "port": 5432,
                    "username": "${vault::%s/username}",
                    "password": "${vault::%s/password}",
                    "database": "inventory"
                  }
                }
                """.formatted(suffix, vault, vault));

        long destinationConnection = create("api/connections", """
                { "name": "kafka-%s", "type": "KAFKA", "config": { "bootstrap.servers": "kafka:9092" } }
                """.formatted(suffix));

        long source = create("api/sources", """
                {
                  "name": "source-%s",
                  "type": "io.debezium.connector.postgresql.PostgresConnector",
                  "schema": "dummy",
                  "connection": { "id": %d },
                  "config": { "topic.prefix": "inventory" }
                }
                """.formatted(suffix, sourceConnection));

        long destination = create("api/destinations", """
                {
                  "name": "destination-%s",
                  "type": "kafka",
                  "schema": "dummy",
                  "connection": { "id": %d },
                  "config": {}
                }
                """.formatted(suffix, destinationConnection));

        create("api/pipelines", """
                {
                  "name": "%s",
                  "source": { "id": %d },
                  "destination": { "id": %d },
                  "transforms": [],
                  "logLevel": "INFO",
                  "logLevels": {}
                }
                """.formatted(pipeline, source, destination));

        ArgumentCaptor<DebeziumServer> deployed = ArgumentCaptor.forClass(DebeziumServer.class);
        Awaitility.await()
                .atMost(Duration.ofSeconds(120))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    Mockito.verify(k8sAdapter, Mockito.atLeastOnce()).deployPipeline(deployed.capture());
                    assertThat(deployed.getAllValues())
                            .anyMatch(server -> server.getMetadata().getName().equals(pipeline));
                });

        DebeziumServer server = deployed.getAllValues().stream()
                .filter(candidate -> candidate.getMetadata().getName().equals(pipeline))
                .findFirst()
                .orElseThrow();

        assertThat(server.getSpec().getVault().isEnabled()).isTrue();
        assertThat(server.getSpec().getVault().getStores())
                .extracting(VaultStore::getName, VaultStore::getPath, VaultStore::getAddress, VaultStore::getAuthRole)
                .containsExactly(tuple(vault, "secret/data/pipelines/inventory-db", "http://openbao.openbao.svc.cluster.local:8200", "pipeline"));

        // The references travel as they were typed, and no value with them.
        assertThat(server.getSpec().getSource().getConfig().getProps())
                .containsEntry("database.user", "${vault::%s/username}".formatted(vault))
                .containsEntry("database.password", "${vault::%s/password}".formatted(vault));
    }

    private static long create(String path, String body) {
        Number id = given()
                .contentType(ContentType.JSON)
                .body(body)
                .when().post(path)
                .then()
                .statusCode(201)
                .extract().path("id");
        return id.longValue();
    }
}

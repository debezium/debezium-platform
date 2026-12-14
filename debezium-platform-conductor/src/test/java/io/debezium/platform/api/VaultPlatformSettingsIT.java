/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;

import java.time.Duration;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import io.debezium.operator.api.model.DebeziumServer;
import io.debezium.operator.api.model.vault.VaultStore;
import io.debezium.platform.VaultPlatformSettingsTestProfile;
import io.debezium.platform.environment.operator.actions.DebeziumKubernetesAdapter;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/**
 * A conductor whose settings for the offset store and the schema history hold references, the
 * way the chart gives them. It starts, the references reach the resource of a pipeline as they
 * were written, and the resource names their vaults. Before those vaults are registered, a
 * pipeline is not deployed and says why.
 */
@QuarkusTest
@TestProfile(VaultPlatformSettingsTestProfile.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class VaultPlatformSettingsIT {

    private static final String OFFSET_VAULT = VaultPlatformSettingsTestProfile.OFFSET_VAULT;
    private static final String SCHEMA_HISTORY_VAULT = VaultPlatformSettingsTestProfile.SCHEMA_HISTORY_VAULT;

    @InjectMock
    DebeziumKubernetesAdapter k8sAdapter;

    @Test
    @Order(1)
    public void shouldNotDeployAPipelineWhileAVaultOfThePlatformSettingsIsNotRegistered() {
        String pipeline = "early-" + System.nanoTime();
        long id = pipeline(pipeline);

        Awaitility.await()
                .atMost(Duration.ofSeconds(120))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> given().when().get("api/pipelines/" + id)
                        .then()
                        .statusCode(200)
                        .body("status", equalTo("FAILED"))
                        .body("errorMessage", containsString("no vault named '"))
                        .body("errorMessage", containsString("-store' is registered")));

        Mockito.verify(k8sAdapter, Mockito.never()).deployPipeline(Mockito.any());
    }

    @Test
    @Order(2)
    public void shouldDeployAPipelineWithTheVaultsOfThePlatformSettings() {
        create("api/vaults", """
                { "name": "%s", "path": "secret/data/platform/offsets", "items": ["username", "password"] }
                """.formatted(OFFSET_VAULT));
        create("api/vaults", """
                { "name": "%s", "path": "secret/data/platform/history", "items": ["username", "password"] }
                """.formatted(SCHEMA_HISTORY_VAULT));

        String pipeline = "orders-" + System.nanoTime();
        pipeline(pipeline);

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

        // The pipeline itself holds no reference: the two vaults come from the settings of the platform.
        assertThat(server.getSpec().getVault().isEnabled()).isTrue();
        assertThat(server.getSpec().getVault().getStores())
                .extracting(VaultStore::getName, VaultStore::getPath)
                .containsExactly(
                        tuple(SCHEMA_HISTORY_VAULT, "secret/data/platform/history"),
                        tuple(OFFSET_VAULT, "secret/data/platform/offsets"));

        // The references went through the configuration of the conductor as they were written.
        assertThat(server.getSpec().getSource().getOffset().getStore().getConfig().getProps())
                .containsEntry("jdbc.connection.user", "${vault::%s/username}".formatted(OFFSET_VAULT))
                .containsEntry("jdbc.connection.password", "${vault::%s/password}".formatted(OFFSET_VAULT));
        assertThat(server.getSpec().getSource().getSchemaHistory().getStore().getConfig().getProps())
                .containsEntry("jdbc.connection.user", "${vault::%s/username}".formatted(SCHEMA_HISTORY_VAULT))
                .containsEntry("jdbc.connection.password", "${vault::%s/password}".formatted(SCHEMA_HISTORY_VAULT));
    }

    /**
     * Nothing is bound to these vaults, and every pipeline needs them: they keep their name and
     * the keys the settings refer to.
     */
    @Test
    @Order(3)
    public void shouldNotRenameOrDeleteAVaultThePlatformSettingsReferTo() {
        Integer id = given().when().get("api/vaults")
                .then()
                .statusCode(200)
                .extract().path("find { it.name == '%s' }.id".formatted(OFFSET_VAULT));

        // A client is told so with the vault, before it tries.
        given().when().get("api/vaults/" + id)
                .then()
                .statusCode(200)
                .body("usedBy.platformSettings", equalTo(true))
                .body("usedBy.sources", empty());

        given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "renamed-store", "path": "secret/data/platform/offsets", "items": ["username", "password"] }
                        """)
                .when().put("api/vaults/" + id)
                .then()
                .statusCode(409)
                .body("error", containsString("offset store"));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "%s", "path": "secret/data/platform/offsets", "items": ["username"] }
                        """.formatted(OFFSET_VAULT))
                .when().put("api/vaults/" + id)
                .then()
                .statusCode(409)
                .body("error", containsString("password"));

        given().when().delete("api/vaults/" + id)
                .then()
                .statusCode(409);

        // A key the settings do not use can be added, and the path can change.
        given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "%s", "path": "secret/data/platform/offsets-moved", "items": ["username", "password", "url"] }
                        """.formatted(OFFSET_VAULT))
                .when().put("api/vaults/" + id)
                .then()
                .statusCode(200);
    }

    /**
     * A pipeline whose own configuration holds no reference.
     */
    private static long pipeline(String name) {
        long sourceConnection = create("api/connections", """
                {
                  "name": "postgres-%s",
                  "type": "POSTGRESQL",
                  "config": { "hostname": "postgresql", "port": 5432, "username": "dbz", "password": "dbz", "database": "inventory" }
                }
                """.formatted(name));

        long destinationConnection = create("api/connections", """
                { "name": "kafka-%s", "type": "KAFKA", "config": { "bootstrap.servers": "kafka:9092" } }
                """.formatted(name));

        long source = create("api/sources", """
                {
                  "name": "source-%s",
                  "type": "io.debezium.connector.postgresql.PostgresConnector",
                  "schema": "dummy",
                  "connection": { "id": %d },
                  "config": { "topic.prefix": "inventory" }
                }
                """.formatted(name, sourceConnection));

        long destination = create("api/destinations", """
                {
                  "name": "destination-%s",
                  "type": "kafka",
                  "schema": "dummy",
                  "connection": { "id": %d },
                  "config": {}
                }
                """.formatted(name, destinationConnection));

        return create("api/pipelines", """
                {
                  "name": "%s",
                  "source": { "id": %d },
                  "destination": { "id": %d },
                  "transforms": [],
                  "logLevel": "INFO",
                  "logLevels": {}
                }
                """.formatted(name, source, destination));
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

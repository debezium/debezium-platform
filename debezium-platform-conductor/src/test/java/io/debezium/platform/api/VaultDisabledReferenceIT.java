/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.containsString;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

/**
 * Default profile, so the vault integration is off: a {@code ${vault::...}} reference is refused
 * where it is typed, with the reason, and a configuration without references is saved as before.
 */
@QuarkusTest
public class VaultDisabledReferenceIT {

    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final String NOT_ENABLED = "Vault integration is not enabled";

    @Test
    public void shouldRefuseAConnectionWithAReference() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"${vault::ecommerce/username}\"", "\"${vault::ecommerce/password}\""))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString(NOT_ENABLED))
                .body("error", containsString("${vault::ecommerce/"));
    }

    /**
     * Text that only looks like a reference was accepted before this feature existed, and still
     * is: the backslash keeps it as text.
     */
    @Test
    public void shouldAcceptAnEscapedExpression() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"postgres\"", "\"\\\\${vault::ecommerce/password}\""))
                .when().post("api/connections")
                .then()
                .statusCode(201);
    }

    @Test
    public void shouldRefuseAReferenceThatIsNotCompleteToo() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"postgres\"", "\"${vault::ecommerce/password\""))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString(NOT_ENABLED));
    }

    @Test
    public void shouldRefuseASourceATransformAndADestinationWithAReference() {
        Integer connection = connection();

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "source-%s",
                          "type": "io.debezium.connector.postgresql.PostgresConnector",
                          "schema": "schema123",
                          "connection": { "id": %d },
                          "config": { "some.secret": "${vault::ecommerce/password}" }
                        }
                        """.formatted(unique(), connection))
                .when().post("api/sources")
                .then()
                .statusCode(400)
                .body("error", containsString(NOT_ENABLED));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "transform-%s",
                          "type": "io.debezium.transforms.ExtractNewRecordState",
                          "schema": "string",
                          "config": { "api.key": "${vault::kafka/password}" }
                        }
                        """.formatted(unique()))
                .when().post("api/transforms")
                .then()
                .statusCode(400)
                .body("error", containsString(NOT_ENABLED));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "destination-%s",
                          "type": "kafka",
                          "schema": "schema123",
                          "config": { "producer.sasl.jaas.config": "password=${vault::kafka/password};" }
                        }
                        """.formatted(unique()))
                .when().post("api/destinations")
                .then()
                .statusCode(400)
                .body("error", containsString(NOT_ENABLED));
    }

    @Test
    public void shouldStillSaveAConfigurationWithoutReferences() {
        Integer connection = connection();

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "source-%s",
                          "type": "io.debezium.connector.postgresql.PostgresConnector",
                          "schema": "schema123",
                          "connection": { "id": %d },
                          "config": { "topic.prefix": "inventory" }
                        }
                        """.formatted(unique(), connection))
                .when().post("api/sources")
                .then()
                .statusCode(201);
    }

    private static String unique() {
        return System.currentTimeMillis() + "-" + COUNTER.incrementAndGet();
    }

    private static String connectionJson(String username, String password) {
        return """
                {
                  "name": "connection-%s",
                  "type": "POSTGRESQL",
                  "config": {
                    "hostname": "localhost",
                    "port": 5432,
                    "username": %s,
                    "password": %s,
                    "database": "ecommerce"
                  }
                }
                """.formatted(unique(), username, password);
    }

    private static Integer connection() {
        return given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"postgres\"", "\"plain\""))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");
    }
}

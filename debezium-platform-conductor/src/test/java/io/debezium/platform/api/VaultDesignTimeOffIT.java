/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.debezium.platform.VaultEnabledTestProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/**
 * Vault integration is on and the platform is not set up to read the secret store itself, which
 * is the default: a connection that holds references is saved, and a check of it answers that
 * nothing was tried.
 */
@QuarkusTest
@TestProfile(VaultEnabledTestProfile.class)
public class VaultDesignTimeOffIT {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Test
    public void shouldSayThatAConnectionWithReferencesWasNotTried() {
        String vault = vault();

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(vault))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("errorType", is("CREDENTIALS_NOT_READ"))
                .body("message", allOf(containsString("not tried"), containsString("pipeline.vault.design-time.enabled")));
    }

    @Test
    public void shouldAnswerAConflictForTheCollectionsOfAConnectionWithReferences() {
        String vault = vault();
        Integer connection = given()
                .contentType(ContentType.JSON)
                .body(connectionJson(vault))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");

        given()
                .when().get("api/connections/" + connection + "/collections")
                .then()
                .statusCode(409)
                .body("error", is("The credentials of the connection were not read"))
                .body("details[0]", containsString("not tried"));
    }

    @Test
    public void shouldShowInTheSettingsThatThePlatformDoesNotReadTheSecretStore() {
        given().when().get("api/vaults/settings")
                .then()
                .statusCode(200)
                .body("designTime.enabled", is(false));
    }

    private static String unique() {
        return System.currentTimeMillis() + "-" + COUNTER.incrementAndGet();
    }

    private static String vault() {
        String name = "vault-" + unique();
        given()
                .contentType(ContentType.JSON)
                .body("{ \"name\": \"%s\", \"path\": \"kv/data/x\", \"items\": [\"username\", \"password\"] }".formatted(name))
                .when().post("api/vaults")
                .then()
                .statusCode(201);
        return name;
    }

    private static String connectionJson(String vault) {
        return """
                {
                  "name": "connection-%s",
                  "type": "POSTGRESQL",
                  "config": {
                    "hostname": "db.example.com",
                    "port": 5432,
                    "username": "${vault::%s/username}",
                    "password": "${vault::%s/password}",
                    "database": "orders"
                  }
                }
                """.formatted(unique(), vault, vault);
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

/**
 * The vault API as a catalog of references: a record holds a name, where the credentials are in
 * the external secret store and the names of their keys. It never holds or returns a value.
 */
@QuarkusTest
public class VaultResourceIT {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Test
    public void shouldCreateAVaultAsAReference() {
        String name = uniqueName();

        Integer id = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "%s",
                          "description": "PostgreSQL ecommerce, dynamic role per pod",
                          "path": "db/ecommerce/creds/pipeline",
                          "designTimePath": "db/ecommerce/creds/conductor-metadata",
                          "items": ["username", "password"]
                        }
                        """.formatted(name))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(201)
                .contentType(ContentType.JSON)
                .header("Location", notNullValue())
                .body("id", notNullValue())
                .body("name", is(name))
                .body("description", is("PostgreSQL ecommerce, dynamic role per pod"))
                .body("path", is("db/ecommerce/creds/pipeline"))
                .body("designTimePath", is("db/ecommerce/creds/conductor-metadata"))
                .body("items", contains("username", "password"))
                .body("$", not(hasKey("plaintext")))
                .extract()
                .path("id");

        cleanUp(id);
    }

    @Test
    public void shouldCreateAVaultWithoutDescriptionAndDesignTimePath() {
        String name = uniqueName();

        Integer id = given()
                .contentType(ContentType.JSON)
                .body(vaultJson(name, "secret/data/kafka", "[\"password\"]"))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(201)
                .body("description", nullValue())
                .body("designTimePath", nullValue())
                .extract()
                .path("id");

        cleanUp(id);
    }

    @Test
    public void shouldReturnAVaultByIdAndInTheList() {
        String name = uniqueName();
        Integer id = create(name, "secret/data/kafka", "[\"username\", \"password\"]");

        given()
                .pathParam("id", id)
                .when()
                .get("api/vaults/{id}")
                .then()
                .statusCode(200)
                .body("name", is(name))
                .body("path", is("secret/data/kafka"))
                .body("items", contains("username", "password"));

        given()
                .when()
                .get("api/vaults")
                .then()
                .statusCode(200)
                .body("name", hasItem(name));

        cleanUp(id);
    }

    @Test
    public void shouldUpdateThePathAndTheKeys() {
        String name = uniqueName();
        Integer id = create(name, "secret/data/kafka", "[\"password\"]");

        given()
                .contentType(ContentType.JSON)
                .pathParam("id", id)
                .body("""
                        {
                          "name": "%s",
                          "description": "moved",
                          "path": "secret/data/kafka-v2",
                          "items": ["username", "password"]
                        }
                        """.formatted(name))
                .when()
                .put("api/vaults/{id}")
                .then()
                .statusCode(200)
                .body("id", is(id))
                .body("description", is("moved"))
                .body("path", is("secret/data/kafka-v2"))
                .body("items", contains("username", "password"));

        cleanUp(id);
    }

    @Test
    public void shouldDeleteAVault() {
        Integer id = create(uniqueName(), "secret/data/kafka", "[\"password\"]");

        given()
                .pathParam("id", id)
                .when()
                .delete("api/vaults/{id}")
                .then()
                .statusCode(204);

        given()
                .pathParam("id", id)
                .when()
                .get("api/vaults/{id}")
                .then()
                .statusCode(404);
    }

    @Test
    public void shouldRejectAVaultWithoutAPath() {
        given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "%s", "items": ["password"] }
                        """.formatted(uniqueName()))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    @Test
    public void shouldRejectAVaultWithABlankPath() {
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(uniqueName(), "  ", "[\"password\"]"))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    @ParameterizedTest
    @ValueSource(strings = { "[]", "[\"\"]", "[\"password\", \" \"]" })
    public void shouldRejectAVaultWithoutUsableKeys(String items) {
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(uniqueName(), "secret/data/kafka", items))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    @Test
    public void shouldRejectAVaultWithoutKeys() {
        given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "%s", "path": "secret/data/kafka" }
                        """.formatted(uniqueName()))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    /**
     * A reference is written {@code <name>/<key>} and a pipeline is configured with
     * {@code debezium.vault.<name>.*}: a slash or a dot in the name would break both. An underscore
     * or a capital letter would let two names share the same environment variables on the pod.
     */
    @ParameterizedTest
    @ValueSource(strings = { "prod/postgres", "prod.postgres", "prod postgres", "-postgres", "postgres-", "${x}", "prod_postgres", "Kafka" })
    public void shouldRejectANameAReferenceCannotCarry(String name) {
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(name, "secret/data/kafka", "[\"password\"]"))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    @Test
    public void shouldIgnoreSecretValuesSentInTheOldShape() {
        String name = uniqueName();

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "%s",
                          "plaintext": true,
                          "items": { "password": "s3cret" }
                        }
                        """.formatted(name))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);

        given()
                .when()
                .get("api/vaults")
                .then()
                .statusCode(200)
                .body("name", not(hasItem(name)));
    }

    @Test
    public void shouldReturnAVaultNothingRefersToWithAnEmptyUsedBy() {
        Integer id = create(uniqueName(), "secret/data/kafka", "[\"password\"]");

        given()
                .pathParam("id", id)
                .when()
                .get("api/vaults/{id}")
                .then()
                .statusCode(200)
                .body("usedBy.sources", empty())
                .body("usedBy.destinations", empty())
                .body("usedBy.transforms", empty())
                .body("usedBy.connections", empty())
                .body("usedBy.platformSettings", is(false));

        cleanUp(id);
    }

    @Test
    public void shouldIgnoreAUsedBySentByTheClient() {
        String name = uniqueName();

        Integer id = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "%s",
                          "path": "secret/data/kafka",
                          "items": ["password"],
                          "usedBy": { "sources": [ { "id": 1, "name": "made-up" } ] }
                        }
                        """.formatted(name))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(201)
                .body("usedBy.sources", empty())
                .extract()
                .path("id");

        // Nothing is bound to it, so it can go.
        cleanUp(id);
    }

    /**
     * A key is what a reference names after the slash, up to the closing brace.
     */
    @ParameterizedTest
    @ValueSource(strings = { "pass}word", "{password", "pass\\nword", "pass\\tword" })
    public void shouldRejectAKeyAReferenceCannotName(String key) {
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(uniqueName(), "secret/data/x", "[\"username\", \"%s\"]".formatted(key)))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(400);
    }

    /**
     * A secret store accepts more in a key name than letters and digits, and so does a reference.
     */
    @ParameterizedTest
    @ValueSource(strings = { "api key", "pass:word", "tls.key", "ca/bundle", "mot-de-passe_1" })
    public void shouldAcceptAKeyWithASpaceOrPunctuation(String key) {
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(uniqueName(), "secret/data/x", "[\"username\", \"%s\"]".formatted(key)))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(201)
                .body("items", hasItem(key));
    }

    /**
     * Off unless it is switched on, with no store named. {@link VaultSettingsIT} covers a
     * platform where it is on.
     */
    @Test
    public void shouldReportTheVaultIntegrationAsOffByDefault() {
        given()
                .when()
                .get("api/vaults/settings")
                .then()
                .statusCode(200)
                .body("enabled", is(false))
                .body("address", nullValue())
                .body("authRole", nullValue())
                .body("authMount", is("kubernetes"))
                .body("audience", is("openbao"));
    }

    private static String uniqueName() {
        return "vault-" + System.currentTimeMillis() + "-" + COUNTER.incrementAndGet();
    }

    private static String vaultJson(String name, String path, String items) {
        return """
                { "name": "%s", "path": "%s", "items": %s }
                """.formatted(name, path, items);
    }

    private static Integer create(String name, String path, String items) {
        return given()
                .contentType(ContentType.JSON)
                .body(vaultJson(name, path, items))
                .when()
                .post("api/vaults")
                .then()
                .statusCode(201)
                .extract()
                .path("id");
    }

    private static void cleanUp(Integer id) {
        given()
                .pathParam("id", id)
                .when()
                .delete("api/vaults/{id}")
                .then()
                .statusCode(204);
    }
}

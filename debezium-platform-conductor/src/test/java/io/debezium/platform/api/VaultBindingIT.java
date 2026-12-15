/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import io.debezium.platform.VaultEnabledTestProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/**
 * A source, destination or transform is bound to the vaults its configuration, and the
 * configuration of its connection, refer to. Nobody maintains the binding by hand. Runs with the
 * vault integration on; {@link VaultDisabledReferenceIT} covers a platform where it is off.
 */
@QuarkusTest
@TestProfile(VaultEnabledTestProfile.class)
public class VaultBindingIT {

    private static final AtomicInteger COUNTER = new AtomicInteger();

    @Test
    public void shouldBindASourceToTheVaultItsConnectionRefersTo() {
        String vault = vault("[\"username\", \"password\"]");
        Integer connection = connection("\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));

        Integer source = given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{}"))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .body("vaults.name", containsInAnyOrder(vault))
                .extract().path("id");

        given().when().get("api/sources/" + source)
                .then()
                .statusCode(200)
                .body("vaults.name", containsInAnyOrder(vault));
    }

    @Test
    public void shouldBindASourceToTheVaultsOfItsOwnConfigurationToo() {
        String ecommerce = vault("[\"username\", \"password\"]");
        String signing = vault("[\"key\"]");
        Integer connection = connection("\"${vault::%s/username}\"".formatted(ecommerce), "\"${vault::%s/password}\"".formatted(ecommerce));

        given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{ \"transforms.sign.key\": \"${vault::%s/key}\" }".formatted(signing)))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .body("vaults.name", containsInAnyOrder(ecommerce, signing));
    }

    @Test
    public void shouldBindADestinationAndATransform() {
        String kafka = vault("[\"username\", \"password\"]");
        String jaas = "org.apache.kafka.common.security.plain.PlainLoginModule required username=\\\"${vault::%s/username}\\\" password=\\\"${vault::%s/password}\\\";"
                .formatted(kafka, kafka);

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "destination-%s",
                          "type": "kafka",
                          "schema": "schema123",
                          "config": { "producer.sasl.jaas.config": "%s" }
                        }
                        """.formatted(unique(), jaas))
                .when().post("api/destinations")
                .then()
                .statusCode(201)
                .body("vaults.name", containsInAnyOrder(kafka));

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "transform-%s",
                          "type": "io.debezium.transforms.ExtractNewRecordState",
                          "schema": "string",
                          "config": { "api.key": "${vault::%s/password}" }
                        }
                        """.formatted(unique(), kafka))
                .when().post("api/transforms")
                .then()
                .statusCode(201)
                .body("vaults.name", containsInAnyOrder(kafka));
    }

    /**
     * The configuration of a predicate goes into the resource of a pipeline with that of its
     * transform: a reference in it binds the transform too.
     */
    @Test
    public void shouldBindATransformToTheVaultItsPredicateRefersTo() {
        String flags = vault("[\"tenant\"]");

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "transform-%s",
                          "type": "io.debezium.transforms.ExtractNewRecordState",
                          "schema": "string",
                          "config": { "add.fields": "op" },
                          "predicate": {
                            "type": "org.apache.kafka.connect.transforms.predicates.TopicNameMatches",
                            "config": { "pattern": "${vault::%s/tenant}\\\\..*" },
                            "negate": false
                          }
                        }
                        """.formatted(unique(), flags))
                .when().post("api/transforms")
                .then()
                .statusCode(201)
                .body("vaults.name", containsInAnyOrder(flags));
    }

    @Test
    public void shouldIgnoreABindingSentByTheClient() {
        String unrelated = vault("[\"password\"]");
        Integer unrelatedId = vaultId(unrelated);
        Integer connection = connection("\"postgres\"", "\"plain\"");

        given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "source-%s",
                          "type": "io.debezium.connector.postgresql.PostgresConnector",
                          "schema": "schema123",
                          "connection": { "id": %d },
                          "vaults": [ { "id": %d, "name": "%s" } ],
                          "config": {}
                        }
                        """.formatted(unique(), connection, unrelatedId, unrelated))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .body("vaults", empty());
    }

    @Test
    public void shouldRejectAConnectionThatRefersToAnUnknownVault() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"${vault::no-such-vault/username}\"", "\"plain\""))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString("No vault named 'no-such-vault'"));
    }

    @Test
    public void shouldRejectAConnectionThatRefersToAKeyTheVaultDoesNotHave() {
        String vault = vault("[\"username\", \"password\"]");

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"${vault::%s/user}\"".formatted(vault), "\"plain\""))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString("has no key 'user'"));
    }

    /**
     * A reference that is started and not finished would be saved as text and fail in the pod.
     */
    @Test
    public void shouldRejectAReferenceThatIsNotComplete() {
        String vault = vault("[\"username\", \"password\"]");

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"postgres\"", "\"${vault::%s/password\"".formatted(vault)))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString("not a complete vault reference"));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson("\"postgres\"", "\"${vault::%s}\"".formatted(vault)))
                .when().post("api/connections")
                .then()
                .statusCode(400)
                .body("error", containsString("not a complete vault reference"));
    }

    /**
     * With a backslash before the dollar sign the text is kept as it is: no vault is looked up
     * and nothing is bound.
     */
    @Test
    public void shouldKeepAnEscapedExpressionAsText() {
        Integer connection = connection("\"postgres\"", "\"plain\"");

        given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{ \"some.text\": \"\\\\${vault::no-such-vault/key}\" }"))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .body("vaults", empty());
    }

    @Test
    public void shouldRejectASourceWhoseOwnConfigurationRefersToAnUnknownVault() {
        Integer connection = connection("\"postgres\"", "\"plain\"");

        given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{ \"some.secret\": \"${vault::no-such-vault/key}\" }"))
                .when().post("api/sources")
                .then()
                .statusCode(400)
                .body("error", containsString("No vault named 'no-such-vault'"));
    }

    @Test
    public void shouldDeriveTheBindingsAgainWhenTheConnectionChanges() {
        String vault = vault("[\"username\", \"password\"]");
        Integer connection = connection("\"postgres\"", "\"plain\"");
        Integer source = given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{}"))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .body("vaults", empty())
                .extract().path("id");

        updateConnection(connection, "\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));

        given().when().get("api/sources/" + source)
                .then()
                .statusCode(200)
                .body("vaults.name", containsInAnyOrder(vault));

        updateConnection(connection, "\"postgres\"", "\"plain\"");

        given().when().get("api/sources/" + source)
                .then()
                .statusCode(200)
                .body("vaults", empty());
    }

    @Test
    public void shouldRefuseToDeleteRenameOrShrinkAVaultInUse() {
        String vault = vault("[\"username\", \"password\", \"spare\"]");
        Integer vaultId = vaultId(vault);
        Integer connection = connection("\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));
        String sourceName = given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{}"))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .extract().path("name");

        given().when().delete("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("source '" + sourceName + "'"));

        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault + "-renamed", "secret/data/x", "[\"username\", \"password\", \"spare\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("cannot be renamed"));

        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault, "secret/data/x", "[\"username\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("[password]"));

        // A key nobody refers to can go, and the path can change.
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault, "secret/data/moved", "[\"username\", \"password\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(200);
    }

    @Test
    public void shouldRefuseToDeleteRenameOrShrinkAVaultUsedOnlyByAConnection() {
        String vault = vault("[\"username\", \"password\", \"spare\"]");
        Integer vaultId = vaultId(vault);
        Integer connection = connection("\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));
        String connectionName = given().when().get("api/connections/" + connection).then().extract().path("name");

        given().when().get("api/vaults/" + vaultId)
                .then()
                .statusCode(200)
                .body("usedBy.connections.id", contains(connection))
                .body("usedBy.connections.name", contains(connectionName))
                .body("usedBy.sources", empty())
                .body("usedBy.destinations", empty())
                .body("usedBy.transforms", empty());

        given().when().delete("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("connection '" + connectionName + "'"));

        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault + "-renamed", "secret/data/x", "[\"username\", \"password\", \"spare\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("cannot be renamed"));

        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault, "secret/data/x", "[\"username\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(409)
                .body("error", containsString("[password]"));

        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(vault, "secret/data/moved", "[\"username\", \"password\"]"))
                .when().put("api/vaults/" + vaultId)
                .then()
                .statusCode(200);

        updateConnection(connection, "\"postgres\"", "\"plain\"");
        given().when().delete("api/vaults/" + vaultId)
                .then()
                .statusCode(204);
    }

    /**
     * The vault itself says what is bound to it, by kind, id and name: what a client shows as
     * "used in", and what explains a refused rename or delete.
     */
    @Test
    public void shouldListOnTheVaultWhatIsBoundToIt() {
        String vault = vault("[\"username\", \"password\"]");
        Integer vaultId = vaultId(vault);
        Integer connection = connection("\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));
        Integer source = given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{}"))
                .when().post("api/sources")
                .then()
                .statusCode(201)
                .extract().path("id");
        String sourceName = given().when().get("api/sources/" + source).then().extract().path("name");
        Integer transform = given()
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "name": "transform-%s",
                          "type": "io.debezium.transforms.ExtractNewRecordState",
                          "schema": "string",
                          "config": { "api.key": "${vault::%s/password}" }
                        }
                        """.formatted(unique(), vault))
                .when().post("api/transforms")
                .then()
                .statusCode(201)
                .extract().path("id");

        given().when().get("api/vaults/" + vaultId)
                .then()
                .statusCode(200)
                .body("usedBy.sources.id", contains(source))
                .body("usedBy.sources.name", contains(sourceName))
                .body("usedBy.transforms.id", contains(transform))
                .body("usedBy.connections.id", contains(connection))
                .body("usedBy.destinations", empty());

        given().when().get("api/vaults")
                .then()
                .statusCode(200)
                .body("find { it.id == %d }.usedBy.sources.id".formatted(vaultId), contains(source));

        // The binding goes with the reference, and the vault shows it at once.
        updateConnection(connection, "\"postgres\"", "\"plain\"");

        given().when().get("api/vaults/" + vaultId)
                .then()
                .statusCode(200)
                .body("usedBy.sources", empty())
                .body("usedBy.connections", empty())
                .body("usedBy.transforms.id", contains(transform));
    }

    @Test
    public void shouldLetAVaultGoOnceNothingRefersToIt() {
        String vault = vault("[\"username\", \"password\"]");
        Integer vaultId = vaultId(vault);
        Integer connection = connection("\"${vault::%s/username}\"".formatted(vault), "\"${vault::%s/password}\"".formatted(vault));
        given()
                .contentType(ContentType.JSON)
                .body(sourceJson(connection, "{}"))
                .when().post("api/sources")
                .then()
                .statusCode(201);

        updateConnection(connection, "\"postgres\"", "\"plain\"");

        given().when().delete("api/vaults/" + vaultId)
                .then()
                .statusCode(204);
    }

    private static String unique() {
        return System.currentTimeMillis() + "-" + COUNTER.incrementAndGet();
    }

    private static String vaultJson(String name, String path, String items) {
        return """
                { "name": "%s", "path": "%s", "items": %s }
                """.formatted(name, path, items);
    }

    /**
     * Registers a vault and returns its name.
     */
    private static String vault(String items) {
        String name = "vault-" + unique();
        given()
                .contentType(ContentType.JSON)
                .body(vaultJson(name, "secret/data/x", items))
                .when().post("api/vaults")
                .then()
                .statusCode(201);
        return name;
    }

    private static Integer vaultId(String name) {
        return given().when().get("api/vaults")
                .then()
                .statusCode(200)
                .extract().path("find { it.name == '%s' }.id".formatted(name));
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

    private static Integer connection(String username, String password) {
        return given()
                .contentType(ContentType.JSON)
                .body(connectionJson(username, password))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");
    }

    private static void updateConnection(Integer id, String username, String password) {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(username, password))
                .when().put("api/connections/" + id)
                .then()
                .statusCode(200);
    }

    private static String sourceJson(Integer connectionId, String config) {
        return """
                {
                  "name": "source-%s",
                  "type": "io.debezium.connector.postgresql.PostgresConnector",
                  "schema": "schema123",
                  "connection": { "id": %d },
                  "config": %s
                }
                """.formatted(unique(), connectionId, config);
    }
}

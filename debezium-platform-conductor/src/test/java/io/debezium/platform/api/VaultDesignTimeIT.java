/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.debezium.platform.VaultDesignTimeTestProfile;
import io.debezium.platform.environment.vault.SecretStoreClient;
import io.debezium.platform.environment.vault.SecretStoreClientFactory;
import io.debezium.platform.environment.vault.SecretStoreException;
import io.debezium.platform.util.TestDatasourceHelper;
import io.quarkus.test.InjectMock;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.http.ContentType;

/**
 * A connection that holds vault references is checked with the values the platform reads for
 * that one check. The database is the real one of the test; the secret store is a map.
 */
@QuarkusTest
@TestProfile(VaultDesignTimeTestProfile.class)
public class VaultDesignTimeIT {

    private static final AtomicInteger COUNTER = new AtomicInteger();
    private static final String WRONG_PASSWORD = "wr0ng-s3cret-of-the-vault";

    @ConfigProperty(name = "quarkus.datasource.jdbc.url")
    String datasourceUrl;

    @ConfigProperty(name = "quarkus.datasource.username")
    String datasourceUsername;

    @ConfigProperty(name = "quarkus.datasource.password")
    String datasourcePassword;

    @InjectMock
    SecretStoreClientFactory secretStores;

    private final Map<String, Map<String, String>> secrets = new ConcurrentHashMap<>();
    private final List<String> pathsRead = new CopyOnWriteArrayList<>();
    private final AtomicInteger sessionsClosed = new AtomicInteger();

    @BeforeEach
    void aSecretStoreThatAnswers() {
        secrets.clear();
        pathsRead.clear();
        sessionsClosed.set(0);
        when(secretStores.available()).thenReturn(true);
        when(secretStores.open()).thenAnswer(session -> new SecretStoreClient() {
            @Override
            public Map<String, String> read(String path) {
                pathsRead.add(path);
                Map<String, String> values = secrets.get(path);
                if (values == null) {
                    throw new SecretStoreException("Request to /v1/" + path + " failed with HTTP 403"
                            + " (the store refused: check the role, the audience of the token and the policy)");
                }
                return values;
            }

            @Override
            public void close() {
                sessionsClosed.incrementAndGet();
            }
        });
    }

    @Test
    public void shouldCheckAConnectionWithTheCredentialsOfTheVault() {
        String vault = vault("kv/data/right", null);
        secrets.put("kv/data/right", Map.of("username", datasourceUsername, "password", datasourcePassword));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(true));

        // One session with the store for the check, ended with it.
        verify(secretStores, times(1)).open();
        assertThat(sessionsClosed).hasValue(1);
    }

    @Test
    public void shouldReadAtTheDesignTimePathWhenTheVaultHasOne() {
        String vault = vault("db/creds/pipeline", "db/creds/conductor-metadata");
        secrets.put("db/creds/conductor-metadata", Map.of("username", datasourceUsername, "password", datasourcePassword));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(true));

        assertThat(pathsRead).containsExactly("db/creds/conductor-metadata");
    }

    /**
     * The database quotes the user name it refused. The answer says that the check failed and
     * of which kind the failure is, in words of the platform.
     */
    @Test
    public void shouldAnswerAFailedCheckWithoutTheMessageOfTheDatabase() {
        String vault = vault("kv/data/wrong", null);
        secrets.put("kv/data/wrong", Map.of("username", "user-of-the-vault", "password", WRONG_PASSWORD));

        String body = given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("errorType", is("CONNECTION_ERROR"))
                .body("message", containsString("is not shown"))
                .extract().asString();

        assertThat(body).doesNotContain("user-of-the-vault").doesNotContain(WRONG_PASSWORD).doesNotContain("authentication");
    }

    /**
     * What the check writes to the log reaches no place the log goes to with its text: here a
     * file beside the console. The type of the error is there, for whoever has to find out.
     */
    @Test
    public void shouldWriteTheLogOfAFailedCheckWithoutItsTextToEveryPlaceTheLogGoesTo() throws IOException {
        String vault = vault("kv/data/logged", null);
        secrets.put("kv/data/logged", Map.of("username", "user-only-in-the-log-test", "password", "s3cret-only-in-the-log-test"));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(reference(vault, "password"), reference(vault, "username"), "\"typed\""))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false));
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false));

        String log = Files.readString(Path.of(VaultDesignTimeTestProfile.LOG_FILE));
        assertThat(log)
                .doesNotContain("user-only-in-the-log-test")
                .doesNotContain("s3cret-only-in-the-log-test")
                .contains("[message not shown: written during a check that uses values read from a vault]")
                .contains("org.postgresql.util.PSQLException [SQL state 28P01");
    }

    /**
     * A reference can be written in any field, and a value used as a host name is quoted by the
     * check in its log line and by the driver in the cause. The answer repeats neither.
     */
    @Test
    public void shouldNotGiveAValueBackWhenItIsUsedWhereAnErrorQuotesIt() {
        String vault = vault("kv/data/host", null);
        secrets.put("kv/data/host", Map.of("username", datasourceUsername, "password", "s3cret-used-as-a-host.invalid"));

        String body = given()
                .contentType(ContentType.JSON)
                .body(connectionJson(reference(vault, "password"), reference(vault, "username"), "\"typed\""))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .extract().asString();

        assertThat(body).doesNotContain("s3cret-used-as-a-host");
    }

    /**
     * A whole MongoDB connection string in one value of the vault. The inspector of the
     * platform replaces the password by stars before it reports a failure, which leaves the
     * user name and the host: parts of the value, in a text that no longer holds the value.
     */
    @Test
    public void shouldGiveNoPartOfAValueBackThatACheckChangedBeforeReportingIt() throws IOException {
        String vault = vault("kv/data/mongo", null, "uri", "username", "password");
        secrets.put("kv/data/mongo", Map.of(
                "uri", "mongodb://alice-of-the-vault:" + WRONG_PASSWORD + "@host-of-the-vault.invalid:1/?serverSelectionTimeoutMS=1500",
                "username", "alice-of-the-vault",
                "password", WRONG_PASSWORD));
        String connectionJson = """
                { "name": "connection-%s", "type": "MONGODB", "config": { "connection.string": "${vault::%s/uri}" } }
                """.formatted(unique(), vault);

        String validated = given()
                .contentType(ContentType.JSON)
                .body(connectionJson)
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("errorType", is("CONNECTION_ERROR"))
                .extract().asString();

        Integer connection = given()
                .contentType(ContentType.JSON)
                .body(connectionJson)
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");

        // The list of collections names the databases of the server, so it is made only for a
        // connection string that takes its user name and its password from the vault, no more.
        Integer withCredentialsOnly = given()
                .contentType(ContentType.JSON)
                .body("""
                        { "name": "connection-%s", "type": "MONGODB", "config": {
                            "connection.string": "mongodb://${vault::%s/username}:${vault::%s/password}@no-such-host.invalid:1/?serverSelectionTimeoutMS=1500" } }
                        """.formatted(unique(), vault, vault))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");

        String collections = given()
                .when().get("api/connections/" + withCredentialsOnly + "/collections")
                .then()
                .statusCode(500)
                .extract().asString();

        String signal = given()
                .contentType(ContentType.JSON)
                .body("{ \"connectionId\": %d, \"fullyQualifiedTableName\": \"inventory.signals\" }".formatted(connection))
                .when().post("api/sources/signals/verify")
                .then()
                .statusCode(200)
                .body("exists", is(false))
                .extract().asString();

        for (String answer : List.of(validated, collections, signal)) {
            assertThat(answer)
                    .doesNotContain("alice-of-the-vault")
                    .doesNotContain("host-of-the-vault")
                    .doesNotContain(WRONG_PASSWORD)
                    .doesNotContain("mongodb://")
                    .contains("is not shown");
        }

        // The driver of MongoDB works with threads of its own, named after the host, and they
        // write to the log. Neither their lines nor their names carry a part of the value.
        assertThat(Files.readString(Path.of(VaultDesignTimeTestProfile.LOG_FILE)))
                .doesNotContain("alice-of-the-vault")
                .doesNotContain("host-of-the-vault")
                .doesNotContain(WRONG_PASSWORD)
                .contains("(thread started by a check that uses values read from a vault)");
    }

    /**
     * An empty value is used as it is. The check does not fall back to the text of the
     * reference: the database would then be asked for a user named like the reference.
     */
    @Test
    public void shouldRunTheCheckWithAnEmptyValueAndNotWithTheTextOfTheReference() {
        String vault = vault("kv/data/empty", null);
        secrets.put("kv/data/empty", Map.of("username", datasourceUsername, "password", ""));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("message", containsString("is not shown"));

        assertThat(pathsRead).containsExactly("kv/data/empty");
    }

    @Test
    public void shouldAnswerAMissingCredentialAsNotFound() {
        String vault = vault("kv/data/missing", null);
        secrets.put("kv/data/missing", Map.of("username", datasourceUsername));

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("errorType", is("CREDENTIALS_NOT_FOUND"))
                .body("message", allOf(containsString("'" + vault + "'"), containsString("no value named 'password'")));

        assertThat(sessionsClosed).hasValue(1);
    }

    @Test
    public void shouldSayThatNothingWasTriedWhenTheStoreRefuses() {
        String vault = vault("kv/data/refused", null);

        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password")))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(false))
                .body("errorType", is("CREDENTIALS_NOT_READ"))
                .body("message", allOf(containsString("'" + vault + "'"), containsString("kv/data/refused"), containsString("HTTP 403")));
    }

    @Test
    public void shouldRefuseAReferenceTheCatalogDoesNotHaveBeforeReadingAnything() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), "\"${vault::no-such-vault/username}\"", "\"typed\""))
                .when().post("api/connections/validate")
                .then()
                .statusCode(400)
                .body("error", containsString("no-such-vault"));

        verify(secretStores, never()).open();
    }

    @Test
    public void shouldNotOpenTheSecretStoreForAConnectionWithoutReferences() {
        given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), "\"" + datasourceUsername + "\"", "\"" + datasourcePassword + "\""))
                .when().post("api/connections/validate")
                .then()
                .statusCode(200)
                .body("valid", is(true));

        verify(secretStores, never()).open();
    }

    @Test
    public void shouldListTheCollectionsOfAConnectionThatHoldsReferences() {
        String vault = vault("kv/data/tables", null);
        secrets.put("kv/data/tables", Map.of("username", datasourceUsername, "password", datasourcePassword));
        Integer connection = connection(reference(vault, "username"), reference(vault, "password"));

        given()
                .when().get("api/connections/" + connection + "/collections")
                .then()
                .statusCode(200)
                .body("catalogs", not(empty()));

        // What is stored is still the references.
        given().when().get("api/connections/" + connection)
                .then()
                .statusCode(200)
                .body("config.password", is("${vault::" + vault + "/password}"));
    }

    /**
     * A list of collections names the database. With the name in a vault, the answer would give
     * back a value read from it.
     */
    @Test
    public void shouldNotListTheCollectionsWhenTheDatabaseNameIsAReference() {
        String database = TestDatasourceHelper.parsePostgresJdbcUrl(datasourceUrl).getDatabase();
        String vault = vault("kv/data/database-name", null, "username", "password", "database");
        secrets.put("kv/data/database-name", Map.of("username", datasourceUsername, "password", datasourcePassword, "database", database));
        Integer connection = given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), reference(vault, "username"), reference(vault, "password"), reference(vault, "database")))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");

        String body = given()
                .when().get("api/connections/" + connection + "/collections")
                .then()
                .statusCode(409)
                .body("error", is("The credentials of the connection were not read"))
                .body("details[0]", containsString("database name of this connection is a reference"))
                .extract().asString();

        assertThat(body).doesNotContain(database);
        assertThat(pathsRead).isEmpty();
    }

    /**
     * The list of a MongoDB server names its databases, and the connection string can name one.
     */
    @Test
    public void shouldNotListTheCollectionsWhenAMongoDbConnectionStringNamesADatabaseFromAVault() {
        String vault = vault("kv/data/mongo-database", null, "uri", "database");
        secrets.put("kv/data/mongo-database", Map.of("uri", "mongodb://db.invalid/s3cret-db", "database", "s3cret-db"));

        for (String connectionString : List.of("mongodb://db.invalid:1/${vault::%s/database}".formatted(vault), "${vault::%s/uri}".formatted(vault))) {
            Integer connection = given()
                    .contentType(ContentType.JSON)
                    .body("""
                            { "name": "connection-%s", "type": "MONGODB", "config": { "connection.string": "%s" } }
                            """.formatted(unique(), connectionString))
                    .when().post("api/connections")
                    .then()
                    .statusCode(201)
                    .extract().path("id");

            given()
                    .when().get("api/connections/" + connection + "/collections")
                    .then()
                    .statusCode(409)
                    .body("error", is("The credentials of the connection were not read"))
                    .body("details[0]", containsString("takes more than its user name and its password from a vault"));
        }

        assertThat(pathsRead).isEmpty();
    }

    @Test
    public void shouldAnswerAConflictWhenTheCredentialsForTheCollectionsCannotBeRead() {
        String vault = vault("kv/data/refused-tables", null);
        Integer connection = connection(reference(vault, "username"), reference(vault, "password"));

        given()
                .when().get("api/connections/" + connection + "/collections")
                .then()
                .statusCode(409)
                .body("error", is("The credentials of the connection were not read"))
                .body("details[0]", allOf(containsString("'" + vault + "'"), containsString("kv/data/refused-tables"), containsString("HTTP 403")));
    }

    @Test
    public void shouldNotGiveAValueBackWhenTheCollectionsCannotBeListed() {
        String vault = vault("kv/data/wrong-tables", null);
        secrets.put("kv/data/wrong-tables", Map.of("username", "user-of-the-vault", "password", WRONG_PASSWORD));
        Integer connection = connection(reference(vault, "username"), reference(vault, "password"));

        String body = given()
                .when().get("api/connections/" + connection + "/collections")
                .then()
                .statusCode(500)
                .extract().asString();

        assertThat(body).doesNotContain("user-of-the-vault").doesNotContain(WRONG_PASSWORD).contains("is not shown");
    }

    @Test
    public void shouldCheckASignalCollectionThroughAConnectionThatHoldsReferences() {
        String vault = vault("kv/data/signal", null);
        secrets.put("kv/data/signal", Map.of("username", datasourceUsername, "password", datasourcePassword));
        Integer connection = connection(reference(vault, "username"), reference(vault, "password"));

        // The table does not exist: the answer is about the table, so the login worked.
        given()
                .contentType(ContentType.JSON)
                .body("{ \"connectionId\": %d, \"fullyQualifiedTableName\": \"public.no_such_signal_table\" }".formatted(connection))
                .when().post("api/sources/signals/verify")
                .then()
                .statusCode(200)
                .body("exists", is(false))
                .body("message", not(containsString("authentication")));
    }

    @Test
    public void shouldSayWhyASignalCollectionWasNotCheckedWhenTheStoreRefuses() {
        String vault = vault("kv/data/refused-signal", null);
        Integer connection = connection(reference(vault, "username"), reference(vault, "password"));

        given()
                .contentType(ContentType.JSON)
                .body("{ \"connectionId\": %d, \"fullyQualifiedTableName\": \"public.signals\" }".formatted(connection))
                .when().post("api/sources/signals/verify")
                .then()
                .statusCode(200)
                .body("exists", is(false))
                .body("message", allOf(containsString("'" + vault + "'"), containsString("HTTP 403")));
    }

    @Test
    public void shouldShowInTheSettingsThatThePlatformReadsTheSecretStore() {
        given().when().get("api/vaults/settings")
                .then()
                .statusCode(200)
                .body("designTime.enabled", is(true))
                .body("designTime.authRole", is("conductor"));
    }

    private String hostname() {
        return "\"" + TestDatasourceHelper.parsePostgresJdbcUrl(datasourceUrl).getHostname() + "\"";
    }

    private static String reference(String vault, String key) {
        return "\"${vault::" + vault + "/" + key + "}\"";
    }

    private static String unique() {
        return System.currentTimeMillis() + "-" + COUNTER.incrementAndGet();
    }

    /**
     * Registers a vault with the keys {@code username} and {@code password} and returns its name.
     */
    private static String vault(String path, String designTimePath) {
        return vault(path, designTimePath, "username", "password");
    }

    private static String vault(String path, String designTimePath, String... keys) {
        String name = "vault-" + unique();
        String items = "\"" + String.join("\", \"", keys) + "\"";
        String designTime = designTimePath == null ? "" : ", \"designTimePath\": \"" + designTimePath + "\"";
        given()
                .contentType(ContentType.JSON)
                .body("{ \"name\": \"%s\", \"path\": \"%s\", \"items\": [%s]%s }".formatted(name, path, items, designTime))
                .when().post("api/vaults")
                .then()
                .statusCode(201);
        return name;
    }

    /**
     * The JSON of a connection to the database of the test. Each argument is JSON as it stands,
     * quotes included.
     */
    private String connectionJson(String hostname, String username, String password) {
        String database = TestDatasourceHelper.parsePostgresJdbcUrl(datasourceUrl).getDatabase();
        return connectionJson(hostname, username, password, "\"" + database + "\"");
    }

    private String connectionJson(String hostname, String username, String password, String databaseName) {
        TestDatasourceHelper database = TestDatasourceHelper.parsePostgresJdbcUrl(datasourceUrl);
        return """
                {
                  "name": "connection-%s",
                  "type": "POSTGRESQL",
                  "config": {
                    "hostname": %s,
                    "port": %s,
                    "username": %s,
                    "password": %s,
                    "database": %s
                  }
                }
                """.formatted(unique(), hostname, database.getPort(), username, password, databaseName);
    }

    private Integer connection(String username, String password) {
        return given()
                .contentType(ContentType.JSON)
                .body(connectionJson(hostname(), username, password))
                .when().post("api/connections")
                .then()
                .statusCode(201)
                .extract().path("id");
    }
}

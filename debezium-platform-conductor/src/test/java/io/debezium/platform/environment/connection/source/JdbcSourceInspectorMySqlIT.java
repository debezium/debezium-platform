/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.source;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.inject.Named;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;

import io.debezium.doc.FixFor;
import io.debezium.platform.MinimalDevServicesTestProfile;
import io.debezium.platform.data.dto.CatalogNode;
import io.debezium.platform.data.dto.CollectionNode;
import io.debezium.platform.data.dto.CollectionTree;
import io.debezium.platform.data.dto.SchemaNode;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.TestConnectionView;
import io.debezium.platform.environment.connection.TestHelper;
import io.debezium.platform.environment.database.DatabaseConnectionConfiguration;
import io.debezium.platform.environment.database.db.MySQLTestResource;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

@QuarkusTest
@TestProfile(MinimalDevServicesTestProfile.class)
@QuarkusTestResource(value = MySQLTestResource.class, restrictToAnnotatedClass = true)
class JdbcSourceInspectorMySqlIT {

    private static final String DATABASE = "app";
    private static final String OTHER_DATABASE = "other_db";

    @Inject
    @Named("JDBC_SOURCE_INSPECTOR")
    SourceInspector sourceInspector;

    @Test
    @FixFor("debezium/dbz#3066")
    void shouldListOnlyTheConfiguredDatabase() throws Exception {
        prepareDatabases();

        CollectionTree tree = sourceInspector.listAvailableCollections(connection(DATABASE));

        assertThat(tree.catalogs()).extracting(CatalogNode::name).containsExactly(DATABASE);
        assertThat(tree.catalogs().get(0).schemas())
                .flatExtracting(SchemaNode::collections)
                .extracting(CollectionNode::name)
                .contains("orders");
    }

    @Test
    @FixFor("debezium/dbz#3066")
    void shouldListEveryDatabaseWithoutConfiguredDatabase() throws Exception {
        prepareDatabases();

        CollectionTree tree = sourceInspector.listAvailableCollections(connection(null));

        assertThat(tree.catalogs()).extracting(CatalogNode::name)
                .contains(DATABASE, OTHER_DATABASE);
    }

    @Test
    @FixFor("debezium/dbz#3066")
    void shouldNotValidateASignalTableFromAnotherDatabase() throws Exception {
        prepareDatabases();
        executeSql("DROP TABLE IF EXISTS " + DATABASE + ".signal;" +
                "CREATE TABLE IF NOT EXISTS " + OTHER_DATABASE
                + ".signal (id VARCHAR(42) PRIMARY KEY, type VARCHAR(32) NOT NULL, data VARCHAR(2048) NULL);");

        assertThat(sourceInspector.verifyDataCollectionStructure(connection(null), DATABASE + ".signal").exists())
                .isFalse();

        executeSql("CREATE TABLE IF NOT EXISTS " + DATABASE
                + ".signal (id VARCHAR(42) PRIMARY KEY, type VARCHAR(32) NOT NULL, data VARCHAR(2048) NULL);");

        assertThat(sourceInspector.verifyDataCollectionStructure(connection(null), DATABASE + ".signal").exists())
                .isTrue();
    }

    private void prepareDatabases() throws Exception {
        MySQLContainer container = mysqlContainer();

        container.execInContainer("mysql", "-uroot", "-ptest", "-e",
                "CREATE DATABASE IF NOT EXISTS " + DATABASE + ";" +
                        "CREATE TABLE IF NOT EXISTS " + DATABASE + ".orders (id INT PRIMARY KEY);" +
                        "CREATE DATABASE IF NOT EXISTS " + OTHER_DATABASE + ";" +
                        "CREATE TABLE IF NOT EXISTS " + OTHER_DATABASE + ".orders (id INT PRIMARY KEY);" +
                        "GRANT ALL ON *.* TO 'test'@'%'; FLUSH PRIVILEGES;");
    }

    private void executeSql(String sql) throws Exception {
        var result = mysqlContainer().execInContainer("mysql", "-uroot", "-ptest", "-e", sql);
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    private Connection connection(String database) {
        MySQLContainer container = mysqlContainer();

        Map<String, Object> config = new HashMap<>();
        config.put(DatabaseConnectionConfiguration.HOSTNAME, container.getHost());
        config.put(DatabaseConnectionConfiguration.PORT, container.getMappedPort(3306));
        config.put(DatabaseConnectionConfiguration.USERNAME, container.getUsername());
        config.put(DatabaseConnectionConfiguration.PASSWORD, container.getPassword());
        config.put("allowPublicKeyRetrieval", "true");
        config.put("useSSL", "false");
        if (database != null) {
            config.put(DatabaseConnectionConfiguration.DATABASE, database);
        }

        return new TestConnectionView(ConnectionEntity.Type.MYSQL, config);
    }

    private static MySQLContainer mysqlContainer() {
        MySQLContainer container = MySQLTestResource.getContainer();
        Awaitility.await()
                .atMost(TestHelper.waitTimeForContainer())
                .until(container::isRunning);
        return container;
    }
}

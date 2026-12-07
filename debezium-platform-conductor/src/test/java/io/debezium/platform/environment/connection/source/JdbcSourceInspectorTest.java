/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.source;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.debezium.connector.mysql.jdbc.MySqlConnection;
import io.debezium.connector.postgresql.connection.PostgresConnection;
import io.debezium.jdbc.JdbcConnection;
import io.debezium.platform.data.dto.CatalogNode;
import io.debezium.platform.data.dto.CollectionNode;
import io.debezium.platform.data.dto.CollectionTree;
import io.debezium.platform.data.dto.SignalDataCollectionVerifyResponse;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.actions.SignalDataCollectionChecker;
import io.debezium.platform.environment.connection.TestConnectionView;
import io.debezium.platform.environment.database.DatabaseConnectionConfiguration;
import io.debezium.platform.environment.database.DatabaseConnectionFactory;
import io.debezium.relational.TableId;

class JdbcSourceInspectorTest {

    private DatabaseConnectionFactory databaseConnectionFactory;
    private SignalDataCollectionChecker signalDataCollectionChecker;
    private JdbcSourceInspector sourceInspector;

    @BeforeEach
    void setUp() {
        databaseConnectionFactory = mock(DatabaseConnectionFactory.class);
        signalDataCollectionChecker = mock(SignalDataCollectionChecker.class);
        sourceInspector = new JdbcSourceInspector(databaseConnectionFactory, signalDataCollectionChecker);
    }

    @ParameterizedTest(name = "Verifying a signal data collection named [{0}] is rejected without contacting the database")
    @NullSource
    @ValueSource(strings = { "", "   " })
    void shouldRejectMissingTableName(String fullyQualifiedTableName) {
        Connection connection = new TestConnectionView(ConnectionEntity.Type.POSTGRESQL, Map.of());

        SignalDataCollectionVerifyResponse response = sourceInspector.verifyDataCollectionStructure(connection, fullyQualifiedTableName);

        assertThat(response.exists()).isFalse();
        assertThat(response.message()).isEqualTo("A fully qualified signal data collection name is required");

        verifyNoInteractions(databaseConnectionFactory, signalDataCollectionChecker);
    }

    @Test
    void shouldListOnlyTheConfiguredMySqlDatabase() throws Exception {
        MySqlConnection jdbcConnection = mock(MySqlConnection.class);
        when(databaseConnectionFactory.create(any())).thenReturn(jdbcConnection);
        when(jdbcConnection.getAllTableIds("app"))
                .thenReturn(Set.of(new TableId("app", null, "orders")));

        var tree = sourceInspector
                .listAvailableCollections(new TestConnectionView(ConnectionEntity.Type.MYSQL, Map.of("hostname", "mysql", "port", 3306, "database", "app")));

        assertThat(tree.catalogs()).extracting(CatalogNode::name).containsExactly("app");
        verify(jdbcConnection).getAllTableIds("app");
        verify(jdbcConnection, never()).readTableNames(anyString(), any(), any(), any());
    }

    @Test
    void shouldListEveryMySqlDatabaseWithoutConfiguredDatabase() throws Exception {
        MySqlConnection jdbcConnection = mock(MySqlConnection.class);
        when(databaseConnectionFactory.create(any())).thenReturn(jdbcConnection);
        when(jdbcConnection.getAllTableIds(null))
                .thenReturn(Set.of(new TableId("app", null, "orders"), new TableId("billing", null, "invoices")));

        var tree = sourceInspector.listAvailableCollections(new TestConnectionView(ConnectionEntity.Type.MYSQL, Map.of("hostname", "mysql", "port", 3306)));

        assertThat(tree.catalogs()).extracting(CatalogNode::name).containsExactlyInAnyOrder("app", "billing");
    }

    @Test
    void shouldListPostgresTablesOfTheConnectionDatabase() throws Exception {
        PostgresConnection jdbcConnection = mock(PostgresConnection.class);
        when(databaseConnectionFactory.create(any())).thenReturn(jdbcConnection);
        when(jdbcConnection.getAllTableIds("inventory"))
                .thenReturn(Set.of(new TableId("inventory", "public", "orders")));

        var tree = sourceInspector.listAvailableCollections(
                new TestConnectionView(ConnectionEntity.Type.POSTGRESQL, Map.of("hostname", "postgres", "port", 5432, "database", "inventory")));

        assertThat(tree.catalogs()).extracting(CatalogNode::name).containsExactly("inventory");
        verify(jdbcConnection, never()).readTableNames(anyString(), any(), any(), any());
    }

    @ParameterizedTest(name = "{0}: {1}/{2}/{3} is listed as {4}")
    @MethodSource("tableIdCases")
    void shouldFormatFullyQualifiedName(ConnectionEntity.Type type, String catalog, String schema, String table, String expected) throws Exception {
        Connection connection = new TestConnectionView(type, Map.of(
                DatabaseConnectionConfiguration.HOSTNAME, "localhost",
                DatabaseConnectionConfiguration.PORT, 1234,
                DatabaseConnectionConfiguration.USERNAME, "user",
                DatabaseConnectionConfiguration.PASSWORD, "pw",
                DatabaseConnectionConfiguration.DATABASE, "db"));

        JdbcConnection jdbcConnection = mock(JdbcConnection.class);
        when(jdbcConnection.database()).thenReturn("db");
        when(jdbcConnection.getAllTableIds("db")).thenReturn(Set.of(new TableId(catalog, schema, table)));
        when(databaseConnectionFactory.create(any())).thenReturn(jdbcConnection);

        CollectionTree tree = sourceInspector.listAvailableCollections(connection);

        List<CollectionNode> nodes = tree.catalogs().stream()
                .flatMap(c -> c.schemas().stream())
                .flatMap(s -> s.collections().stream())
                .toList();

        assertThat(nodes).singleElement().satisfies(node -> {
            assertThat(node.name()).isEqualTo(table);
            assertThat(node.fullyQualifiedName()).isEqualTo(expected);
        });
    }

    static Stream<Arguments> tableIdCases() {
        return Stream.of(
                Arguments.of(ConnectionEntity.Type.SQLSERVER, "ecommerce", "data", "users", "data.users"),
                Arguments.of(ConnectionEntity.Type.ORACLE, "FREEPDB1", "SHOP", "USERS", "SHOP.USERS"),
                Arguments.of(ConnectionEntity.Type.POSTGRESQL, null, "data", "users", "data.users"),
                Arguments.of(ConnectionEntity.Type.MARIADB, "shop", null, "users", "shop.users"),
                Arguments.of(ConnectionEntity.Type.MYSQL, "shop", null, "users", "shop.users"));
    }
}

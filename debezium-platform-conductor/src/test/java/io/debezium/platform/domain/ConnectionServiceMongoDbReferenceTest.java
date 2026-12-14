/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The collections of a MongoDB connection are listed only when its user name and its password
 * are all its connection string takes from a vault: the list names the databases of the server.
 */
class ConnectionServiceMongoDbReferenceTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "mongodb://db.example:27017/inventory",
            "mongodb://${vault::mongo/username}:${vault::mongo/password}@db.example:27017/inventory?replicaSet=rs0",
            "mongodb+srv://${vault::mongo/username}:${vault::mongo/password}@cluster.example/",
            "mongodb://alice:${vault::mongo/pass@word}@db.example:27017",
            "mongodb://${vault::mongo/login}@db.example"
    })
    void shouldListWhenOnlyTheCredentialsComeFromAVault(String connectionString) {
        assertThat(ConnectionService.takesMoreThanCredentialsFromAVault(connectionString)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "${vault::mongo/uri}",
            "mongodb://db.example/${vault::orders/database}",
            "mongodb://db.example/${vault::orders/data@base}",
            "mongodb://${vault::mongo/username}:${vault::mongo/password}@db.example/${vault::orders/database}",
            "mongodb://alice:secret@${vault::mongo/host}:27017/inventory",
            "mongodb://alice:secret@db.example/inventory?authSource=${vault::mongo/auth-database}",
            "mongodb://${vault::mongo/hosts}/inventory",
            "mongodb+srv://db.example/?appName=${vault::mongo/app}"
    })
    void shouldNotListWhenAnythingElseComesFromAVault(String connectionString) {
        assertThat(ConnectionService.takesMoreThanCredentialsFromAVault(connectionString)).isTrue();
    }
}

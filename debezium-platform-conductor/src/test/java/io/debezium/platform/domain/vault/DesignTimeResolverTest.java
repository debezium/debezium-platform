/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.BadRequestException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.environment.vault.SecretStoreClient;
import io.debezium.platform.environment.vault.SecretStoreClientFactory;
import io.debezium.platform.environment.vault.SecretStoreException;
import io.debezium.platform.environment.vault.VaultCheckScope;

class DesignTimeResolverTest {

    private static final String RUNTIME_PATH = "db/ecommerce/creds/pipeline";
    private static final String DESIGN_TIME_PATH = "db/ecommerce/creds/conductor-metadata";

    private VaultBindingService bindings;
    private SecretStoreClientFactory stores;
    private SecretStoreClient store;
    private DesignTimeResolver resolver;

    @BeforeEach
    void setUp() {
        bindings = mock(VaultBindingService.class);
        stores = mock(SecretStoreClientFactory.class);
        store = mock(SecretStoreClient.class);
        when(stores.available()).thenReturn(true);
        when(stores.open()).thenReturn(store);
        resolver = new DesignTimeResolver(bindings, stores);
    }

    @Test
    void shouldGiveBackAConnectionWithoutReferencesAsItIsAndReadNothing() {
        Connection connection = connection(Map.of("hostname", "db", "password", "typed"));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection)) {
            assertThat(resolved.connection()).isSameAs(connection);
            assertThat(resolved.fromVault()).isFalse();
            // Nothing special about the log either: this is every connection of before.
            assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
        }

        verifyNoInteractions(bindings, stores);
    }

    @Test
    void shouldGiveBackAConnectionWithoutConfigurationAsItIs() {
        Connection connection = connection(null);

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection)) {
            assertThat(resolved.connection()).isSameAs(connection);
        }
    }

    @Test
    void shouldPutTheValuesReadAtTheDesignTimePathInACopy() {
        Map<String, Object> config = referencing();
        Connection connection = connection(config);
        catalog(config, vault("ecommerce", RUNTIME_PATH, DESIGN_TIME_PATH));
        when(store.read(DESIGN_TIME_PATH)).thenReturn(Map.of("username", "meta", "password", "s3cret", "other", "unused"));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection)) {
            assertThat(resolved.fromVault()).isTrue();
            assertThat(resolved.connection()).isNotSameAs(connection);
            assertThat(resolved.connection().getConfig())
                    .containsEntry("hostname", "db")
                    .containsEntry("port", 5432)
                    .containsEntry("username", "meta")
                    .containsEntry("password", "s3cret");
            assertThat(resolved.connection().getId()).isEqualTo(7L);
            assertThat(resolved.connection().getName()).isEqualTo("orders");
            assertThat(resolved.connection().getType()).isEqualTo(ConnectionEntity.Type.POSTGRESQL);
            assertThat(resolved.connection().toString()).doesNotContain("s3cret");
        }

        // The connection as it is stored keeps its references.
        assertThat(connection.getConfig()).containsEntry("password", "${vault::ecommerce/password}");
        // One login and one read for the two keys of the vault.
        verify(stores, times(1)).open();
        verify(store, times(1)).read(DESIGN_TIME_PATH);
        verify(store, never()).read(RUNTIME_PATH);
    }

    @Test
    void shouldReadAtTheRuntimePathWhenTheVaultHasNoDesignTimePath() {
        for (String designTimePath : new String[]{ null, "", "  " }) {
            Map<String, Object> config = referencing();
            catalog(config, vault("ecommerce", RUNTIME_PATH, designTimePath));
            when(store.read(RUNTIME_PATH)).thenReturn(Map.of("username", "u", "password", "p"));

            try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection(config))) {
                assertThat(resolved.connection().getConfig()).containsEntry("password", "p");
            }
        }
    }

    @Test
    void shouldMarkTheThreadForTheLogWhileTheResolvedConnectionIsOpen() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, null));
        when(store.read(RUNTIME_PATH)).thenReturn(Map.of("username", "meta", "password", "s3cret"));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection(config))) {
            assertThat(VaultCheckScope.coversCurrentThread()).isTrue();
        }

        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    /**
     * A value that is empty is a value: the check runs with it, and not with the text of the
     * reference.
     */
    @Test
    void shouldUseAnEmptyValueLikeAnyOther() {
        Map<String, Object> config = new HashMap<>();
        config.put("api.key", "${vault::qdrant/key}");
        Vault qdrant = vault("qdrant", "kv/data/qdrant", null);
        when(bindings.catalogFor(config)).thenReturn(Map.of("qdrant", qdrant));
        when(store.read("kv/data/qdrant")).thenReturn(Map.of("key", ""));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection(config))) {
            assertThat(resolved.fromVault()).isTrue();
            assertThat(resolved.connection().getConfig()).containsEntry("api.key", "");
            assertThat(VaultCheckScope.coversCurrentThread()).isTrue();
        }
    }

    @Test
    void shouldReadEachVaultOnce() {
        Map<String, Object> config = new HashMap<>();
        config.put("username", "${vault::db/username}");
        config.put("password", "${vault::db/password}");
        config.put("jaas", "user=${vault::kafka/user} pass=${vault::kafka/pass} again=${vault::kafka/pass}");
        Vault db = vault("db", "kv/data/db", null);
        Vault kafka = vault("kafka", "kv/data/kafka", null);
        when(bindings.catalogFor(config)).thenReturn(Map.of("db", db, "kafka", kafka));
        when(store.read("kv/data/db")).thenReturn(Map.of("username", "u", "password", "p"));
        when(store.read("kv/data/kafka")).thenReturn(Map.of("user", "ku", "pass", "kp"));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection(config))) {
            assertThat(resolved.connection().getConfig()).containsEntry("jaas", "user=ku pass=kp again=kp");
        }

        verify(stores, times(1)).open();
        verify(store, times(1)).read("kv/data/db");
        verify(store, times(1)).read("kv/data/kafka");
    }

    @Test
    void shouldPassOnTheRefusalOfTheCatalog() {
        Map<String, Object> config = referencing();
        when(bindings.catalogFor(config)).thenThrow(new BadRequestException("No vault named 'ecommerce' is registered"));

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(BadRequestException.class);

        verify(stores, never()).open();
    }

    @Test
    void shouldNotReadWhenThePlatformIsNotSetUpForIt() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, null));
        when(stores.available()).thenReturn(false);

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(CredentialsNotReadException.class)
                .hasMessageContaining("pipeline.vault.design-time.enabled")
                .hasMessageContaining("not tried");

        verify(stores, never()).open();
        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    @Test
    void shouldKeepTheSessionWithTheStoreOpenUntilTheCheckIsOver() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, DESIGN_TIME_PATH));
        when(store.read(DESIGN_TIME_PATH)).thenReturn(Map.of("username", "meta", "password", "s3cret"));

        try (DesignTimeResolver.Resolved resolved = resolver.resolve(connection(config))) {
            // Credentials made on demand end with the session: the check still needs them here.
            verify(store, never()).close();
        }

        verify(store, times(1)).close();
    }

    @Test
    void shouldCloseTheSessionWithTheStoreAtOnceWhenTheValuesAreNotRead() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, DESIGN_TIME_PATH));
        when(store.read(any())).thenThrow(new SecretStoreException("Request to /v1/" + DESIGN_TIME_PATH + " failed with HTTP 403"));

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(CredentialsNotReadException.class);

        verify(store, times(1)).close();
    }

    @Test
    void shouldSayWhichVaultAndPathTheStoreRefused() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, DESIGN_TIME_PATH));
        when(store.read(any())).thenThrow(new SecretStoreException("Request to /v1/" + DESIGN_TIME_PATH + " failed with HTTP 403"));

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(CredentialsNotReadException.class)
                .hasMessageContaining("'ecommerce'")
                .hasMessageContaining(DESIGN_TIME_PATH)
                .hasMessageContaining("HTTP 403");

        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    @Test
    void shouldSayWhenThePlatformCannotLogIn() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, null));
        when(stores.open()).thenThrow(new SecretStoreException("The role the platform logs in to the secret store with is not set"));

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(CredentialsNotReadException.class)
                .hasMessageContaining("role");
    }

    @Test
    void shouldNameAMissingValueAndNoneOfThoseTheSecretHolds() {
        Map<String, Object> config = referencing();
        catalog(config, vault("ecommerce", RUNTIME_PATH, null));
        when(store.read(RUNTIME_PATH)).thenReturn(Map.of("user", "meta", "pass", "s3cret"));

        assertThatThrownBy(() -> resolver.resolve(connection(config)))
                .isInstanceOf(CredentialsNotReadException.class)
                // The first of the two that is looked for, whichever it is.
                .hasMessageMatching(".*holds no value named '(username|password)' .*")
                .hasMessageContaining(RUNTIME_PATH)
                .satisfies(thrown -> assertThat(thrown.getMessage())
                        .doesNotContain("meta").doesNotContain("s3cret").doesNotContain("'user'").doesNotContain("'pass'"));

        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    private void catalog(Map<String, Object> config, Vault vault) {
        // Read before the stubbing starts: the vault is a mock too.
        String name = vault.getName();
        when(bindings.catalogFor(config)).thenReturn(Map.of(name, vault));
    }

    private static Map<String, Object> referencing() {
        Map<String, Object> config = new HashMap<>();
        config.put("hostname", "db");
        config.put("port", 5432);
        config.put("username", "${vault::ecommerce/username}");
        config.put("password", "${vault::ecommerce/password}");
        return config;
    }

    private static Connection connection(Map<String, Object> config) {
        Connection connection = mock(Connection.class);
        when(connection.getId()).thenReturn(7L);
        when(connection.getName()).thenReturn("orders");
        when(connection.getType()).thenReturn(ConnectionEntity.Type.POSTGRESQL);
        when(connection.getConfig()).thenReturn(config);
        return connection;
    }

    private static Vault vault(String name, String path, String designTimePath) {
        Vault vault = mock(Vault.class);
        when(vault.getName()).thenReturn(name);
        when(vault.getPath()).thenReturn(path);
        when(vault.getDesignTimePath()).thenReturn(designTimePath);
        when(vault.getItems()).thenReturn(List.of("username", "password"));
        return vault;
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.BadRequestException;

import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.Vault;
import io.debezium.platform.environment.vault.SecretStoreClient;
import io.debezium.platform.environment.vault.SecretStoreClientFactory;
import io.debezium.platform.environment.vault.SecretStoreException;
import io.debezium.platform.environment.vault.VaultCheckScope;

/**
 * Gives a check the credentials that a configuration only refers to.
 * <p>
 * The platform stores {@code ${vault::<vault>/<key>}} where a credential is expected, and a
 * pipeline reads the value when it starts. Three things the platform does itself need the value
 * too: checking a connection, listing the collections behind it, and checking a signal
 * collection. For those, and only for the time of the call, the platform reads the secret store
 * with its own identity and puts the values in a copy of the configuration.
 * </p>
 * <p>
 * The values are read at the design-time path of the vault, or at its runtime path when it has
 * none. For credentials made on demand the two differ: the design-time path gives a login that
 * can look at the catalog of a database and not replicate it.
 * </p>
 * <p>
 * Nothing read here is kept after the call, saved, returned or written to the log: the caller
 * answers in words of its own when {@link Resolved#fromVault()} is true, and what is logged
 * while the check runs is logged without its text. {@link VaultCheckScope} says why.
 * </p>
 */
@ApplicationScoped
public class DesignTimeResolver {

    private final VaultBindingService vaultBindingService;
    private final SecretStoreClientFactory secretStores;

    public DesignTimeResolver(VaultBindingService vaultBindingService, SecretStoreClientFactory secretStores) {
        this.vaultBindingService = vaultBindingService;
        this.secretStores = secretStores;
    }

    /**
     * The connection with the values of its references, to be used inside a
     * try-with-resources block and not beyond it.
     *
     * @throws BadRequestException for a reference the catalog cannot answer, as when it is saved
     * @throws CredentialsNotReadException when the values could not be read
     */
    public Resolved resolve(Connection connection) {
        Map<String, Object> config = connection.getConfig();
        Set<VaultKey> references = config == null ? Set.of() : VaultReferenceParser.parse(config);

        // The usual case, and the only one while vault integration is off: nothing to read.
        if (references.isEmpty()) {
            return new Resolved(connection, false, null);
        }

        Map<String, Vault> vaults = vaultBindingService.catalogFor(config);

        if (!secretStores.available()) {
            throw new CredentialsNotReadException("This connection takes its credentials from a vault, and the platform is not set up "
                    + "to read the secret store itself (pipeline.vault.design-time.enabled is false). It was not tried. "
                    + "A pipeline reads the credentials with its own identity when it starts.");
        }

        SecretStoreClient store;
        try {
            store = secretStores.open();
        }
        catch (SecretStoreException e) {
            throw new CredentialsNotReadException("The platform cannot read the secret store: " + e.getMessage(), e);
        }

        // The session is not closed here when all goes well: the check that follows needs
        // what was read to be still valid. It ends with the Resolved that is returned.
        try {
            Map<VaultKey, String> values = read(store, vaults, references);

            return new Resolved(new ResolvedConnection(connection, VaultReferenceParser.substitute(config, values::get)), true, store);
        }
        catch (RuntimeException e) {
            store.close();
            throw e;
        }
    }

    private Map<VaultKey, String> read(SecretStoreClient store, Map<String, Vault> vaults, Set<VaultKey> references) {
        Map<VaultKey, String> values = new LinkedHashMap<>();
        Set<String> names = new LinkedHashSet<>();
        references.forEach(reference -> names.add(reference.vault()));

        for (String name : names) {
            Vault vault = vaults.get(name);
            String path = vault.getDesignTimePath() == null || vault.getDesignTimePath().isBlank()
                    ? vault.getPath()
                    : vault.getDesignTimePath();

            Map<String, String> read;
            try {
                read = store.read(path);
            }
            catch (SecretStoreException e) {
                throw new CredentialsNotReadException("The platform could not read the credentials of vault '" + name + "' at '"
                        + path + "': " + e.getMessage(), e);
            }

            for (VaultKey reference : references) {
                if (!reference.vault().equals(name)) {
                    continue;
                }
                String value = read.get(reference.key());
                if (value == null) {
                    // The names the secret does hold are not listed: the platform shows of the
                    // secret store only what was registered in the catalog.
                    throw new CredentialsNotFoundException("The secret of vault '" + name + "' at '" + path
                            + "' holds no value named '" + reference.key() + "' (referenced by " + reference.expression() + ").");
                }
                values.put(reference, value);
            }
        }
        return values;
    }

    /**
     * A connection ready for a check. While it is open, and when its values come from the
     * secret store, what the current thread and the threads it starts write to the log is
     * written without its text.
     * <p>
     * Closing it ends the session with the secret store. The session lasts as long as the
     * check on purpose: credentials that the store makes on demand are removed when the
     * session ends, so they must not be removed before the check has used them.
     * </p>
     */
    public static final class Resolved implements AutoCloseable {

        /**
         * What a caller answers in place of the message of a check that failed with values of
         * a vault.
         */
        public static final String MESSAGE_NOT_SHOWN = "The message of this check is not shown: the connection uses values read "
                + "from a vault, and the message could quote them. The log of the platform has the type of the error.";

        private final Connection connection;
        private final boolean fromVault;
        private final VaultCheckScope scope;
        private final SecretStoreClient store;

        private Resolved(Connection connection, boolean fromVault, SecretStoreClient store) {
            this.connection = connection;
            this.fromVault = fromVault;
            this.store = store;
            this.scope = fromVault ? VaultCheckScope.open() : null;
        }

        /**
         * The connection to run the check with. It is the one given when it holds no reference.
         */
        public Connection connection() {
            return connection;
        }

        /**
         * Whether the connection holds values read from the secret store, an empty one
         * included. No text the check produces is then passed on: neither its message nor the
         * message of an error.
         */
        public boolean fromVault() {
            return fromVault;
        }

        @Override
        public void close() {
            // The log first, so that a session that could not be ended is logged with its text.
            try {
                if (scope != null) {
                    scope.close();
                }
            }
            finally {
                if (store != null) {
                    store.close();
                }
            }
        }
    }
}

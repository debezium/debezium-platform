/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain;

import static jakarta.transaction.Transactional.TxType.SUPPORTS;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.blazebit.persistence.CriteriaBuilderFactory;
import com.blazebit.persistence.view.EntityViewManager;

import io.debezium.platform.data.dto.CollectionTree;
import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.data.model.ConnectionEntity;
import io.debezium.platform.domain.vault.CredentialsNotFoundException;
import io.debezium.platform.domain.vault.CredentialsNotReadException;
import io.debezium.platform.domain.vault.DesignTimeResolver;
import io.debezium.platform.domain.vault.VaultBindingService;
import io.debezium.platform.domain.vault.VaultReferenceParser;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.domain.views.refs.ConnectionReference;
import io.debezium.platform.environment.connection.ConnectionValidator;
import io.debezium.platform.environment.connection.ConnectionValidatorFactory;
import io.debezium.platform.environment.connection.source.MongoDbSourceInspector;
import io.debezium.platform.environment.connection.source.SourceInspectionException;
import io.debezium.platform.environment.connection.source.SourceInspector;
import io.debezium.platform.environment.connection.source.SourceInspectorFactory;
import io.debezium.platform.environment.database.DatabaseConnectionConfiguration;
import io.debezium.platform.error.ErrorCodes;
import io.debezium.platform.error.NotFoundException;

@ApplicationScoped
public class ConnectionService extends AbstractService<ConnectionEntity, Connection, ConnectionReference> {

    private static final Logger LOGGER = LoggerFactory.getLogger(ConnectionService.class);
    public static final String CONNECTION_REFERENCE_ATTRIBUTE = "connection";
    static final String DATABASE_NAME_IS_A_REFERENCE = "The database name of this connection is a reference to a vault, and a list of"
            + " its collections would show the value. Nothing was read. Write the database name in the connection, or type the"
            + " names of the collections.";
    static final String CONNECTION_STRING_HOLDS_A_REFERENCE = "The connection string of this connection takes more than its user name and"
            + " its password from a vault, and a list of its collections could show a part of that value. Nothing was read. Write"
            + " the hosts, the database and the options in the connection string, or type the names of the collections.";

    /** The start of a MongoDB connection string, up to the end of the user name and the password. */
    private static final Pattern MONGODB_CREDENTIALS = Pattern.compile("^mongodb(?:\\+srv)?://[^/?@]*@");
    private static final String REFERENCE_MARK = "\0";

    private final SourceService sourceService;
    private final DestinationService destinationService;
    private final ConnectionValidatorFactory connectionValidatorFactory;
    private final SourceInspectorFactory sourceInspectorFactory;
    private final VaultBindingService vaultBindingService;
    private final DesignTimeResolver designTimeResolver;

    public ConnectionService(EntityManager em, CriteriaBuilderFactory cbf, EntityViewManager evm,
                             SourceService sourceService, DestinationService destinationService,
                             ConnectionValidatorFactory connectionValidatorFactory,
                             SourceInspectorFactory sourceInspectorFactory,
                             VaultBindingService vaultBindingService,
                             DesignTimeResolver designTimeResolver) {
        super(ConnectionEntity.class, Connection.class, ConnectionReference.class, em, cbf, evm);

        this.sourceService = sourceService;
        this.destinationService = destinationService;
        this.connectionValidatorFactory = connectionValidatorFactory;
        this.sourceInspectorFactory = sourceInspectorFactory;
        this.vaultBindingService = vaultBindingService;
        this.designTimeResolver = designTimeResolver;
    }

    @Override
    public Connection create(Connection view) {
        vaultBindingService.validate(view.getConfig());
        return super.create(view);
    }

    @Override
    public Connection update(Connection view) {
        vaultBindingService.validate(view.getConfig());
        return super.update(view);
    }

    @Transactional(SUPPORTS)
    public Optional<ConnectionReference> findReferenceById(Long id) {
        var result = evm.find(em, ConnectionReference.class, id);
        return Optional.ofNullable(result);
    }

    @Override
    @Transactional(Transactional.TxType.REQUIRED)
    public void onChange(Connection connection) {
        // Saving each source and destination again derives its vault bindings from the new
        // references of the connection, in the same transaction as the connection itself, and
        // then redeploys the pipelines that use it.
        sourceService.findViewByReference(CONNECTION_REFERENCE_ATTRIBUTE, connection.getId())
                .forEach(sourceService::update);
        destinationService.findViewByReference(CONNECTION_REFERENCE_ATTRIBUTE, connection.getId())
                .forEach(destinationService::update);
    }

    /**
     * Tries the connection. Where its configuration holds vault references, the values are read
     * from the secret store for this one try (see {@link DesignTimeResolver}). When they cannot
     * be read, nothing is tried and the answer says why, with
     * {@link ErrorCodes#CREDENTIALS_NOT_READ}. When they are read, the answer tells whether the
     * try succeeded and of which kind the failure is, and not the message of the system that
     * was tried: it may quote a value.
     */
    public ConnectionValidationResult validateConnection(@NotNull @Valid Connection connection) {

        ConnectionValidator connectionValidator = connectionValidatorFactory.getValidator(connection.getType().name());

        try (DesignTimeResolver.Resolved resolved = designTimeResolver.resolve(connection)) {
            return resolved.fromVault()
                    ? validateWithVaultValues(connectionValidator, resolved.connection())
                    : connectionValidator.validate(connection);
        }
        catch (CredentialsNotFoundException e) {
            LOGGER.warn("Connection of type {} has a missing credential: {}", connection.getType(), e.getMessage());
            return new ConnectionValidationResult(false, e.getMessage(), ErrorCodes.CREDENTIALS_NOT_FOUND.name());
        }
        catch (CredentialsNotReadException e) {
            LOGGER.warn("Connection of type {} not tried: {}", connection.getType(), e.getMessage());
            return new ConnectionValidationResult(false, e.getMessage(), ErrorCodes.CREDENTIALS_NOT_READ.name());
        }
    }

    /**
     * Tries a connection that holds values read from a vault, and answers in words of the
     * platform.
     */
    private ConnectionValidationResult validateWithVaultValues(ConnectionValidator connectionValidator, Connection resolved) {
        try {
            ConnectionValidationResult result = connectionValidator.validate(resolved);
            return result.valid()
                    ? ConnectionValidationResult.successful()
                    : new ConnectionValidationResult(false, DesignTimeResolver.Resolved.MESSAGE_NOT_SHOWN, errorCode(result.errorType()));
        }
        catch (RuntimeException e) {
            // Logged here, on the thread whose log lines are written without their text.
            LOGGER.error("Unable to verify connection of type {}", resolved.getType(), e);
            return new ConnectionValidationResult(false, DesignTimeResolver.Resolved.MESSAGE_NOT_SHOWN, ErrorCodes.GENERIC_ERROR.name());
        }
    }

    /**
     * The kind of failure a check reported, when it is one of the known kinds. A check is free
     * to put any text there, so anything else is answered as a generic error.
     */
    private static String errorCode(String reported) {
        for (ErrorCodes code : ErrorCodes.values()) {
            if (code.name().equals(reported)) {
                return reported;
            }
        }
        return ErrorCodes.GENERIC_ERROR.name();
    }

    /**
     * Whether a MongoDB connection string holds a reference anywhere but in its user name and
     * its password: among the hosts, as the database, in an option, or as the whole string.
     */
    static boolean takesMoreThanCredentialsFromAVault(String connectionString) {
        // Each reference is first replaced by one mark: a reference holds a slash, and a slash
        // is where the pattern stops looking for the end of the user name and the password.
        String marked = VaultReferenceParser.mark(connectionString, REFERENCE_MARK);
        Matcher credentials = MONGODB_CREDENTIALS.matcher(marked);
        String afterCredentials = credentials.find() ? marked.substring(credentials.end()) : marked;
        return afterCredentials.contains(REFERENCE_MARK);
    }

    /**
     * Lists the collections behind a connection, with the values of its vault references read
     * for this one call.
     * <p>
     * The list names the database. A connection whose database name is a reference is therefore
     * not listed: the answer would give back a value read from the vault. A MongoDB connection
     * names its database in its connection string, and its list names every database of the
     * server: it is listed only when the user name and the password are all it takes from a vault.
     *
     * @throws CredentialsNotReadException when the connection holds references and their values
     *             could not be read, or when its database name can come from a reference
     */
    public CollectionTree listAvailableCollections(Long id) {

        Connection connectionConfig = findById(id).orElseThrow(() -> new NotFoundException(id));
        refuseAListThatWouldShowAVaultValue(connectionConfig);

        try (DesignTimeResolver.Resolved resolved = designTimeResolver.resolve(connectionConfig)) {
            return resolved.fromVault()
                    ? listCollectionsWithVaultValues(resolved.connection())
                    : listCollections(connectionConfig);
        }
    }

    private static void refuseAListThatWouldShowAVaultValue(Connection connection) {
        Map<String, Object> config = connection.getConfig();
        if (config == null) {
            return;
        }
        if (config.get(DatabaseConnectionConfiguration.DATABASE) instanceof String database
                && !VaultReferenceParser.parse(database).isEmpty()) {
            throw new CredentialsNotReadException(DATABASE_NAME_IS_A_REFERENCE);
        }
        if (config.get(MongoDbSourceInspector.MONGODB_CONNECTION_STRING) instanceof String connectionString
                && takesMoreThanCredentialsFromAVault(connectionString)) {
            throw new CredentialsNotReadException(CONNECTION_STRING_HOLDS_A_REFERENCE);
        }
    }

    private CollectionTree listCollections(Connection connection) {
        try {
            SourceInspector sourceInspector = sourceInspectorFactory.getSourceInspector(connection.getType());

            return sourceInspector.listAvailableCollections(connection);
        }
        catch (SourceInspectionException e) {
            throw e;
        }
        catch (Exception e) {
            LOGGER.error("Unable to get available collections from connection {}", connection.getId(), e);
            throw new SourceInspectionException("Unable to get available collections", e);
        }
    }

    /**
     * Lists the collections behind a connection that holds values read from a vault. What is
     * thrown on holds neither the message of the error nor the error itself.
     */
    private CollectionTree listCollectionsWithVaultValues(Connection resolved) {
        try {
            SourceInspector sourceInspector = sourceInspectorFactory.getSourceInspector(resolved.getType());

            return sourceInspector.listAvailableCollections(resolved);
        }
        catch (Exception e) {
            // Logged here, on the thread whose log lines are written without their text.
            LOGGER.error("Unable to get available collections from connection {}", resolved.getId(), e);
            throw new SourceInspectionException("Unable to get available collections. " + DesignTimeResolver.Resolved.MESSAGE_NOT_SHOWN);
        }
    }

}

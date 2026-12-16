/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.destination;

import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import org.apache.fluss.client.ConnectionFactory;
import org.apache.fluss.client.admin.Admin;
import org.apache.fluss.config.Configuration;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.ConnectionConfigUtils;
import io.debezium.platform.environment.connection.ConnectionValidator;
import io.debezium.util.Strings;

/**
 * Implementation of {@link ConnectionValidator} for Apache Fluss Sink connections.
 * <p>
 * Checks that the required properties are present, then connects to the Fluss cluster with the
 * Fluss client and verifies that the configured default database exists. The Fluss sink creates
 * tables on demand but never creates the database, so a missing database is reported as a failure.
 * </p>
 */
@Named("FLUSS")
@ApplicationScoped
public class FlussConnectionValidator implements ConnectionValidator {

    private static final String BOOTSTRAP_SERVERS = "bootstrap.servers";
    private static final String DEFAULT_DATABASE = "default.database";

    private final int connectionTimeoutSeconds;

    public FlussConnectionValidator(@ConfigProperty(name = "destinations.fluss.connection.timeout") int connectionTimeoutSeconds) {
        this.connectionTimeoutSeconds = connectionTimeoutSeconds;
    }

    @Override
    public ConnectionValidationResult validate(Connection connectionConfig) {
        if (connectionConfig == null) {
            return ConnectionValidationResult.failed("Connection configuration cannot be null");
        }

        Map<String, Object> config = connectionConfig.getConfig();
        String bootstrapServers = ConnectionConfigUtils.getString(config, BOOTSTRAP_SERVERS);
        if (Strings.isNullOrBlank(bootstrapServers)) {
            return ConnectionValidationResult.failed("Bootstrap servers must be specified for Fluss connection");
        }

        String defaultDatabase = ConnectionConfigUtils.getString(config, DEFAULT_DATABASE);
        if (Strings.isNullOrBlank(defaultDatabase)) {
            return ConnectionValidationResult.failed("Default database must be specified for Fluss connection");
        }

        return checkCluster(bootstrapServers.trim(), defaultDatabase.trim());
    }

    private ConnectionValidationResult checkCluster(String bootstrapServers, String defaultDatabase) {
        // Creating the connection may block on the initial metadata fetch, so the whole check is bounded
        ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "fluss-connection-validator");
            thread.setDaemon(true);
            return thread;
        });
        Future<Boolean> databaseExists = executor.submit(() -> databaseExists(bootstrapServers, defaultDatabase));
        try {
            if (databaseExists.get(connectionTimeoutSeconds, TimeUnit.SECONDS)) {
                return ConnectionValidationResult.successful();
            }
            return ConnectionValidationResult.failed("Fluss database '" + defaultDatabase + "' does not exist");
        }
        catch (TimeoutException e) {
            databaseExists.cancel(true);
            return ConnectionValidationResult.failed("Fluss connection error: timed out after " + connectionTimeoutSeconds + " seconds");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ConnectionValidationResult.failed("Fluss connection error: interrupted");
        }
        catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return ConnectionValidationResult.failed("Fluss connection error: " + cause.getMessage());
        }
        finally {
            executor.shutdownNow();
        }
    }

    private boolean databaseExists(String bootstrapServers, String defaultDatabase) throws Exception {
        Configuration flussConfig = new Configuration();
        flussConfig.setString(BOOTSTRAP_SERVERS, bootstrapServers);
        try (org.apache.fluss.client.Connection connection = ConnectionFactory.createConnection(flussConfig);
                Admin admin = connection.getAdmin()) {
            return admin.databaseExists(defaultDatabase).get(connectionTimeoutSeconds, TimeUnit.SECONDS);
        }
    }
}

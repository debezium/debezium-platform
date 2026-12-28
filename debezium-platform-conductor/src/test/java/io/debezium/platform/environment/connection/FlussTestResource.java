/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection;

import java.util.Map;

import org.apache.fluss.client.Connection;
import org.apache.fluss.client.ConnectionFactory;
import org.apache.fluss.client.admin.Admin;
import org.apache.fluss.config.Configuration;
import org.apache.fluss.metadata.DatabaseDescriptor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

/**
 * Starts a Fluss cluster (ZooKeeper + coordinator + tablet server) for integration testing.
 * <p>
 * Host networking is used so that the coordinator and tablet server advertise addresses reachable
 * by the test JVM, as the Debezium Server Fluss tests do. Host networking only works with a Docker
 * daemon running on the same host (Linux, or Docker Desktop with host networking enabled).
 * </p>
 */
public class FlussTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String DATABASE = "inventory";

    private static final String FLUSS_IMAGE = "apache/fluss:0.9.0-incubating";
    private static final String ZOOKEEPER_IMAGE = "zookeeper:3.9";
    private static final int COORDINATOR_PORT = 9123;
    private static final int TABLET_PORT = 10123;
    private static final int ZK_PORT = 2181;

    private static final String BOOTSTRAP_SERVERS = "127.0.0.1:%d".formatted(COORDINATOR_PORT);

    private static final GenericContainer<?> ZOOKEEPER = new GenericContainer<>(DockerImageName.parse(ZOOKEEPER_IMAGE))
            .withNetworkMode("host")
            .waitingFor(Wait.forLogMessage(".*binding to port.*", 1));

    private static final GenericContainer<?> COORDINATOR = new GenericContainer<>(DockerImageName.parse(FLUSS_IMAGE))
            .withNetworkMode("host")
            .withEnv("FLUSS_PROPERTIES", flussProperties(COORDINATOR_PORT))
            .withCommand("coordinatorServer")
            .waitingFor(Wait.forLogMessage(".*End initializing coordinator context.*", 1));

    private static final GenericContainer<?> TABLET = new GenericContainer<>(DockerImageName.parse(FLUSS_IMAGE))
            .withNetworkMode("host")
            .withEnv("FLUSS_PROPERTIES", flussProperties(TABLET_PORT))
            .withCommand("tabletServer")
            .waitingFor(Wait.forLogMessage(".*Registered tablet server.*", 1));

    private static String flussProperties(int bindPort) {
        return "bind.listeners: FLUSS://127.0.0.1:%d\nzookeeper.address: 127.0.0.1:%d".formatted(bindPort, ZK_PORT);
    }

    public static String getBootstrapServers() {
        return BOOTSTRAP_SERVERS;
    }

    @Override
    public Map<String, String> start() {
        ZOOKEEPER.start();
        COORDINATOR.start();
        TABLET.start();
        createDatabase();
        return Map.of();
    }

    private static void createDatabase() {
        Configuration flussConfig = new Configuration();
        flussConfig.setString("bootstrap.servers", BOOTSTRAP_SERVERS);
        try (Connection connection = ConnectionFactory.createConnection(flussConfig);
                Admin admin = connection.getAdmin()) {
            admin.createDatabase(DATABASE, DatabaseDescriptor.EMPTY, true).get();
        }
        catch (Exception e) {
            throw new IllegalStateException("Failed to create Fluss test database", e);
        }
    }

    @Override
    public void stop() {
        TABLET.stop();
        COORDINATOR.stop();
        ZOOKEEPER.stop();
    }
}

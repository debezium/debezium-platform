/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.util.Map;

/**
 * A session of the platform with the secret store, for the time of one check.
 */
public interface SecretStoreClient extends AutoCloseable {

    /**
     * Reads the values at a path of the secret store.
     *
     * @param path the path as the store's HTTP API knows it, without the leading {@code /v1/}
     * @return the values by name, never empty
     * @throws SecretStoreException when the store refuses, does not answer or holds nothing usable
     */
    Map<String, String> read(String path);

    /**
     * Ends the session when the check it was opened for is over. The store is asked to forget
     * the session and what was made in it. The check does not depend on the answer: a session
     * that could not be ended is not an error of the check, and nothing is thrown.
     */
    @Override
    void close();
}

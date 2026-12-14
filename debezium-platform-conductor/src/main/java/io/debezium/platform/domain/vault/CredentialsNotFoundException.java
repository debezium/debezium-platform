/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

/**
 * The secret store was read, but it has no value under a referenced key. This is a definite
 * configuration error, not a temporary inability to check the connection.
 */
public class CredentialsNotFoundException extends CredentialsNotReadException {

    private static final long serialVersionUID = 1L;

    public CredentialsNotFoundException(String message) {
        super(message);
    }
}

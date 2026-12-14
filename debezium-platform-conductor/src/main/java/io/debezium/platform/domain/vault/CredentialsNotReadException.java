/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

/**
 * The platform could not read, for a check, the credentials a configuration refers to: it is
 * not set up to read the secret store, the store refused or did not answer, or the secret does
 * not hold a value the configuration names. It is also what a check answers when it reads
 * nothing because its answer would show a value.
 * <p>
 * The message is written for the person at the form. It names the vault, the path and the
 * reason, and never a value.
 * </p>
 */
public class CredentialsNotReadException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CredentialsNotReadException(String message) {
        super(message);
    }

    public CredentialsNotReadException(String message, Throwable cause) {
        super(message, cause);
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.error;

public enum ErrorCodes {

    GENERIC_ERROR,
    CONNECTION_ERROR,
    /**
     * The connection takes credentials from a vault and the platform could not read them, so
     * nothing was tried against the system the connection points to. It says nothing about the
     * connection itself: a pipeline reads the credentials with an identity of its own.
     */
    CREDENTIALS_NOT_READ,
    /**
     * The store was read, but it has no value under a referenced key. The connection cannot work
     * until the value is added, so this is not a reason to allow saving it anyway.
     */
    CREDENTIALS_NOT_FOUND
}

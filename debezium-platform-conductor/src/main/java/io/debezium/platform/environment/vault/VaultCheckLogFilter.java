/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.logging.Filter;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtLogRecord;

/**
 * Writes a log record of a thread marked by {@link VaultCheckScope} without its text.
 * <p>
 * What is kept is what the code decides and not the data: the logger, the level, and for an
 * error its type, its stack, its causes and its suppressed errors, and for a database error its
 * SQL state and code. What is left out is the message of the record with its parameters, the
 * message of every error, and the name of a thread that the check started (a driver names its
 * threads after the host it talks to). The thread that runs the check keeps its name: it is a
 * thread of the platform. {@link VaultCheckScope} says why the text cannot be trusted.
 * </p>
 * <p>
 * Not touched: the diagnostic context of the record (MDC). The platform puts nothing of a
 * connection there, and neither do the client libraries it uses today.
 * </p>
 * <p>
 * Records of other threads pass untouched, at the cost of one look at a thread local.
 * </p>
 */
public final class VaultCheckLogFilter implements Filter {

    static final String THREAD_NOT_SHOWN = "thread started by a check that uses values read from a vault";
    static final String MESSAGE_NOT_SHOWN = "[message not shown: written during a check that uses values read from a vault]";

    @Override
    public boolean isLoggable(LogRecord record) {
        if (!VaultCheckScope.coversCurrentThread()) {
            return true;
        }

        if (record instanceof ExtLogRecord formatted) {
            formatted.setMessage(MESSAGE_NOT_SHOWN, ExtLogRecord.FormatStyle.NO_FORMAT);
            if (VaultCheckScope.startedByACheck()) {
                formatted.setThreadName(THREAD_NOT_SHOWN);
            }
        }
        else {
            record.setMessage(MESSAGE_NOT_SHOWN);
        }
        record.setParameters(null);

        Throwable thrown = record.getThrown();
        if (thrown != null && !(thrown instanceof WithoutMessage)) {
            record.setThrown(WithoutMessage.of(thrown, Collections.newSetFromMap(new IdentityHashMap<>()), 0));
        }
        return true;
    }

    /**
     * Stands in the log for an error: the same type name and the same stack, with the causes and
     * the suppressed errors treated the same way, and no message.
     */
    static final class WithoutMessage extends Throwable {

        private static final long serialVersionUID = 1L;
        // Deep enough for any real error, and an end for one that refers to itself.
        private static final int MAX_DEPTH = 32;

        private final String shownAs;

        private WithoutMessage(Throwable original) {
            // No message, and the cause left open for initCause below.
            super((String) null);
            this.shownAs = describe(original);
            setStackTrace(original.getStackTrace());
        }

        static WithoutMessage of(Throwable original, Set<Throwable> seen, int depth) {
            if (original == null || depth >= MAX_DEPTH || !seen.add(original)) {
                return null;
            }
            WithoutMessage copy = new WithoutMessage(original);
            WithoutMessage cause = of(original.getCause(), seen, depth + 1);
            if (cause != null) {
                copy.initCause(cause);
            }
            for (Throwable suppressed : original.getSuppressed()) {
                WithoutMessage suppressedCopy = of(suppressed, seen, depth + 1);
                if (suppressedCopy != null) {
                    copy.addSuppressed(suppressedCopy);
                }
            }
            return copy;
        }

        /**
         * A database tells most of what went wrong in two codes, and they are not data.
         */
        private static String describe(Throwable original) {
            String type = original.getClass().getName();
            if (original instanceof SQLException sql) {
                return type + " [SQL state " + sql.getSQLState() + ", code " + sql.getErrorCode() + "]";
            }
            return type;
        }

        @Override
        public String toString() {
            return shownAs;
        }
    }
}

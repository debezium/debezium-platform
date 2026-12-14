/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.time.Duration;

/**
 * Marks the thread that runs a check with values read from the secret store, from the moment
 * the values are handed to the check until it has ended.
 * <p>
 * A check gives the values to code that was not written for secrets: a database driver, the
 * client of a message broker, the validators around them. Such code quotes its settings in
 * errors and in log lines, whole or in part, as they are or changed (a user name taken out of a
 * connection string, a password replaced by stars with the host left beside it). Looking for a
 * value in a text therefore cannot be trusted. Instead, what is written to the log from a marked
 * thread is written without its text: see {@link VaultCheckLogFilter}.
 * </p>
 * <p>
 * A thread that the check starts is marked too, because a client library works with threads of
 * its own; the mark is inherited when a thread is created. Such a thread may write a last line
 * after the check has returned, so its mark holds for {@link #GRACE} longer. After that it is
 * an ordinary thread again, whatever became of it. No value is kept for this, only the mark.
 * </p>
 * <p>
 * Not covered: a line written by a thread that existed before the check and that a client
 * library shares with the rest of the platform.
 * </p>
 */
public final class VaultCheckScope implements AutoCloseable {

    /**
     * How long a thread started by a check stays marked after the check has ended.
     */
    public static final Duration GRACE = Duration.ofSeconds(60);

    private static final InheritableThreadLocal<VaultCheckScope> CURRENT = new InheritableThreadLocal<>();

    private final VaultCheckScope outer;
    private final long ownerThreadId;
    private final long graceNanos;
    // Written once, by the thread that closes the scope; read by the threads it started.
    private volatile long endedAtNanos;
    private volatile boolean ended;

    private VaultCheckScope(VaultCheckScope outer, Duration grace) {
        this.outer = outer;
        this.ownerThreadId = Thread.currentThread().threadId();
        this.graceNanos = grace.toNanos();
    }

    /**
     * Marks the current thread until the returned scope is closed, by the same thread.
     */
    public static VaultCheckScope open() {
        return open(GRACE);
    }

    static VaultCheckScope open(Duration grace) {
        VaultCheckScope scope = new VaultCheckScope(CURRENT.get(), grace);
        CURRENT.set(scope);
        return scope;
    }

    /**
     * Whether the current thread runs such a check, or was started by one that is running or
     * ended a moment ago.
     */
    public static boolean coversCurrentThread() {
        VaultCheckScope scope = CURRENT.get();
        return scope != null && scope.active();
    }

    /**
     * Whether the current thread was started by such a check, as opposed to running it. A
     * client library names its threads itself, and may put a host or a user in the name.
     */
    public static boolean startedByACheck() {
        VaultCheckScope scope = CURRENT.get();
        return scope != null && scope.active() && scope.ownerThreadId != Thread.currentThread().threadId();
    }

    private boolean active() {
        return !ended || System.nanoTime() - endedAtNanos < graceNanos;
    }

    /**
     * Ends the check. The thread that ran it is unmarked at once: it goes back to a pool and
     * serves other requests.
     */
    @Override
    public void close() {
        endedAtNanos = System.nanoTime();
        ended = true;
        if (outer == null) {
            CURRENT.remove();
        }
        else {
            CURRENT.set(outer);
        }
    }
}

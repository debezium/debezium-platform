/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.logging.Filter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtHandler;
import org.jboss.logmanager.ExtLogRecord;
import org.junit.jupiter.api.Test;

/**
 * The values in these tests stand for what a check may be given from a vault: a whole value, a
 * part of one, one that a validator changed, a short one. None is told to the filter.
 */
class VaultCheckLogFilterTest {

    private final VaultCheckLogFilter filter = new VaultCheckLogFilter();

    @Test
    void shouldLeaveARecordOfAnotherThreadAsItIs() {
        SQLException thrown = new SQLException("no such user alice");
        ExtLogRecord record = record("Unable to connect as {0}", thrown, "alice");

        assertThat(filter.isLoggable(record)).isTrue();

        assertThat(record.getFormattedMessage()).isEqualTo("Unable to connect as alice");
        assertThat(record.getThrown()).isSameAs(thrown);
    }

    @Test
    void shouldWriteARecordOfACheckWithoutItsMessageAndItsParameters() {
        ExtLogRecord record = record("Unable to verify connection to MongoDb at host {0}", null,
                "mongodb://alice:****@db.example:27017/admin");

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            assertThat(filter.isLoggable(record)).isTrue();
        }

        assertThat(record.getFormattedMessage()).isEqualTo(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
        assertThat(record.getParameters()).isNull();
        assertThat(record.getLevel()).isEqualTo(Level.SEVERE);
        assertThat(record.getLoggerName()).isEqualTo(VaultCheckLogFilterTest.class.getName());
    }

    @Test
    void shouldWriteAMessageThatWasBuiltBeforeItWasLoggedWithoutItsTextToo() {
        ExtLogRecord record = record("AdminClientConfig values: bootstrap.servers = [db.example:9092]", null);

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
        }

        assertThat(record.getFormattedMessage()).isEqualTo(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
    }

    @Test
    void shouldKeepTheTypeTheStackAndTheCodesOfAnErrorAndNotItsMessage() {
        SQLException cause = new SQLException("password authentication failed for user \"alice\"", "28P01", 7);
        IllegalStateException thrown = new IllegalStateException("Unable to list the tables of db.example", cause);
        ExtLogRecord record = record("Inspection failed", thrown);

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
        }

        Throwable logged = record.getThrown();
        assertThat(logged).isNotSameAs(thrown);
        assertThat(logged.toString()).isEqualTo("java.lang.IllegalStateException");
        assertThat(logged.getMessage()).isNull();
        assertThat(logged.getStackTrace()).isEqualTo(thrown.getStackTrace());
        assertThat(logged.getCause().toString()).isEqualTo("java.sql.SQLException [SQL state 28P01, code 7]");
        assertThat(logged.getCause().getStackTrace()).isEqualTo(cause.getStackTrace());
        assertThat(printed(logged)).doesNotContain("alice").doesNotContain("db.example").contains("Caused by: java.sql.SQLException");
    }

    /**
     * Closing a connection can add an error to the one that is thrown. It is an error like the
     * others: its type is kept, its message is not.
     */
    @Test
    void shouldTreatASuppressedErrorLikeTheOthers() {
        SQLException thrown = new SQLException("connection failed");
        thrown.addSuppressed(new SQLException("password authentication failed for user alice", "28P01"));
        ExtLogRecord record = record("Unable to verify connection", thrown);

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
        }

        Throwable logged = record.getThrown();
        assertThat(logged.getSuppressed()).hasSize(1);
        assertThat(logged.getSuppressed()[0].toString()).isEqualTo("java.sql.SQLException [SQL state 28P01, code 0]");
        assertThat(printed(logged)).doesNotContain("alice").contains("Suppressed: java.sql.SQLException");
    }

    @Test
    void shouldEndOnErrorsThatReferToEachOther() {
        IllegalStateException first = new IllegalStateException("alice");
        IllegalStateException second = new IllegalStateException("alice again", first);
        first.addSuppressed(second);
        ExtLogRecord record = record("Unable to verify connection", second);

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
        }

        assertThat(printed(record.getThrown())).doesNotContain("alice").contains("java.lang.IllegalStateException");
    }

    /**
     * A driver names its threads itself: the one of MongoDB puts the host in the name, and the
     * name is printed with every line. The thread that runs the check keeps its own.
     */
    @Test
    void shouldNotShowTheNameOfAThreadThatTheCheckStarted() throws Exception {
        ExtLogRecord ofTheCheck = record("Unable to connect", null);
        ofTheCheck.setThreadName("executor-thread-1");
        ExtLogRecord ofTheDriver = record("Exception in monitor thread", null);

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(ofTheCheck);
            Thread monitor = new Thread(() -> {
                ofTheDriver.setThreadName(Thread.currentThread().getName());
                filter.isLoggable(ofTheDriver);
            }, "cluster-1-db.example:27017");
            monitor.start();
            monitor.join(5000);
        }

        assertThat(ofTheCheck.getThreadName()).isEqualTo("executor-thread-1");
        assertThat(ofTheDriver.getThreadName()).isEqualTo(VaultCheckLogFilter.THREAD_NOT_SHOWN);
        assertThat(ofTheDriver.getFormattedMessage()).isEqualTo(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
    }

    /**
     * A record passes the filter of every handler it reaches.
     */
    @Test
    void shouldLeaveARecordItHasAlreadySeenAsItIs() {
        ExtLogRecord record = record("Unable to connect as {0}", new SQLException("alice"), "alice");

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
            Throwable afterTheFirstHandler = record.getThrown();
            filter.isLoggable(record);

            assertThat(record.getThrown()).isSameAs(afterTheFirstHandler);
            assertThat(record.getFormattedMessage()).isEqualTo(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
        }
    }

    @Test
    void shouldHandleARecordThatIsNotOfTheLogManager() {
        LogRecord record = new LogRecord(Level.SEVERE, "Unable to connect as {0}");
        record.setParameters(new Object[]{ "alice" });

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            filter.isLoggable(record);
        }

        assertThat(record.getMessage()).isEqualTo(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
        assertThat(record.getParameters()).isNull();
    }

    /**
     * Through real handlers, one nested in another as the platform has them, and one that
     * already had a filter of its own.
     */
    @Test
    void shouldReachEveryHandlerNestedOnesIncludedAndKeepTheFilterAHandlerHad() {
        Capturing console = new Capturing();
        Capturing file = new Capturing();
        List<String> askedOfTheFileFilter = new ArrayList<>();
        Filter ofTheFile = record -> {
            askedOfTheFileFilter.add(record.getMessage());
            return !record.getMessage().contains("dropped by the file");
        };
        file.setFilter(ofTheFile);
        Capturing delayed = new Capturing();
        delayed.setHandlers(new Handler[]{ console, file });

        Set<Handler> reached = Collections.newSetFromMap(new IdentityHashMap<>());
        VaultCheckLogProtection.install(delayed, reached);
        assertThat(reached).containsExactlyInAnyOrder(delayed, console, file);
        // A second start of the platform in the same process changes nothing.
        Filter afterTheFirstStart = file.getFilter();
        VaultCheckLogProtection.install(delayed, Collections.newSetFromMap(new IdentityHashMap<>()));
        assertThat(file.getFilter()).isSameAs(afterTheFirstStart);

        console.publish(record("ordinary line for {0}", null, "alice"));
        file.publish(record("dropped by the file", null));
        try (VaultCheckScope scope = VaultCheckScope.open()) {
            console.publish(record("Unable to connect as {0}", new SQLException("alice"), "alice"));
            file.publish(record("Unable to connect as {0}", new SQLException("alice"), "alice"));
        }

        assertThat(console.messages).containsExactly("ordinary line for alice", VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
        assertThat(file.messages).containsExactly(VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
        assertThat(file.thrown).allSatisfy(thrown -> assertThat(printed(thrown)).doesNotContain("alice"));
        // The filter the file handler had is still asked, after the text is gone.
        assertThat(askedOfTheFileFilter).containsExactly("dropped by the file", VaultCheckLogFilter.MESSAGE_NOT_SHOWN);
    }

    private static String printed(Throwable thrown) {
        StringWriter text = new StringWriter();
        thrown.printStackTrace(new PrintWriter(text));
        return text.toString();
    }

    private static ExtLogRecord record(String message, Throwable thrown, Object... parameters) {
        ExtLogRecord record = new ExtLogRecord(Level.SEVERE, message, ExtLogRecord.FormatStyle.MESSAGE_FORMAT, VaultCheckLogFilterTest.class.getName());
        record.setLoggerName(VaultCheckLogFilterTest.class.getName());
        record.setParameters(parameters);
        record.setThrown(thrown);
        return record;
    }

    private static final class Capturing extends ExtHandler {

        private final List<String> messages = new ArrayList<>();
        private final List<Throwable> thrown = new ArrayList<>();

        @Override
        protected void doPublish(ExtLogRecord record) {
            messages.add(record.getFormattedMessage());
            if (record.getThrown() != null) {
                thrown.add(record.getThrown());
            }
        }
    }
}

/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;

import org.jboss.logging.Logger;

import io.debezium.platform.environment.logs.LogReader;
import io.quarkus.virtual.threads.VirtualThreads;

@ApplicationScoped
public class LogStreamingService {

    private final Logger logger;
    private final ExecutorService executorService;

    /**
     * A running log stream. Deliberately not {@link java.io.Closeable}: the task routinely outlives
     * the scope that starts it, so being usable in a try-with-resources would invite stopping it the
     * moment that scope exits, before anything has been read. Callers stop it through
     * {@link #stop()}, at the point they actually know the stream is no longer wanted.
     */
    public static class LogStreamingTask implements Runnable {

        private enum State {
            NOT_STARTED,
            RUNNING,
            STOPPED
        }

        private final Logger logger;

        private final String name;
        private final AtomicReference<State> state;
        private final Supplier<LogReader> supplier;
        private final Consumer<String> consumer;
        private final Consumer<Throwable> onFinished;
        private final AtomicReference<LogReader> activeReader;
        private final AtomicReference<Thread> streamingThread;

        public LogStreamingTask(String name, Supplier<LogReader> supplier, Consumer<String> consumer, Logger logger, Consumer<Throwable> onFinished) {
            this.name = name;
            this.supplier = supplier;
            this.consumer = consumer;
            this.logger = logger;
            this.onFinished = onFinished;
            this.state = new AtomicReference<>(State.NOT_STARTED);
            this.activeReader = new AtomicReference<>();
            this.streamingThread = new AtomicReference<>();
        }

        public String getName() {
            return name;
        }

        public boolean isRunning() {
            return state.get() == State.RUNNING;
        }

        public void stop() {
            // Transitioning straight to STOPPED, rather than checking isRunning() and then separately
            // acting on it, is what keeps this atomic with run()'s own NOT_STARTED -> RUNNING
            // transition below: whichever of the two reaches the shared state first decides the
            // outcome, with no window for a stop() landing in between a check and a transition in the
            // other to be missed, and a cancelled task to start running anyway.
            if (state.getAndSet(State.STOPPED) == State.RUNNING) {
                logger.infof("Stopping log streamer for '%s'", name);
            }
            // doStream() can be blocked inside readLine(), waiting on a log that has gone quiet rather
            // than ended, with no further line to return isRunning() to and notice the stop above.
            // Interrupting that read is what forces it to give up: the Kubernetes log channel turns the
            // interrupt into a ClosedByInterruptException. The reader must not be closed here instead:
            // BufferedReader.close() waits on the very lock the blocked read holds, and stop() can be
            // called from an event loop, which must never block.
            Thread thread = streamingThread.get();
            if (thread != null && thread != Thread.currentThread()) {
                thread.interrupt();
            }
        }

        @Override
        public void run() {
            streamingThread.set(Thread.currentThread());
            if (!state.compareAndSet(State.NOT_STARTED, State.RUNNING)) {
                streamingThread.set(null);
                return;
            }
            logger.infof("Starting log streamer for '%s'", name);

            Throwable failure = null;
            try {
                LogReader reader = supplier.get();
                activeReader.set(reader);
                doStream(reader);
                logger.infof("Finished streaming from log %s", name);
            }
            catch (IOException | RuntimeException e) {
                // Interrupting the blocked read from stop() (above) surfaces here as a failure too,
                // even though nothing actually went wrong reading the log.
                if (state.get() != State.STOPPED) {
                    logger.errorf(e, "Error streaming from log %s", name);
                    failure = e;
                }
            }
            finally {
                // The reader is closed here, on the thread that was reading it, rather than in stop():
                // that read has already unwound, either because the log ended or because stop()
                // interrupted it, so close() cannot wait on it.
                state.set(State.STOPPED);
                closeActiveReader();
                streamingThread.set(null);
                onFinished.accept(failure);
            }
        }

        private void closeActiveReader() {
            LogReader reader = activeReader.getAndSet(null);
            if (reader != null) {
                try {
                    reader.close();
                }
                catch (IOException e) {
                    logger.errorf(e, "Error closing log reader for '%s'", name);
                }
            }
        }

        // A null line means the log itself has ended (LogReader#readLine), not that none is available
        // yet: a live log that merely has nothing new right now blocks inside readLine() until either
        // a line or that end arrives, rather than returning null for it.
        private void doStream(LogReader reader) throws IOException {
            while (isRunning()) {
                var line = reader.readLine();
                if (line == null) {
                    return;
                }
                consumer.accept(line);
            }
        }
    }

    public LogStreamingService(Logger logger, @VirtualThreads ExecutorService executorService) {
        this.logger = logger;
        this.executorService = executorService;
    }

    /**
     * Starts streaming the log, passing each line to given consumer.
     *
     * @param consumer   log consumer
     * @param onFinished invoked once the task has stopped streaming, with {@code null} if the log
     *                   ended or {@link LogStreamingTask#stop()} was called, or the failure otherwise
     */
    public LogStreamingTask stream(String name, Supplier<LogReader> logSupplier, Consumer<String> consumer, Consumer<Throwable> onFinished) {
        logger.infof("Starting log streamer for log %s", name);
        var task = new LogStreamingTask(name, logSupplier, consumer, logger, onFinished);
        executorService.submit(task);
        return task;
    }
}

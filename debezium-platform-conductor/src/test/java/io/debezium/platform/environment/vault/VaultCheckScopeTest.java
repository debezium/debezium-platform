/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class VaultCheckScopeTest {

    @Test
    void shouldMarkTheThreadOnlyWhileTheScopeIsOpen() {
        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            assertThat(VaultCheckScope.coversCurrentThread()).isTrue();
        }

        // At once, and not after a delay: the thread goes back to a pool.
        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    @Test
    void shouldKeepTheThreadMarkedUntilTheOuterOfTwoScopesIsClosed() {
        try (VaultCheckScope outer = VaultCheckScope.open()) {
            try (VaultCheckScope inner = VaultCheckScope.open()) {
                assertThat(VaultCheckScope.coversCurrentThread()).isTrue();
            }
            assertThat(VaultCheckScope.coversCurrentThread()).isTrue();
        }
        assertThat(VaultCheckScope.coversCurrentThread()).isFalse();
    }

    @Test
    void shouldNotMarkAThreadThatExistedBeforeTheCheck() throws Exception {
        CountDownLatch ask = new CountDownLatch(1);
        AtomicBoolean covered = new AtomicBoolean(true);
        Thread existing = new Thread(() -> {
            await(ask);
            covered.set(VaultCheckScope.coversCurrentThread());
        });
        existing.start();

        try (VaultCheckScope scope = VaultCheckScope.open()) {
            ask.countDown();
            existing.join(5000);
        }

        assertThat(covered).isFalse();
    }

    @Test
    void shouldMarkAThreadTheCheckStartsDuringTheCheckAndForAWhileAfterIt() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch checkEnded = new CountDownLatch(1);
        AtomicBoolean duringTheCheck = new AtomicBoolean();
        AtomicBoolean rightAfterIt = new AtomicBoolean();
        AtomicBoolean longAfterIt = new AtomicBoolean(true);
        Thread[] ofTheClient = new Thread[1];

        try (VaultCheckScope scope = VaultCheckScope.open(Duration.ofMillis(300))) {
            ofTheClient[0] = new Thread(() -> {
                duringTheCheck.set(VaultCheckScope.coversCurrentThread());
                started.countDown();
                await(checkEnded);
                // The last line of a client that outlives its close.
                rightAfterIt.set(VaultCheckScope.coversCurrentThread());
                sleep(600);
                longAfterIt.set(VaultCheckScope.coversCurrentThread());
            });
            ofTheClient[0].start();
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        }
        checkEnded.countDown();
        ofTheClient[0].join(5000);

        assertThat(duringTheCheck).isTrue();
        assertThat(rightAfterIt).isTrue();
        assertThat(longAfterIt).isFalse();
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

package com.blackjack.server.room;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Tests for TurnTimer. Uses milliseconds so nothing waits for a real 30-second turn. */
public class TurnTimerTest {

    private final TurnTimer timer = new TurnTimer();

    @AfterEach
    void tearDown() {
        timer.shutdown();
    }

    @Test
    void taskRunsAfterTheDelay() throws InterruptedException {
        CountDownLatch ran = new CountDownLatch(1);
        long start = System.nanoTime();
        timer.schedule(ran::countDown, 100, TimeUnit.MILLISECONDS);

        assertTrue(ran.await(5, TimeUnit.SECONDS));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(elapsedMs >= 90, "ran too early: " + elapsedMs + " ms");
    }

    @Test
    void cancelledTaskNeverRunsAndLeavesTheQueue() throws InterruptedException {
        AtomicBoolean ran = new AtomicBoolean();
        ScheduledFuture<?> f = timer.schedule(() -> ran.set(true), 200, TimeUnit.MILLISECONDS);
        assertEquals(1, timer.pendingCount());

        TurnTimer.cancel(f);
        assertTrue(f.isCancelled());
        assertEquals(0, timer.pendingCount()); // removed right away, not left until it expires

        Thread.sleep(400);
        assertFalse(ran.get());
    }

    @Test
    void cancelIsSafeWithNullAndAfterRunning() throws Exception {
        TurnTimer.cancel(null);
        ScheduledFuture<?> f = timer.schedule(() -> { }, 0, TimeUnit.MILLISECONDS);
        f.get(5, TimeUnit.SECONDS);
        assertDoesNotThrow(() -> TurnTimer.cancel(f));
    }

    @Test
    void tasksRunInTimeOrderOnOneThread() throws InterruptedException {
        StringBuilder order = new StringBuilder();
        CountDownLatch done = new CountDownLatch(3);
        timer.schedule(() -> { order.append("C"); done.countDown(); }, 150, TimeUnit.MILLISECONDS);
        timer.schedule(() -> { order.append("A"); done.countDown(); }, 50, TimeUnit.MILLISECONDS);
        timer.schedule(() -> { order.append("B"); done.countDown(); }, 100, TimeUnit.MILLISECONDS);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ABC", order.toString());
    }

    @Test
    void aFailingTaskDoesNotKillTheTimer() throws InterruptedException {
        timer.schedule(() -> { throw new IllegalStateException("bug in a room"); }, 0, TimeUnit.MILLISECONDS);
        CountDownLatch ran = new CountDownLatch(1);
        timer.schedule(ran::countDown, 50, TimeUnit.MILLISECONDS);
        assertTrue(ran.await(5, TimeUnit.SECONDS)); // the next timer still fires
    }

    @Test
    void timerThreadIsADaemon() throws InterruptedException {
        AtomicBoolean daemon = new AtomicBoolean();
        CountDownLatch ran = new CountDownLatch(1);
        timer.schedule(() -> { daemon.set(Thread.currentThread().isDaemon()); ran.countDown(); },
                0, TimeUnit.MILLISECONDS);
        assertTrue(ran.await(5, TimeUnit.SECONDS));
        assertTrue(daemon.get());
    }

    @Test
    void afterShutdownNothingRunsAndSchedulingFails() throws InterruptedException {
        AtomicBoolean ran = new AtomicBoolean();
        timer.schedule(() -> ran.set(true), 100, TimeUnit.MILLISECONDS);
        timer.shutdown();
        timer.shutdown(); // safe twice
        assertTrue(timer.isShutdown());

        Thread.sleep(250);
        assertFalse(ran.get());
        assertThrows(IllegalStateException.class, () -> timer.schedule(() -> { }, 1));
    }

    @Test
    void rejectsBadArguments() {
        assertThrows(NullPointerException.class, () -> timer.schedule(null, 1));
        assertThrows(IllegalArgumentException.class, () -> timer.schedule(() -> { }, -1));
    }

    /**
     * The stale-timer pattern Room will use: a timer that fires after the turn moved on
     * must do nothing, even though cancel() was too late to stop it.
     */
    @Test
    void staleTimerIsIgnoredByTheSequenceCheck() throws InterruptedException {
        AtomicLong turnSeq = new AtomicLong(1);
        AtomicInteger forcedStands = new AtomicInteger();
        CountDownLatch fired = new CountDownLatch(1);

        long seq = turnSeq.get();   // captured when the timer starts
        timer.schedule(() -> {
            if (seq == turnSeq.get()) {
                forcedStands.incrementAndGet();
            }
            fired.countDown();
        }, 100, TimeUnit.MILLISECONDS);

        turnSeq.incrementAndGet();  // the player acted in time; we "forget" to cancel
        assertTrue(fired.await(5, TimeUnit.SECONDS));
        assertEquals(0, forcedStands.get());
    }
}

package com.blackjack.server.room;

import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Schedules per-turn and betting timeouts. One shared timer thread for all rooms.
 */
public class TurnTimer {
    private static final Logger LOG = Logger.getLogger(TurnTimer.class.getName());

    private final ScheduledThreadPoolExecutor scheduler;

    public TurnTimer() {
        scheduler = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "turn-timer");
            t.setDaemon(true);   
            return t;
        });
        scheduler.setRemoveOnCancelPolicy(true);
    }

    /**
     * Runs task once after the given number of seconds. Cancel it with {@link #cancel}.
     */
    public ScheduledFuture<?> schedule(Runnable task, long seconds) {
        return schedule(task, seconds, TimeUnit.SECONDS);
    }

    public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(unit, "unit");
        if (delay < 0) {
            throw new IllegalArgumentException("delay must not be negative, got " + delay);
        }
        try {
            return scheduler.schedule(logErrors(task), delay, unit);
        } catch (RejectedExecutionException e) {
            throw new IllegalStateException("TurnTimer has been shut down", e);
        }
    }

    /**
     * Does not interrupt a task that's already running; Room's turnSeq check handles that case.
     */
    public static void cancel(ScheduledFuture<?> future) {
        if (future != null) {
            future.cancel(false);
        }
    }

    /** Stops the timer thread. Timers that haven't fired yet never run. Safe to call twice. */
    public void shutdown() {
        scheduler.shutdownNow();
    }

    public boolean isShutdown() {
        return scheduler.isShutdown();
    }

    /** Timers waiting to fire (for tests and debugging). */
    int pendingCount() {
        return scheduler.getQueue().size();
    }

    private static Runnable logErrors(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException | Error e) {
                LOG.log(Level.SEVERE, "Timer task failed", e);
                throw e;
            }
        };
    }
}

package com.example.automatic_piano_pico.playback

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class PlaybackDriver internal constructor(
    private val updateScheduler: () -> Unit,
    periodMillis: Long = DEFAULT_PERIOD_MILLIS,
    private val fixedDelayLoop: FixedDelayLoop,
) : AutoCloseable {
    constructor(
        scheduler: PerformanceScheduler,
        periodMillis: Long = DEFAULT_PERIOD_MILLIS,
    ) : this(
        updateScheduler = scheduler::update,
        periodMillis = periodMillis,
        fixedDelayLoop = ExecutorFixedDelayLoop(),
    )

    private val closed = AtomicBoolean(false)

    init {
        fixedDelayLoop.scheduleWithFixedDelay(
            action = {
                if (!closed.get()) {
                    updateScheduler()
                }
            },
            initialDelayMillis = 0L,
            delayMillis = periodMillis,
        )
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            fixedDelayLoop.close()
        }
    }

    private companion object {
        const val DEFAULT_PERIOD_MILLIS = 2L
    }
}

internal interface FixedDelayLoop : AutoCloseable {
    fun scheduleWithFixedDelay(
        action: () -> Unit,
        initialDelayMillis: Long,
        delayMillis: Long,
    )
}

private class ExecutorFixedDelayLoop : FixedDelayLoop {
    private val executor: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "performance-scheduler").apply {
                priority = Thread.MAX_PRIORITY
                isDaemon = true
            }
        }

    override fun scheduleWithFixedDelay(
        action: () -> Unit,
        initialDelayMillis: Long,
        delayMillis: Long,
    ) {
        executor.scheduleWithFixedDelay(
            { action() },
            initialDelayMillis,
            delayMillis,
            TimeUnit.MILLISECONDS,
        )
    }

    override fun close() {
        executor.shutdownNow()
    }
}

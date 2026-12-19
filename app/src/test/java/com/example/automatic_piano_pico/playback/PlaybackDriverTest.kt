package com.example.automatic_piano_pico.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDriverTest {
    @Test
    fun usesTheConfiguredFixedDelayLoopWithoutRealWaiting() {
        val loop = FakeFixedDelayLoop()
        var callbacks = 0
        val driver =
            PlaybackDriver(
                periodMillis = 20L,
                updateScheduler = { callbacks += 1 },
                fixedDelayLoop = loop,
            )

        assertEquals(0L, requireNotNull(loop.initialDelayMillis))
        assertEquals(20L, requireNotNull(loop.delayMillis))
        loop.runOnce()
        loop.runOnce()
        assertEquals(2, callbacks)

        driver.close()
        assertTrue(loop.closed)
        loop.runOnce()
        assertEquals(2, callbacks)
    }
}

private class FakeFixedDelayLoop : FixedDelayLoop {
    private var action: (() -> Unit)? = null
    var initialDelayMillis: Long? = null
        private set
    var delayMillis: Long? = null
        private set
    var closed: Boolean = false
        private set
    override fun scheduleWithFixedDelay(
        action: () -> Unit,
        initialDelayMillis: Long,
        delayMillis: Long,
    ) {
        this.action = action
        this.initialDelayMillis = initialDelayMillis
        this.delayMillis = delayMillis
    }

    fun runOnce() {
        action?.invoke()
    }

    override fun close() {
        closed = true
    }
}

package com.github.kr328.clash.service.widget

import com.github.kr328.clash.core.model.TunnelState
import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficHistoryTest {
    private val connected = WidgetState("node", "profile", TunnelState.Mode.Rule,
        running = true, ready = true, downRate = 120, upRate = 32)

    @Test fun boundsWindowAndDeduplicatesBroadcasts() {
        val history = TrafficHistory()
        history.record(0, connected.copy(downRate = 900))
        for (second in 1L..61L) history.record(second * 1000, connected)
        assertEquals(61, history.samples.size)
        assertEquals(120L, history.peak())
        history.record(61500, connected.copy(upRate = 640))
        assertEquals(60, history.samples.size) // 1000 ms has now fallen outside the window.
        assertEquals(640L, history.peak())
    }

    @Test fun resetsOnDisconnectProfileChangeOrSleep() {
        val history = TrafficHistory()
        history.record(0, connected)
        history.record(1000, connected.copy(subtitle = "other"))
        assertEquals(1, history.samples.size)
        history.record(2000, connected.copy(subtitle = "other", title = "second node"))
        assertEquals(2, history.samples.size)
        history.record(9000, connected.copy(subtitle = "other"))
        assertEquals(1, history.samples.size)
        history.record(10000, connected.copy(ready = false, running = false))
        assertEquals(0L, history.peak())
        assertEquals(0, history.samples.size)
    }
}

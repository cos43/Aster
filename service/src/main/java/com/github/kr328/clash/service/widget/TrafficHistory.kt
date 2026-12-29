package com.github.kr328.clash.service.widget

/** A bounded time window, independent of how often broadcasts cause a refresh. */
class TrafficHistory {
    data class Sample(val time: Long, val down: Long, val up: Long)
    val samples = ArrayDeque<Sample>()
    private var session: String? = null

    fun record(time: Long, state: WidgetState) {
        val last = samples.lastOrNull()
        if (!state.ready || session != state.subtitle || (last != null && time - last.time > 5000)) {
            samples.clear()
        }
        session = state.subtitle
        if (!state.ready) return
        while (samples.isNotEmpty() && time - samples.first().time > WINDOW) samples.removeFirst()
        if (samples.isNotEmpty() && time / 1000 == samples.last().time / 1000) samples.removeLast()
        samples.addLast(Sample(time, state.downRate, state.upRate))
    }

    fun peak() = samples.maxOfOrNull { maxOf(it.down, it.up) } ?: 0L

    companion object { const val WINDOW = 60_000L }
}

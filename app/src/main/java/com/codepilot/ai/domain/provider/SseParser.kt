package com.codepilot.ai.domain.provider

/**
 * Minimal Server-Sent Events line parser (pure Kotlin, unit-testable).
 *
 * Event blocks are separated by blank lines. `event:` sets the event name,
 * repeated `data:` lines are joined with '\n', and comment lines (`:`) are
 * ignored. A trailing block without a final blank line is still emitted.
 */
object SseParser {

    data class Event(val name: String?, val data: String)

    fun parse(lines: Sequence<String>): List<Event> {
        val events = mutableListOf<Event>()
        var eventName: String? = null
        val data = StringBuilder()

        fun flush() {
            if (data.isNotEmpty()) {
                events.add(Event(eventName, data.toString()))
            }
            eventName = null
            data.setLength(0)
        }

        for (raw in lines) {
            val line = raw.trimEnd('\r')
            when {
                line.isEmpty() -> flush()
                line.startsWith(":") -> Unit // keep-alive comment
                line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.removePrefix("data:").trimStart())
                }
                else -> {
                    // Tolerate bare JSON lines sent without a data: prefix.
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line)
                }
            }
        }
        flush()
        return events
    }

    /** Data payloads of all events, in order (the common SSE case). */
    fun dataPayloads(lines: Sequence<String>): List<String> =
        parse(lines).map { it.data }

    /**
     * Incremental parser for live streams: feed lines as they arrive and get
     * each completed event back immediately (blank-line separated).
     */
    class Incremental {
        private var eventName: String? = null
        private val data = StringBuilder()

        /** Returns a completed [Event] when a blank line ends a block, else null. */
        fun feed(rawLine: String): Event? {
            val line = rawLine.trimEnd('\r')
            return when {
                line.isEmpty() -> flush()
                line.startsWith(":") -> null
                line.startsWith("event:") -> {
                    eventName = line.removePrefix("event:").trim()
                    null
                }
                line.startsWith("data:") -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line.removePrefix("data:").trimStart())
                    null
                }
                else -> {
                    if (data.isNotEmpty()) data.append('\n')
                    data.append(line)
                    null
                }
            }
        }

        /** Flush a trailing block that had no final blank line. */
        fun finish(): Event? = flush()

        private fun flush(): Event? {
            if (data.isEmpty()) {
                eventName = null
                return null
            }
            val event = Event(eventName, data.toString())
            eventName = null
            data.setLength(0)
            return event
        }
    }
}

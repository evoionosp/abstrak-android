package org.evoionosp.abstrak.e2e.report

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

enum class EventKind(
    val label: String,
) {
    STEP("STEP"),
    ACTION("do"),
    OBSERVE("see"),
    HTTP("http"),
    APP("app"),
    SERVER("server"),
    FINDING("finding"),
}

data class TimelineEvent(
    val atMillis: Long,
    val actor: String,
    val kind: EventKind,
    val text: String,
)

/** Everything a scenario did and saw, from every device, the browser and the server, in time order. */
class Timeline {
    private val events = CopyOnWriteArrayList<TimelineEvent>()

    fun add(event: TimelineEvent) {
        events += event
        if (event.kind != EventKind.HTTP && event.kind != EventKind.APP) {
            println("${clock(event.atMillis)}  ${event.kind.label.padEnd(7)} ${event.actor.padEnd(13)} ${event.text}")
        }
    }

    fun step(text: String) = add(TimelineEvent(System.currentTimeMillis(), "", EventKind.STEP, text))

    fun action(
        actor: String,
        text: String,
    ) = add(TimelineEvent(System.currentTimeMillis(), actor, EventKind.ACTION, text))

    fun observe(
        actor: String,
        text: String,
    ) = add(TimelineEvent(System.currentTimeMillis(), actor, EventKind.OBSERVE, text))

    fun events(): List<TimelineEvent> = events.sortedBy { it.atMillis }

    companion object {
        private val format = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

        fun clock(atMillis: Long): String = format.format(Instant.ofEpochMilli(atMillis))
    }
}

enum class Severity { BUG, ANNOYANCE, INFO }

data class Finding(
    val severity: Severity,
    val title: String,
    val details: String,
)

/**
 * What a scenario found. A BUG breaks what the app promises (AGENTS.md) or loses the listener's place, and fails the
 * scenario; an ANNOYANCE is behaviour as designed that a listener would trip over; INFO records how things behave.
 */
class Findings(
    private val timeline: Timeline,
) {
    private val found = CopyOnWriteArrayList<Finding>()

    val all: List<Finding> get() = found.toList()

    fun bug(
        title: String,
        details: String,
    ) = record(Finding(Severity.BUG, title, details))

    fun annoyance(
        title: String,
        details: String,
    ) = record(Finding(Severity.ANNOYANCE, title, details))

    fun info(
        title: String,
        details: String,
    ) = record(Finding(Severity.INFO, title, details))

    /** Records a BUG titled [title] when [condition] is false; returns [condition]. */
    fun expect(
        condition: Boolean,
        title: String,
        details: () -> String,
    ): Boolean {
        if (!condition) bug(title, details())
        return condition
    }

    private fun record(finding: Finding) {
        found += finding
        timeline.add(
            TimelineEvent(
                System.currentTimeMillis(),
                finding.severity.name,
                EventKind.FINDING,
                "${finding.title}: ${finding.details}",
            ),
        )
    }
}

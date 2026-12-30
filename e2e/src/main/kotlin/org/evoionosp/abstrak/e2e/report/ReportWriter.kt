package org.evoionosp.abstrak.e2e.report

import java.io.File
import org.evoionosp.abstrak.e2e.Scenario

/**
 * Writes a scenario's report (`<scenario>/report.md`: its story, findings and the merged timeline of every device,
 * the browser and the server) and adds a line to the run's `summary.md`.
 */
object ReportWriter {
    fun write(
        scenario: Scenario,
        startedAt: Long,
    ) {
        val events = scenario.timeline.events().filter { it.atMillis >= startedAt - 1000 }
        val findings = scenario.findings.all
        val report =
            buildString {
                appendLine("# ${scenario.title}")
                appendLine()
                appendLine(scenario.story)
                appendLine()
                appendLine(
                    "Devices: " +
                        scenario.household.phones.joinToString {
                            "${it.name} = ${it.device.serial} (API ${it.device.sdk})"
                        },
                )
                appendLine()
                appendLine("## Findings")
                appendLine()
                if (findings.isEmpty()) appendLine("None: the scenario behaved as expected.")
                findings.forEach { appendLine("- **${it.severity}** ${it.title}: ${it.details}") }
                appendLine()
                appendLine("## Timeline")
                appendLine()
                appendLine("| Time | Who | What | Detail |")
                appendLine("|---|---|---|---|")
                events.forEach { event ->
                    val text = event.text.replace("|", "\\|").replace("\n", " ")
                    val shown = if (event.kind == EventKind.STEP) "**$text**" else text
                    appendLine("| ${Timeline.clock(event.atMillis)} | ${event.actor} | ${event.kind.label} | $shown |")
                }
                appendLine()
                appendLine("Logs and screenshots of each device are in the folders next to this report.")
            }
        File(scenario.dir, "report.md").writeText(report)
        val summary = File(scenario.household.config.reportDir, "summary.md")
        if (!summary.exists()) {
            summary.writeText(
                "# Multi-device run\n\n| Scenario | Bugs | Annoyances | Notes |\n|---|---|---|---|\n",
            )
        }
        val counts = Severity.entries.associateWith { severity -> findings.count { it.severity == severity } }
        summary.appendText(
            "| [${scenario.title}](${scenario.dir.name}/report.md) | ${counts[Severity.BUG]} | " +
                "${counts[Severity.ANNOYANCE]} | ${counts[Severity.INFO]} |\n",
        )
        println("Report: ${File(scenario.dir, "report.md")}")
    }
}

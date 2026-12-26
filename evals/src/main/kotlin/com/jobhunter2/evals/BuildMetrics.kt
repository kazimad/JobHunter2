package com.jobhunter2.evals

import com.jobhunter2.api.Metrics
import kotlinx.coroutines.runBlocking
import java.io.File

/** Puts the numbers of the server and the quality on one page (spec 007). `deploy/metrics.sh` calls it. Free: no LLM is asked. */
fun main(args: Array<String>) {
    val source =
        when (args.getOrNull(1)) {
            "server" -> "с сервера"
            "local" -> "из базы на этом компьютере"
            else -> fail("Запусти deploy/metrics.sh")
        }
    val metrics = json.decodeFromString<Metrics>(File(args[0]).readText())
    val sets = InventedSets(File("."))
    val invented = runBlocking { readInventedQuality(File("."), sets) }
    val report = MetricsReport(metrics, source, readLastMeasurement(File("private"), sets.facts), invented)

    val page = File("../build/metrics.html").canonicalFile
    page.parentFile.mkdirs()
    page.writeText(report.toHtml())

    println(report.headline)
    report.limits
        .filter { it.state == LimitState.BROKEN }
        .forEach { println("  ${it.name}: ${it.actual}, предел: ${it.allowed}") }
    println(page)
}

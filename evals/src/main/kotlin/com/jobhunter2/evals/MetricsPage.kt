package com.jobhunter2.evals

import com.jobhunter2.analysis.Field
import com.jobhunter2.analysis.Verdict
import com.jobhunter2.api.ApplicationStatus
import com.jobhunter2.api.DecisionCount
import com.jobhunter2.api.PeriodMetrics
import com.jobhunter2.api.WorkMetrics
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.time.toJavaInstant

private const val NOTHING = "–"
private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.of("ru"))
private val DAY_AND_TIME = DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", Locale.of("ru"))

/** One file that loads nothing (spec 007, NFR-1). */
fun MetricsReport.toHtml(zone: ZoneId = ZoneId.systemDefault()): String =
    buildString {
        val time = LocalDateTime.ofInstant(metrics.countedAt.toJavaInstant(), zone)
        append("<!DOCTYPE html>\n<html lang=\"ru\">\n<head>\n<meta charset=\"utf-8\">\n")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        append("<title>JobHunter2: метрики</title>\n<style>$STYLE</style>\n</head>\n<body>\n<main>\n")
        append("<h1>${headline.escaped()}</h1>\n")
        note("Посчитано ${time.format(DAY_AND_TIME)}. Числа продукта и эксплуатации: $source, последние 28 дней.")
        limitsSection(limits)
        qualitySection(measurement, invented)
        productSection(this@toHtml)
        workSection(metrics.recent)
        weeksSection(metrics.weeks)
        append("</main>\n</body>\n</html>\n")
    }

private fun StringBuilder.limitsSection(limits: List<Limit>) {
    title("Пределы")
    table(listOf("Что", "Сейчас", "Предел", "Спека", "Состояние"), numbers = 1..2) {
        limits.map { limit ->
            val (style, label) =
                when (limit.state) {
                    LimitState.BROKEN -> "broken" to "✕ Нарушен"
                    LimitState.OLD_MEASUREMENT -> "unknown" to "? Замер устарел"
                    LimitState.NO_DATA -> "unknown" to "– Нет данных"
                    LimitState.KEPT -> "kept" to "✓ Соблюдён"
                }
            listOf(
                limit.name.escaped(),
                (limit.actual ?: NOTHING).escaped(),
                limit.allowed.escaped(),
                limit.spec.escaped(),
                "<span class=\"$style\">$label</span>",
            )
        }
    }
}

private fun StringBuilder.qualitySection(measurement: Measurement?, invented: InventedQuality) {
    title("Качество")
    if (measurement == null) {
        note("Замера на настоящих вакансиях на этом компьютере нет.")
    } else {
        val score = measurement.score
        note(
            "Настоящих вакансий: ${measurement.vacancies}. Замер ${measurement.finishedAt.format(DAY_AND_TIME)}, " +
                "${measurement.model}, промпт ${measurement.promptVersion}.",
        )
        if (measurement.isOld) note("Замер устарел: промпт с тех пор изменился или разобраны не все вакансии.")
        table(listOf("Ошибка в вердикте", "Вакансий"), numbers = 1..1) {
            listOf(
                "Стоп-фактор пропущен" to score.missedStops,
                "Стоп там, где его нет" to score.falseStops,
                "Перепутаны «Нужно уточнить» и «Стоп-факторов нет»" to score.otherVerdicts,
                "Вердикта нет" to score.withoutVerdict,
            ).map { (name, ids) -> listOf(name, ids.withCount().escaped()) }
        }
        table(listOf("Поле", "Верных ответов"), numbers = 1..1) {
            Field.entries.map { listOf(it.title, score.accuracy(it).toText().escaped()) }
        }
    }
    note(
        when {
            !invented.isRecorded -> "Придуманные тексты: ответы на сегодняшний промпт не записаны."
            invented.mistakes == 0 -> "Придуманные тексты: ошибок нет."
            else -> "Придуманные тексты: ошибок ${invented.mistakes}, из них нарушают порог ${invented.problems.size}."
        },
    )
}

private fun StringBuilder.productSection(report: MetricsReport) {
    title("Продукт")
    val decisions = report.metrics.recent.decisions
    figure("Решение за сутки", if (decisions.vacancies == 0) "Нет данных" else decisions.toText())
    note("Доля вакансий, по которым человек принял решение за 24 часа. Вакансии моложе суток не входят.")
    val statuses = report.metrics.statuses
    if (statuses.isEmpty()) return
    val used = statuses.map { it.verdict }.toSet()
    val verdicts = listOf(Verdict.STOP, Verdict.CLARIFY, Verdict.FIT, null).filter { it in used }
    table(listOf("Вердикт") + ApplicationStatus.entries.map { it.title }, numbers = 1..ApplicationStatus.entries.size) {
        verdicts.map { verdict ->
            listOf(verdict.title) +
                ApplicationStatus.entries.map { status ->
                    statuses.find { it.verdict == verdict && it.status == status }?.count?.toString() ?: NOTHING
                }
        }
    }
    note(
        "Человек не согласен с вердиктом. Откликнулся при «Есть стоп-фактор»: ${report.appliedInSpiteOfStop}. " +
            "Пропустил при «Стоп-факторов нет»: ${report.skippedInSpiteOfFit}.",
    )
}

private fun StringBuilder.workSection(recent: PeriodMetrics) {
    title("Эксплуатация")
    val works =
        listOf("Разбор" to recent.facts, "Сравнение с CV" to recent.cvMatch, "Загрузка страницы" to recent.pages)
    table(
        listOf("Работа", "Сколько", "Всего", "В среднем", "Самая дорогая", "Обычно", "95% не дольше", "Сбои"),
        numbers = 1..7,
    ) {
        works.map { (name, work) ->
            if (work == null) return@map listOf(name) + List(7) { NOTHING }
            // Zero for a page would look like a measured price.
            val isFree = work === recent.pages
            val prices = listOf(work.totalUsd, work.averageUsd, work.maxUsd).map { if (isFree) NOTHING else usd(it) }
            listOf(name, "${work.count}") + prices +
                listOf(seconds(work.usualMs / 1000.0), seconds(work.slowMs / 1000.0), work.failuresToText())
        }
    }
    val failures = works.mapNotNull { (_, work) -> work?.failures }.flatMap { it.entries }
    if (failures.isNotEmpty()) {
        note("Виды сбоев: " + failures.joinToString { "${it.key} ${it.value}" } + ".")
    }
}

private fun StringBuilder.weeksSection(weeks: List<PeriodMetrics>) {
    title("По неделям")
    note("Неделя начинается в понедельник по UTC. Последняя ещё не закончилась.")
    table(
        listOf(
            "Неделя с",
            "Решение за сутки",
            "Разборов",
            "Цена разбора",
            "95% не дольше",
            "Сбои",
            "Сравнений",
            "Цена сравнения",
            "Страниц не прочитано",
        ),
        numbers = 1..8,
    ) {
        weeks.map { week ->
            listOf(
                week.from
                    .toJavaInstant()
                    .atZone(ZoneOffset.UTC)
                    .format(DAY),
                week.decisions.toText(),
                week.facts?.count.orNothing(),
                week.facts?.let { usd(it.averageUsd) }.orNothing(),
                week.facts?.let { seconds(it.slowMs / 1000.0) }.orNothing(),
                week.facts?.failuresToText().orNothing(),
                week.cvMatch?.count.orNothing(),
                week.cvMatch?.let { usd(it.averageUsd) }.orNothing(),
                week.pages?.failuresToText().orNothing(),
            )
        }
    }
}

private fun Any?.orNothing(): String = this?.toString() ?: NOTHING

/** Never a percent alone: one of five vacancies and one of a hundred are not the same news. */
internal fun DecisionCount.toText(): String = share(decided, vacancies)

private fun WorkMetrics.failuresToText(): String = share(failures.values.sum(), count)

private fun share(part: Int, all: Int): String =
    if (all == 0) NOTHING else "${(100.0 * part / all).roundToInt()}% ($part из $all)"

private val Verdict?.title: String
    get() =
        when (this) {
            Verdict.STOP -> "Есть стоп-фактор"
            Verdict.CLARIFY -> "Нужно уточнить"
            Verdict.FIT -> "Стоп-факторов нет"
            null -> "Без критериев"
        }

/** The same words as in the app. */
private val ApplicationStatus.title: String
    get() =
        when (this) {
            ApplicationStatus.DECIDING -> "Решаю"
            ApplicationStatus.APPLIED -> "Отклик отправлен"
            ApplicationStatus.INTERVIEW -> "Собеседование"
            ApplicationStatus.OFFER -> "Оффер"
            ApplicationStatus.REJECTED -> "Отказ"
            ApplicationStatus.SKIPPED -> "Пропущено"
        }

private fun StringBuilder.title(text: String) = append("<h2>$text</h2>\n")

private fun StringBuilder.note(text: String) = append("<p>${text.escaped()}</p>\n")

private fun StringBuilder.figure(label: String, value: String) =
    append("<p class=\"figure\"><span>${label.escaped()}</span><strong>${value.escaped()}</strong></p>\n")

/** The cells are ready HTML. The columns of [numbers] stand at the right side. */
private fun StringBuilder.table(header: List<String>, numbers: IntRange, rows: () -> List<List<String>>) {
    fun row(tag: String, cells: List<String>) =
        cells
            .withIndex()
            .joinToString("", "<tr>", "</tr>\n") { (column, cell) ->
                "<$tag${if (column in numbers) " class=\"number\"" else ""}>$cell</$tag>"
            }
    append("<div class=\"wide\"><table>\n<thead>${row("th", header)}</thead>\n<tbody>\n")
    rows().forEach { append(row("td", it)) }
    append("</tbody>\n</table></div>\n")
}

private fun String.escaped(): String = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

private val STYLE =
    """
    :root { color-scheme: light dark; --page: #fff; --text: #191919; --quiet: #666; --line: #ddd;
      --kept: #00700f; --broken: #c02324; }
    @media (prefers-color-scheme: dark) {
      :root { --page: #191919; --text: #efefef; --quiet: #9c9c9c; --line: #3a3a3a; --kept: #3fc452; --broken: #ff8080; }
    }
    body { margin: 0; background: var(--page); color: var(--text); font: 16px/1.5 system-ui, sans-serif; }
    main { max-width: 1040px; margin: 0 auto; padding: 32px 20px 64px; }
    h1 { font-size: 28px; line-height: 1.25; margin: 0 0 8px; }
    h2 { font-size: 20px; margin: 40px 0 8px; }
    p { margin: 8px 0; max-width: 72ch; color: var(--quiet); }
    .figure { display: flex; flex-direction: column; color: var(--text); }
    .figure strong { font-size: 32px; line-height: 1.2; font-weight: 600; }
    .wide { overflow-x: auto; margin: 12px 0; }
    table { border-collapse: collapse; font-size: 14px; }
    th, td { text-align: left; padding: 6px 20px 6px 0; border-bottom: 1px solid var(--line); vertical-align: top; }
    th { font-weight: 600; color: var(--quiet); vertical-align: bottom; }
    .number { text-align: right; font-variant-numeric: tabular-nums; }
    td.number { white-space: nowrap; }
    td span { white-space: nowrap; font-weight: 600; }
    .kept { color: var(--kept); }
    .broken { color: var(--broken); }
    .unknown { color: var(--quiet); }
    """.trimIndent()

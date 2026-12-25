package com.jobhunter2.rules

import com.jobhunter2.analysis.Currency
import com.jobhunter2.analysis.Period

/** Fixed rates: National Bank of Poland, table 249/A/NBP/2026 of 2026-12-23 (FR-11). */
private val PLN_PER_UNIT =
    mapOf(
        Currency.PLN to 1.0,
        Currency.EUR to 4.4388,
        Currency.USD to 4.1542,
        Currency.GBP to 5.3042,
    )

private val HOURS_IN_PERIOD =
    mapOf(
        Period.HOUR to 1.0,
        Period.DAY to 8.0,
        Period.MONTH to 168.0,
        Period.YEAR to 2016.0,
    )

/** Returns null when something is missing or the currency has no known rate. */
internal fun plnPerHour(amount: Double?, currency: Currency?, period: Period?): Double? {
    val pln = PLN_PER_UNIT[currency] ?: return null
    val hours = HOURS_IN_PERIOD[period] ?: return null
    return amount?.let { it * pln / hours }
}

package com.tracking.cashally.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class PeriodType { DAY, MONTH, QUARTER, YEAR, ALL }

/** A period of [type] containing [anchor]. For [PeriodType.ALL] the anchor is ignored. */
data class Period(val type: PeriodType, val anchor: LocalDate) {

    /** First day, or null when unbounded. */
    val start: LocalDate?
        get() = when (type) {
            PeriodType.DAY -> anchor
            PeriodType.MONTH -> anchor.withDayOfMonth(1)
            PeriodType.QUARTER -> LocalDate.of(anchor.year, (quarter - 1) * 3 + 1, 1)
            PeriodType.YEAR -> LocalDate.of(anchor.year, 1, 1)
            PeriodType.ALL -> null
        }

    /** Last day (inclusive), or null when unbounded. */
    val end: LocalDate?
        get() = when (type) {
            PeriodType.DAY -> anchor
            PeriodType.MONTH -> YearMonth.from(anchor).atEndOfMonth()
            PeriodType.QUARTER -> YearMonth.of(anchor.year, quarter * 3).atEndOfMonth()
            PeriodType.YEAR -> LocalDate.of(anchor.year, 12, 31)
            PeriodType.ALL -> null
        }

    val quarter: Int get() = (anchor.monthValue - 1) / 3 + 1

    fun contains(epochDay: Long): Boolean {
        val s = start ?: return true
        return epochDay >= s.toEpochDay() && epochDay <= end!!.toEpochDay()
    }

    fun shift(delta: Long): Period = when (type) {
        PeriodType.DAY -> copy(anchor = anchor.plusDays(delta))
        PeriodType.MONTH -> copy(anchor = anchor.plusMonths(delta))
        PeriodType.QUARTER -> copy(anchor = anchor.plusMonths(delta * 3))
        PeriodType.YEAR -> copy(anchor = anchor.plusYears(delta))
        PeriodType.ALL -> this
    }

    val label: String
        get() = when (type) {
            PeriodType.DAY -> anchor.format(DAY_FORMAT)
            PeriodType.MONTH -> anchor.format(MONTH_FORMAT)
            PeriodType.QUARTER -> "Q$quarter ${anchor.year}"
            PeriodType.YEAR -> anchor.year.toString()
            PeriodType.ALL -> "All time"
        }

    /** Safe to use in a file name. */
    val fileLabel: String
        get() = when (type) {
            PeriodType.DAY -> anchor.toString()
            PeriodType.MONTH -> "%d-%02d".format(anchor.year, anchor.monthValue)
            PeriodType.QUARTER -> "${anchor.year}-Q$quarter"
            PeriodType.YEAR -> anchor.year.toString()
            PeriodType.ALL -> "All"
        }

    companion object {
        val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
        val MONTH_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH)
    }
}

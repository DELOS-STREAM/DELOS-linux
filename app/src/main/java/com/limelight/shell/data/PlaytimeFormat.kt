package com.limelight.shell.data

import com.limelight.shell.platform.ShellText
import com.limelight.R
import java.text.NumberFormat
import java.util.Locale

/** The "Streaming time" amount: minutes under one hour, hours with one decimal from one hour up; no time at all is 0 hours. */
object PlaytimeFormat {
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE

    /** How long, as the unit and amount to show. [tenths] is hours times ten for [Unit.HOURS] and whole minutes for [Unit.MINUTES]. */
    data class Amount(val unit: Unit, val tenths: Long) { enum class Unit { MINUTES, HOURS } }

    /** No time at all is 0 hours; under one minute counts as one minute so that any played app shows something. */
    fun amount(millis: Long): Amount = when {
        millis <= 0 -> Amount(Amount.Unit.HOURS, 0)
        millis < HOUR -> Amount(Amount.Unit.MINUTES, (millis / MINUTE).coerceAtLeast(1))
        else -> Amount(Amount.Unit.HOURS, (millis * 10 + HOUR / 2) / HOUR)
    }

    /** The amount split as the stat block shows it: [number] big ("20.4", "45") and [unit] small ("hours", "minutes", or "h", "min" when [short]). */
    data class Parts(val number: String, val unit: String)

    /**
     * The locale the app shows its texts in: the first of the configuration of the [Resources] the strings come from. The app switches
     * its language per app (`AppLanguage`), which the resources follow and `Locale.getDefault()` does not, so every number, date and upper-casing
     * that sits next to a string of [res] takes its locale from here.
     */
    fun localeOf(res: ShellText): Locale = res.configuration.locales[0]

    /** The amount of [millis] in the language of [res] and the decimal separator of its locale ([localeOf]); zero is "0" with the hours unit (its plural form per language). */
    fun parts(res: ShellText, millis: Long, short: Boolean = false, locale: Locale = localeOf(res)): Parts {
        val amount = amount(millis)
        val count = amount.tenths.toInt()
        return when (amount.unit) {
            Amount.Unit.MINUTES -> Parts(
                NumberFormat.getIntegerInstance(locale).format(count),
                if (short) res.getString(R.string.playtime_unit_minutes_short) else res.getQuantityString(R.plurals.playtime_unit_minutes, count),
            )
            Amount.Unit.HOURS -> {
                val whole = amount.tenths % 10 == 0L
                val hours = (amount.tenths / 10).toInt()
                Parts(
                    if (whole) NumberFormat.getIntegerInstance(locale).format(hours) else decimal(amount.tenths, locale),
                    when {
                        short -> res.getString(R.string.playtime_unit_hours_short)
                        whole -> res.getQuantityString(R.plurals.playtime_unit_hours, hours)
                        else -> res.getString(R.string.playtime_unit_hours_fraction)
                    },
                )
            }
        }
    }

    /** [tenths] as a number with one decimal in [locale] ("204" gives "20.4" or "20,4"). */
    fun decimal(tenths: Long, locale: Locale): String =
        NumberFormat.getNumberInstance(locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(tenths / 10.0)
}

package com.example.util

import java.util.Calendar
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToLong

private const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"

/** Converts ASCII digits, decimal dot, and minus sign to Persian typography with bidi isolate for negatives. */
fun fa(value: Any): String {
    val sb = StringBuilder()
    var hasMinus = false
    for (ch in value.toString()) {
        when {
            ch in '0'..'9' -> sb.append(FA_DIGITS[ch - '0'])
            ch == '.' -> sb.append('٫')
            ch == '-' -> {
                sb.append('−')
                hasMinus = true
            }
            else -> sb.append(ch)
        }
    }
    val text = sb.toString()
    return if (hasMinus) "\u2066$text\u2069" else text
}

/** Formats a floating-point number to 1 decimal place in Persian digits (e.g. `−۱۴٫۰`). */
fun faOneDecimal(value: Double): String =
    fa(String.format(Locale.US, "%.1f", value))

/** Formats seconds as Persian `M:SS`. */
fun clock(seconds: Double): String {
    val s = max(0, floor(seconds).toInt())
    val m = s / 60
    val rem = s % 60
    return fa("$m:${rem.toString().padStart(2, '0')}")
}

/** Formats a timestamp as `امروز HH:MM`, `دیروز HH:MM`, or `N روز پیش`. */
fun formatWhen(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val nowCal = Calendar.getInstance().apply {
        timeInMillis = nowMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val thenCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val hh = thenCal.get(Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
    val mm = thenCal.get(Calendar.MINUTE).toString().padStart(2, '0')
    val time = fa("$hh:$mm")

    val thenMidnight = Calendar.getInstance().apply {
        timeInMillis = timestampMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val days = ((nowCal.timeInMillis - thenMidnight.timeInMillis) / 86_400_000.0).roundToLong()
    return when {
        days <= 0L -> "امروز $time"
        days == 1L -> "دیروز $time"
        else -> "${fa(days)} روز پیش"
    }
}

package dev.premtechworks.noticue.core.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.premtechworks.noticue.R
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure bucket calculation for relative timestamps (SPEC.md F-13, AC-13.1..AC-13.4).
 * Kept pure Kotlin so unit tests can assert exact thresholds without Android Resources.
 */
sealed interface RelativeTimeBucket {
    data object JustNow : RelativeTimeBucket
    data class Minutes(val count: Int) : RelativeTimeBucket
    data class Hours(val count: Int) : RelativeTimeBucket
    data class Days(val count: Int) : RelativeTimeBucket
    data class AbsoluteDate(val timestampMillis: Long) : RelativeTimeBucket
}

object RelativeTimeFormatter {
    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 60 * MINUTE_MS
    private const val DAY_MS = 24 * HOUR_MS
    private const val WEEK_MS = 7 * DAY_MS

    fun classify(timestampMillis: Long, nowMillis: Long): RelativeTimeBucket {
        val elapsed = (nowMillis - timestampMillis).coerceAtLeast(0L)
        return when {
            elapsed < MINUTE_MS -> RelativeTimeBucket.JustNow
            elapsed < HOUR_MS -> RelativeTimeBucket.Minutes((elapsed / MINUTE_MS).toInt().coerceAtLeast(1))
            elapsed < DAY_MS -> RelativeTimeBucket.Hours((elapsed / HOUR_MS).toInt().coerceAtLeast(1))
            elapsed < WEEK_MS -> RelativeTimeBucket.Days((elapsed / DAY_MS).toInt().coerceAtLeast(1))
            else -> RelativeTimeBucket.AbsoluteDate(timestampMillis)
        }
    }

    fun format(
        context: Context,
        timestampMillis: Long,
        nowMillis: Long,
        locale: Locale = Locale.getDefault(),
    ): String {
        return when (val bucket = classify(timestampMillis, nowMillis)) {
            RelativeTimeBucket.JustNow -> context.getString(R.string.time_now)
            is RelativeTimeBucket.Minutes -> context.resources.getQuantityString(
                R.plurals.time_minutes,
                bucket.count,
                bucket.count,
            )
            is RelativeTimeBucket.Hours -> context.resources.getQuantityString(
                R.plurals.time_hours,
                bucket.count,
                bucket.count,
            )
            is RelativeTimeBucket.Days -> context.resources.getQuantityString(
                R.plurals.time_days,
                bucket.count,
                bucket.count,
            )
            is RelativeTimeBucket.AbsoluteDate -> {
                DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(bucket.timestampMillis))
            }
        }
    }
}

/**
 * Emits the current epoch millis and ticks once every 60 seconds while composed
 * so relative timestamps stay accurate without scrolling (SPEC.md F-13 AC-13.3).
 */
@Composable
fun rememberMinuteTicker(): Long {
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            nowMillis = System.currentTimeMillis()
        }
    }
    return nowMillis
}

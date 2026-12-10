package app.balancetracker.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/** Start of this day in [zone], as epoch millis. */
fun LocalDate.startMillis(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

/**
 * Today's date as a flow, so a screen that stays open past midnight moves to the new day
 * (the app's process can live for days).
 * A new date is emitted after each local midnight and after [refresh].
 */
class Today(private val now: () -> ZonedDateTime = { ZonedDateTime.now() }) {
    private val refreshes = MutableStateFlow(0)

    /**
     * Reads the clock again. Call when the app comes to the foreground: a wait for midnight that
     * started before the phone slept may end late.
     */
    fun refresh() = refreshes.update { it + 1 }

    @OptIn(ExperimentalCoroutinesApi::class)
    val date: Flow<LocalDate> = refreshes
        .transformLatest {
            while (true) {
                val t = now()
                emit(t.toLocalDate())
                val nextDay = t.toLocalDate().plusDays(1).atStartOfDay(t.zone)
                delay(Duration.between(t, nextDay).toMillis().coerceAtLeast(0) + MARGIN_MS)
            }
        }
        .distinctUntilChanged()

    private companion object {
        /** Wake a little after midnight, never just before it. */
        const val MARGIN_MS = 500L
    }
}

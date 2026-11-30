package io.github.konyaco.kmpuniapp.bridge

import io.github.konyaco.kmpuniapp.bridge.storage.InMemoryKeyValueStore
import io.github.konyaco.kmpuniapp.bridge.util.CalendarDate
import io.github.konyaco.kmpuniapp.bridge.util.generateRequestId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BridgeCoreTest {
    @Test
    fun calendarDateHandlesLeapYearsAndMonthClamping() {
        val leapDay = CalendarDate(2024, 2, 29)
        assertEquals(CalendarDate(2024, 3, 1), leapDay.plusDays(1))
        assertEquals(CalendarDate(2023, 2, 28), leapDay.minusYears(1))
        assertEquals(CalendarDate(2024, 1, 29), leapDay.minusMonths(1))
        assertEquals(366, CalendarDate(2024, 1, 1).daysUntil(CalendarDate(2025, 1, 1)))
        assertEquals(365, CalendarDate(2025, 1, 1).daysUntil(CalendarDate(2026, 1, 1)))
    }

    @Test
    fun calendarDateParsesLocalDateTimeWithTimezoneOffset() {
        // 2026-11-26 08:00:00 UTC+8 == 2026-11-26 00:00:00 UTC
        val utcMs = CalendarDate.parseLocalDateTimeEpochMsOrNull(
            value = "2026-11-26 08:00:00",
            offsetMinutes = 480,
        )
        assertEquals(CalendarDate(2026, 11, 26).toEpochDays() * 86_400_000L, utcMs)
        assertEquals(CalendarDate(2026, 11, 26), CalendarDate.today(nowMs = utcMs!!, offsetMinutes = 480))

        // 2026-11-26 00:00:00 UTC+8 减去 1 秒应跨回 2026-11-25
        val localMidnightUtcMs = CalendarDate.parseLocalDateTimeEpochMsOrNull(
            value = "2026-11-26 00:00:00",
            offsetMinutes = 480,
        )!!
        assertEquals(CalendarDate(2026, 11, 26), CalendarDate.today(nowMs = localMidnightUtcMs, offsetMinutes = 480))
        assertEquals(CalendarDate(2026, 11, 25), CalendarDate.today(nowMs = localMidnightUtcMs - 1_000L, offsetMinutes = 480))
    }

    @Test
    fun inMemoryKeyValueStoreAndRequestIdWork() {
        val store = InMemoryKeyValueStore()
        assertNull(store.getString("k"))
        store.putString("k", "v")
        assertEquals("v", store.getString("k"))
        store.remove("k")
        assertNull(store.getString("k"))

        val id1 = generateRequestId("trace")
        val id2 = generateRequestId("trace")
        assertTrue(id1.startsWith("trace-"))
        assertNotEquals(id1, id2)
    }
}

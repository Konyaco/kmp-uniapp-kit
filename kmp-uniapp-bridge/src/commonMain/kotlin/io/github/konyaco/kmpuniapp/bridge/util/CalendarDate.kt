package io.github.konyaco.kmpuniapp.bridge.util

/** 返回当前 UTC 毫秒时间戳。 */
expect fun currentEpochMs(): Long

/** 返回指定时刻本地时区相对 UTC 的偏移分钟数（例如东八区 UTC+8 返回 +480）。 */
expect fun localTimezoneOffsetMinutes(epochMs: Long): Int

/**
 * Workaround [WA-006]: kotlinx-datetime 在 JS 侧强制拉入 @js-joda/core (+313KB) -> docs/WORKAROUNDS.md#wa-006
 *
 * 零外部依赖的轻量公历日期值类型与计算工具（Howard Hinnant 公历 <-> 纪元天数算法）。
 */
data class CalendarDate(
    val year: Int,
    val month: Int,
    val day: Int,
) : Comparable<CalendarDate> {
    init {
        require(month in 1..12) { "Invalid month: $month" }
        require(day in 1..daysInMonth(year, month)) { "Invalid day $day for $year-$month" }
    }

    fun toEpochDays(): Long = daysFromCivil(year, month, day)

    fun plusDays(days: Int): CalendarDate = fromEpochDays(toEpochDays() + days)

    fun minusDays(days: Int): CalendarDate = fromEpochDays(toEpochDays() - days)

    fun minusMonths(months: Int): CalendarDate {
        val totalMonths = year * 12 + (month - 1) - months
        val targetYear = floorDivInt(totalMonths, 12)
        val targetMonth = totalMonths - targetYear * 12 + 1
        val clampedDay = day.coerceAtMost(daysInMonth(targetYear, targetMonth))
        return CalendarDate(targetYear, targetMonth, clampedDay)
    }

    fun minusYears(years: Int): CalendarDate = minusMonths(years * 12)

    fun daysUntil(other: CalendarDate): Int = (other.toEpochDays() - toEpochDays()).toInt()

    override fun compareTo(other: CalendarDate): Int = toEpochDays().compareTo(other.toEpochDays())

    override fun toString(): String =
        "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"

    companion object {
        private val DATE_TIME_PATTERN =
            Regex("""^(\d{4})-(\d{2})-(\d{2})(?:[ T](\d{2}):(\d{2})(?::(\d{2}))?)?""")

        fun today(
            nowMs: Long = currentEpochMs(),
            offsetMinutes: Int = localTimezoneOffsetMinutes(nowMs),
        ): CalendarDate {
            val localDays = floorDivLong(nowMs + offsetMinutes * 60_000L, 86_400_000L)
            return fromEpochDays(localDays)
        }

        fun parseOrNull(value: String?): CalendarDate? {
            val match = DATE_TIME_PATTERN.find(value?.trim().orEmpty()) ?: return null
            val y = match.groupValues[1].toIntOrNull() ?: return null
            val m = match.groupValues[2].toIntOrNull() ?: return null
            val d = match.groupValues[3].toIntOrNull() ?: return null
            return runCatching { CalendarDate(y, m, d) }.getOrNull()
        }

        /** 解析本地日期时间文本为 UTC 毫秒；若仅有日期则默认取当天 23:59:59。 */
        fun parseLocalDateTimeEpochMsOrNull(
            value: String?,
            offsetMinutes: Int = localTimezoneOffsetMinutes(currentEpochMs()),
            defaultEndOfDay: Boolean = true,
        ): Long? {
            val match = DATE_TIME_PATTERN.find(value?.trim().orEmpty()) ?: return null
            val (yStr, mStr, dStr, hStr, miStr, sStr) = match.destructured
            val y = yStr.toIntOrNull() ?: return null
            val m = mStr.toIntOrNull() ?: return null
            val d = dStr.toIntOrNull() ?: return null
            val date = runCatching { CalendarDate(y, m, d) }.getOrNull() ?: return null
            val hasTime = hStr.isNotEmpty()
            val h = if (hasTime) hStr.toIntOrNull() ?: return null else if (defaultEndOfDay) 23 else 0
            val mi = if (hasTime) miStr.toIntOrNull() ?: return null else if (defaultEndOfDay) 59 else 0
            val s = if (hasTime) sStr.ifEmpty { "0" }.toIntOrNull() ?: return null else if (defaultEndOfDay) 59 else 0
            if (h !in 0..23 || mi !in 0..59 || s !in 0..59) return null
            val localMs = date.toEpochDays() * 86_400_000L + (h * 3600L + mi * 60L + s) * 1000L
            return localMs - offsetMinutes * 60_000L
        }

        fun isLeapYear(year: Int): Boolean = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

        fun daysInMonth(year: Int, month: Int): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> throw IllegalArgumentException("Invalid month: $month")
        }

        fun fromEpochDays(epochDays: Long): CalendarDate {
            val z = epochDays + 719468
            val era = if (z >= 0) z / 146097 else (z - 146096) / 146097
            val doe = z - era * 146097
            val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
            val y = yoe + era * 400
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
            val m = (mp + if (mp < 10) 3 else -9).toInt()
            return CalendarDate((y + if (m <= 2) 1 else 0).toInt(), m, d)
        }

        private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
            val y = (y0 - if (m <= 2) 1 else 0).toLong()
            val era = if (y >= 0) y / 400 else (y - 399) / 400
            val yoe = y - era * 400
            val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146097 + doe - 719468
        }

        private fun floorDivLong(a: Long, b: Long): Long {
            var r = a / b
            if ((a xor b) < 0 && r * b != a) r--
            return r
        }

        private fun floorDivInt(a: Int, b: Int): Int {
            var r = a / b
            if ((a xor b) < 0 && r * b != a) r--
            return r
        }
    }
}

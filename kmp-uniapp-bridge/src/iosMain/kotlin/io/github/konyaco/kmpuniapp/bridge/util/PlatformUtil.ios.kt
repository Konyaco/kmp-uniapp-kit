package io.github.konyaco.kmpuniapp.bridge.util

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.NSUUID
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMTForDate
import platform.Foundation.timeIntervalSince1970

actual fun generateRequestId(prefix: String): String = "$prefix-${NSUUID().UUIDString()}"

actual fun currentEpochMs(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

actual fun localTimezoneOffsetMinutes(epochMs: Long): Int {
    val date = NSDate(timeIntervalSinceReferenceDate = (epochMs / 1000.0) - 978307200.0)
    return (NSTimeZone.localTimeZone.secondsFromGMTForDate(date) / 60L).toInt()
}

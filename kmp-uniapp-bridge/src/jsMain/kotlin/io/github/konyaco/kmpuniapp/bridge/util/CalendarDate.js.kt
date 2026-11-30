package io.github.konyaco.kmpuniapp.bridge.util

import kotlin.js.Date

actual fun currentEpochMs(): Long = Date.now().toLong()

/** JS Date.getTimezoneOffset() 东八区返回 -480，取反为 +480 */
actual fun localTimezoneOffsetMinutes(epochMs: Long): Int =
    -Date(epochMs.toDouble()).getTimezoneOffset()

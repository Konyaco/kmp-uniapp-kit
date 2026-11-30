package io.github.konyaco.kmpuniapp.bridge.util

import java.util.TimeZone

actual fun currentEpochMs(): Long = System.currentTimeMillis()

actual fun localTimezoneOffsetMinutes(epochMs: Long): Int =
    TimeZone.getDefault().getOffset(epochMs) / 60_000

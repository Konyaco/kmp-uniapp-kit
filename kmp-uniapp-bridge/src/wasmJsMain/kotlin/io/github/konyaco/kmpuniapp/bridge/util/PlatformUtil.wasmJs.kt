package io.github.konyaco.kmpuniapp.bridge.util

import kotlin.random.Random

private var wasmSeqCounter = 0

@JsFun("() => Date.now()")
private external fun jsDateNow(): Double

@JsFun("(ms) => -new Date(ms).getTimezoneOffset()")
private external fun jsTimezoneOffsetMinutes(ms: Double): Int

actual fun generateRequestId(prefix: String): String {
    wasmSeqCounter = (wasmSeqCounter + 1) and 0xFFFF
    val partA = Random.nextInt(0, Int.MAX_VALUE).toString(16).padStart(8, '0')
    val partB = Random.nextInt(0, Int.MAX_VALUE).toString(16).padStart(8, '0')
    val seq = wasmSeqCounter.toString(16).padStart(4, '0')
    return "$prefix-$partA-$partB-$seq"
}

actual fun currentEpochMs(): Long = jsDateNow().toLong()

actual fun localTimezoneOffsetMinutes(epochMs: Long): Int =
    jsTimezoneOffsetMinutes(epochMs.toDouble())

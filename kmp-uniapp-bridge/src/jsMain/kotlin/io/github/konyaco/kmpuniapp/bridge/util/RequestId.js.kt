package io.github.konyaco.kmpuniapp.bridge.util

import kotlin.random.Random

private var seqCounter = 0

/**
 * Workaround [WA-005]: 不依赖同步 crypto.getRandomValues 的纯同步 RequestId 实现 -> docs/WORKAROUNDS.md#wa-005
 *
 * 在微信小程序 JSCore / V8 与 H5 均安全可用（仅限链路追踪，勿用于密码学用途）。
 */
actual fun generateRequestId(prefix: String): String {
    seqCounter = (seqCounter + 1) and 0xFFFF
    val partA = Random.nextInt(0, Int.MAX_VALUE).toString(16).padStart(8, '0')
    val partB = Random.nextInt(0, Int.MAX_VALUE).toString(16).padStart(8, '0')
    val seq = seqCounter.toString(16).padStart(4, '0')
    return "$prefix-$partA-$partB-$seq"
}

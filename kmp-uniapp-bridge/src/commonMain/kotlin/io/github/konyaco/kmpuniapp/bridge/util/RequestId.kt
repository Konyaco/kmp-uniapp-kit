package io.github.konyaco.kmpuniapp.bridge.util

/**
 * Workaround [WA-005]: 微信小程序无同步 crypto.getRandomValues，不能在 JS 侧直接调用 kotlin.uuid.Uuid.random() -> docs/WORKAROUNDS.md#wa-005
 *
 * 生成同步请求追踪 ID（仅限链路日志与幂等追踪，非密码学安全随机数）。
 */
expect fun generateRequestId(prefix: String = "req"): String

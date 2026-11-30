package io.github.konyaco.kmpuniapp.bridge.util

import java.util.UUID

actual fun generateRequestId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

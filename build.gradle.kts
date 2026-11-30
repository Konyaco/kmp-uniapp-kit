plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinSerialization) apply false
}

allprojects {
    group = "io.github.konyaco"
    version = "0.1.0-SNAPSHOT"
}

// Workaround [WA-003]: 零外部 npm 依赖时禁用 Kotlin 内置 npm install，避免离线失败与冗余耗时 -> docs/WORKAROUNDS.md#wa-003
tasks.matching { it.name in setOf("kotlinNpmInstall", "kotlinStorePackageLock", "kotlinRestorePackageLock") }.configureEach {
    enabled = false
}

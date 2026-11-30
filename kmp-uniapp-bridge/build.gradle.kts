plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    jvm()
    iosArm64()
    iosSimulatorArm64()

    js {
        useEsModules()
        compilerOptions {
            // 使用 ES2015 原生 class/语法以缩小产物体积（Kotlin/JS 2.4 仅支持 es5 / es2015 两个 target 值），
            // 详见 docs/ARCHITECTURE.md#编译参数说明
            target = "es2015"
            // Workaround [WA-001]: 将 Kotlin 内部 64 位 Long 编译为原生 JS BigInt，避免装箱 Long 类带来的体积与运算开销；
            // 跨出 Kotlin 边界进入 Vue / 微信 setData 前再由 PlainJsEncoder 统一转为 string -> docs/WORKAROUNDS.md#wa-001
            freeCompilerArgs.add("-Xes-long-as-bigint")
        }
        nodejs {
            testTask {
                enabled = false
            }
        }
    }

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            testTask {
                enabled = false
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.androidx.lifecycle.viewmodel)
            api(libs.kotlinx.coroutines.core)
            api(libs.kotlinx.serialization.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

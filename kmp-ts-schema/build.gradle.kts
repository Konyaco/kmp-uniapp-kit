plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
}

dependencies {
    api(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    api(project(":kmp-uniapp-bridge"))
    testImplementation(libs.kotlin.test)
}

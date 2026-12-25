plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktlint)
}

dependencies {
    api(project(":shared"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.anthropic.java)
    testImplementation(project(":rules"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

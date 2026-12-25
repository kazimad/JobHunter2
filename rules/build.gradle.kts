plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktlint)
}

// Only the server and the quality check use the rules. The app must not depend on this module (ADR-008).
dependencies {
    api(project(":shared"))
    testImplementation(libs.kotlin.test)
}

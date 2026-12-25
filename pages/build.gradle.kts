plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktlint)
}

// Everything that comes from strangers' sites is handled here (ADR-013).
dependencies {
    api(project(":shared"))
    api(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    // Annotations in the types of jsoup.
    compileOnly(libs.jspecify)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlin.test)
}

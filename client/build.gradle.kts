import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKmpLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.metro)
    alias(libs.plugins.ktlint)
}

apply(from = rootProject.file("gradle/ios-strings.gradle.kts"))

// What both apps do behind their screens (ADR-037). It shows what the server decided and must not depend on :rules (ADR-008).
kotlin {
    android {
        namespace = "com.jobhunter2.client"
        compileSdk = 37
        minSdk = 26
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
        withHostTest { }
    }
    iosArm64()
    iosSimulatorArm64()
    // Room creates the database through an `expect object`.
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared"))
            api(libs.kotlinx.coroutines.core)
            api(libs.ktor.client.core)
            api(libs.lifecycle.viewmodel)
            api(libs.room.runtime)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        iosTest.dependencies {
            implementation(libs.room.testing)
            // Room brings an old one, and it does not work with the JSON library of the app.
            implementation(libs.kotlinx.serialization.json.okio)
            implementation(libs.sqlite.bundled)
        }
    }
}

dependencies {
    listOf("kspAndroid", "kspIosArm64", "kspIosSimulatorArm64").forEach { add(it, libs.room.compiler) }
}

ktlint {
    // The code of Room is not ours.
    filter { exclude { "/build/generated/" in it.file.path } }
}

// The tables of every version are in git: a new version needs them to test its migration.
room3 {
    schemaDirectory("$projectDir/schemas")
}

// The simulator reads the files of the computer. It gives a test only the variables with this prefix.
tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    environment("SIMCTL_CHILD_SCHEMAS", "$projectDir/schemas")
}

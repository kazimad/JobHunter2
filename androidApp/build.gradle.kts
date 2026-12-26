plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.ktlint)
}

android {
    namespace = "com.jobhunter2.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.jobhunter2.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The number of our server in Google Cloud. It is not a secret, but nobody can sign in without it (README.md).
        val googleClientId = providers.gradleProperty("googleClientId").getOrElse("")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        // The server on the computer: `adb reverse tcp:8080 tcp:8080` makes it local for the phone too.
        debug {
            buildConfigField("String", "SERVER_URL", "\"http://127.0.0.1:8080\"")
        }
        // There is no public server until T21. The domain .invalid never exists, so the session cannot go to a stranger.
        release {
            buildConfigField("String", "SERVER_URL", "\"https://jobhunter.invalid\"")
        }
    }
    // Android 13 and newer lists English and Russian in the language settings of the app (spec 003, NFR-2).
    androidResources {
        generateLocaleConfig = true
    }
    bundle {
        // The questions are copied in English, whatever the language of the phone is.
        language { enableSplit = false }
    }
}

// The tables of every version are in git: a new version needs them to test its migration.
room3 {
    schemaDirectory("$projectDir/schemas")
}

// The app shows what the server decided. It must not depend on :rules (ADR-008).
dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.datastore.preferences)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.room.runtime)
    implementation(libs.work.runtime)
    ksp(libs.room.compiler)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}

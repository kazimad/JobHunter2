import com.google.firebase.crashlytics.buildtools.gradle.CrashlyticsExtension
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinCompose)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.googleServices)
    alias(libs.plugins.crashlytics)
    alias(libs.plugins.ktlint)
}

// What only the author has: the key that signs the release and the address of the server. `deploy/setup-release.sh` writes them into
// `~/.gradle/gradle.properties`. Without them the release is not signed and has no server, as in CI (docs/RELEASE.md).
val releaseKey = providers.gradleProperty("jobhunterKeyFile").orNull
val releaseServer = providers.gradleProperty("jobhunterServerUrl").getOrElse("https://jobhunter.invalid")
check(releaseServer.startsWith("https://")) { "The session must not travel without encryption: $releaseServer" }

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
        // The number of our server in Google Cloud. It is not a secret, but nobody can sign in without it (docs/DEVELOPMENT.md).
        val googleClientId = providers.gradleProperty("googleClientId").getOrElse("")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                val password = providers.gradleProperty("jobhunterKeyPassword").get()
                storeFile = file(releaseKey)
                storePassword = password
                keyAlias = "release"
                keyPassword = password
            }
        }
    }
    buildTypes {
        // The server on the computer: `adb reverse tcp:8080 tcp:8080` makes it local for the phone too.
        debug {
            buildConfigField("String", "SERVER_URL", "\"http://127.0.0.1:8080\"")
        }
        // The domain .invalid never exists, so without the settings the session cannot go to a stranger.
        release {
            buildConfigField("String", "SERVER_URL", "\"$releaseServer\"")
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            configure<CrashlyticsExtension> {
                // Without the mapping the console shows short names instead of ours. Only a real release needs it (docs/RELEASE.md).
                mappingFileUploadEnabled = providers.gradleProperty("uploadMapping").isPresent
            }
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

// Only the author has `src/release/google-services.json`. Everybody else builds an app that does not report crashes.
googleServices {
    missingGoogleServicesStrategy = MissingGoogleServicesStrategy.IGNORE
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
    implementation(libs.crashlytics)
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

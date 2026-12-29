import org.jetbrains.kotlin.gradle.swiftexport.ExperimentalSwiftExportDsl

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.ktlint)
}

// What Swift sees of the common code (ADR-040). Swift export takes every public class of a module and of its `api` dependencies, and it cannot
// read Room and Ktor. So :client is not exported: only what the classes here show.
kotlin {
    iosArm64()
    iosSimulatorArm64()

    export {
        @OptIn(ExperimentalSwiftExportDsl::class)
        swift {
            moduleName = "Phone"
            rootPackage = "com.jobhunter2.ios"
            xcodeIntegration {
                configure(project(":client")) {
                    moduleName = "Client"
                    rootPackage = "com.jobhunter2.app"
                }
                configure(project(":shared")) {
                    moduleName = "Contract"
                    rootPackage = "com.jobhunter2"
                }
            }
        }
    }

    sourceSets {
        iosMain.dependencies {
            implementation(project(":client"))
            implementation(libs.ktor.client.darwin)
            implementation(libs.sqlite.bundled)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

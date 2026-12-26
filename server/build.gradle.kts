plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktlint)
    application
}

application {
    mainClass.set("com.jobhunter2.server.MainKt")
    // Netty loads its native transport.
    applicationDefaultJvmArgs = listOf("--enable-native-access=ALL-UNNAMED")
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":extraction"))
    implementation(project(":pages"))
    implementation(project(":rules"))
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.call.id)
    implementation(libs.ktor.server.body.limit)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    runtimeOnly(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.logback.classic)
    // Checks the tokens of Google (ADR-031).
    implementation(libs.nimbus.jwt)
    // The invented vacancies and the recorded answers of the model (ADR-030).
    testImplementation(project(":evals"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.testcontainers.postgresql)
}

// `./gradlew :server:run` works with the database from compose.yaml. The server itself has no such defaults.
tasks.run.configure {
    val defaults =
        mapOf(
            "DATABASE_URL" to provider { "jdbc:postgresql://127.0.0.1:5432/jobhunter2" },
            "DATABASE_USER" to provider { "jobhunter2" },
            "DATABASE_PASSWORD" to provider { "local-only" },
            // Nobody can sign in with these two. `./gradlew :server:run --args=session` makes a session for this computer.
            "GOOGLE_CLIENT_ID" to provider { "local-only.apps.googleusercontent.com" },
            "INVITED_EMAILS" to provider { "nobody@example.com" },
        )
    // Only at the start of the task: `environment` called earlier puts all variables of this run, keys included,
    // into the configuration cache, and every later run gets them.
    doFirst {
        val task = this as JavaExec
        defaults
            .filterKeys { task.environment[it] == null }
            .forEach { (name, value) -> task.environment(name, value.get()) }
    }
}

tasks.test {
    val compose = rootProject.layout.projectDirectory.file("compose.yaml")
    inputs.file(compose)
    systemProperty("compose.file", compose.asFile.path)

    // Not the whole folder: `private` lies there too.
    val evals = rootProject.layout.projectDirectory.dir("evals")
    listOf("synthetic", "cv-match", "recorded").forEach { inputs.dir(evals.dir(it)) }
    systemProperty("evals.folder", evals.asFile.path)
}

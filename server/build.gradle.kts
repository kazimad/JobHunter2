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
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    runtimeOnly(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.logback.classic)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.testcontainers.postgresql)
}

// `./gradlew :server:run` works with the database from compose.yaml. The server itself has no such defaults.
tasks.run.configure {
    // The real criteria are private and only on the owner's computer, the synthetic ones are in git.
    val evals = rootProject.layout.projectDirectory.dir("evals")
    val criteria =
        providers
            .fileContents(evals.file("private/criteria.json"))
            .asText
            .orElse(providers.fileContents(evals.file("synthetic/criteria.json")).asText)
    val defaults =
        mapOf(
            "DATABASE_URL" to provider { "jdbc:postgresql://127.0.0.1:5432/jobhunter2" },
            "DATABASE_USER" to provider { "jobhunter2" },
            "DATABASE_PASSWORD" to provider { "local-only" },
            "CRITERIA" to criteria,
            // Everybody can read it in git, so it is good only while other computers cannot connect.
            "ACCESS_TOKEN" to provider { "local-only-token-for-this-computer" },
        )
    // Only at the start of the task: `environment` called earlier puts all variables of this run, keys included,
    // into the configuration cache, and every later run gets them.
    doFirst {
        val task = this as JavaExec
        val host =
            task.environment["HOST"]
                ?.toString()
                .orEmpty()
                .trim()
        val isLocal = host.isEmpty() || host == "127.0.0.1"
        defaults
            .filterKeys { task.environment[it] == null && (isLocal || it != "ACCESS_TOKEN") }
            .forEach { (name, value) -> task.environment(name, value.get()) }
    }
}

tasks.test {
    val compose = rootProject.layout.projectDirectory.file("compose.yaml")
    inputs.file(compose)
    systemProperty("compose.file", compose.asFile.path)
}

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.ktlint)
    application
}

application {
    mainClass.set("com.jobhunter2.evals.CheckRulesKt")
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":rules"))
    implementation(project(":extraction"))
    implementation(project(":pages"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.register<JavaExec>("measure") {
    group = "application"
    description = "Measures the quality of LLMs. Claude models cost money. Example: --args=\"haiku\""
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.MeasureKt")
}

tasks.register<JavaExec>("links") {
    group = "application"
    description = "Loads the pages of the labelled vacancies and measures the quality on them. Example: --args=\"load\""
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.MeasureLinksKt")
}

tasks.register<JavaExec>("matches") {
    group = "application"
    description = "Measures the comparison with a CV. Claude models cost money. Example: --args=\"sonnet invented\""
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.MeasureMatchesKt")
}

tasks.register<JavaExec>("record") {
    group = "application"
    description = "Records the answers of the server's model about the invented texts for CI. New answers cost money."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.RecordKt")
}

tasks.register<JavaExec>("metrics") {
    group = "application"
    description = "Builds the page of the report from the numbers of the server. deploy/metrics.sh calls it. Free."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.BuildMetricsKt")
}

tasks.test {
    val fields = layout.projectDirectory.file("fields.json")
    inputs.file(fields)
    systemProperty("evals.fields", fields.asFile.path)

    val synthetic = layout.projectDirectory.dir("synthetic")
    inputs.dir(synthetic)
    systemProperty("evals.synthetic", synthetic.asFile.path)

    val matches = layout.projectDirectory.dir("cv-match")
    inputs.dir(matches)
    systemProperty("evals.matches", matches.asFile.path)

    val recorded = layout.projectDirectory.dir("recorded")
    inputs.dir(recorded)
    systemProperty("evals.folder", layout.projectDirectory.asFile.path)
}

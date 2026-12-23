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
    implementation(project(":extraction"))
    testImplementation(libs.kotlin.test)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.register<JavaExec>("measure") {
    group = "application"
    description = "Measures the quality of LLMs. Claude models cost money. Example: --args=\"haiku\""
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.jobhunter2.evals.MeasureKt")
}

tasks.test {
    val fields = layout.projectDirectory.file("fields.json")
    inputs.file(fields)
    systemProperty("evals.fields", fields.asFile.path)

    val synthetic = layout.projectDirectory.dir("synthetic")
    inputs.dir(synthetic)
    systemProperty("evals.synthetic", synthetic.asFile.path)
}

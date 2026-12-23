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
    testImplementation(libs.kotlin.test)
}

tasks.test {
    val fields = layout.projectDirectory.file("fields.json")
    inputs.file(fields)
    systemProperty("evals.fields", fields.asFile.path)
}

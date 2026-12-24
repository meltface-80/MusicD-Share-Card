/*
 * Plugin versions are in settings.gradle.kts, so that a build without the
 * Android module never asks for the Android plugin.
 */

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

val detektTool = configurations.create("detektTool")

dependencies {
    // The build of it that carries everything it needs in one file.
    detektTool("io.gitlab.arturbosch.detekt:detekt-cli:1.23.8:all") { isTransitive = false }
}

/** Reads all the Kotlin, the Android half included, against tools/lint/detekt.yml. */
tasks.register<JavaExec>("detekt") {
    description = "Checks the Kotlin style and complexity rules."
    classpath = detektTool
    mainClass.set("io.gitlab.arturbosch.detekt.cli.Main")
    val sources = listOf("core/src", "app/src")
    inputs.files(sources.map { fileTree(it) { include("**/*.kt") } }, "tools/lint/detekt.yml")
    args(
        "--input", sources.joinToString(","),
        "--config", "tools/lint/detekt.yml",
        "--build-upon-default-config"
    )
}

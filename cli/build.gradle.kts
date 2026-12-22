import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.shadow)
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":adapters:play"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.clikt)

    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotest.assertions)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

application {
    mainClass.set("io.github.savvasg28.rampguard.cli.MainKt")
    applicationName = "rampguard"
}

tasks.shadowJar {
    archiveBaseName.set("rampguard")
    archiveClassifier.set("all")
    archiveVersion.set("")
    // Shadow drops duplicate files before merging unless told to keep them.
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
}

/** Merging the libraries into one jar can lose service registrations, which only shows up when the jar runs. */
val checkFatJarServices =
    tasks.register("checkFatJarServices") {
        group = "verification"
        description = "Fails the build if the fat jar lacks a service provider that one of its libraries registers."
        val fatJar = tasks.shadowJar.flatMap { it.archiveFile }
        val libraries: FileCollection = configurations.runtimeClasspath.get()
        inputs.file(fatJar)
        inputs.files(libraries)
        doLast {
            fun providers(jar: File): Set<String> =
                ZipFile(jar).use { zip ->
                    zip
                        .entries()
                        .asSequence()
                        .filter { it.name.startsWith("META-INF/services/") && !it.isDirectory }
                        .flatMap { entry ->
                            zip.getInputStream(entry).bufferedReader().readLines().map { line ->
                                entry.name.removePrefix("META-INF/services/") to line.substringBefore('#').trim()
                            }
                        }.filter { (_, provider) -> provider.isNotEmpty() }
                        .map { (service, provider) -> "$service -> $provider" }
                        .toSet()
                }
            val expected =
                libraries.files
                    .filter { it.extension == "jar" }
                    .flatMap { providers(it) }
                    .toSet()
            check(expected.isNotEmpty()) { "Found no service providers in the libraries; this check is not working." }
            val missing = expected - providers(fatJar.get().asFile)
            check(missing.isEmpty()) {
                "The fat jar lost service providers:\n" + missing.sorted().joinToString("\n") { "  - $it" }
            }
        }
    }

tasks.named("check") { dependsOn(checkFatJarServices) }

tasks.named<JavaExec>("run") {
    workingDir = rootDir
}

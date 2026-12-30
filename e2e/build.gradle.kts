plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktlint)
}
kotlin {
    jvmToolchain(21)
}
ktlint {
    version.set(libs.versions.ktlintTool.get())
}
dependencies {
    implementation(libs.e2e.playwright)
    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.core)
    implementation(platform(libs.e2e.junit5.bom))
    implementation(libs.e2e.junit5.jupiter)
    testRuntimeOnly(libs.e2e.junit5.platform.launcher)
}
tasks.test {
    description = "Runs the multi-device scenarios against real emulators, a browser and an Audiobookshelf server."
    useJUnitPlatform {
        project.findProperty("e2e.tags")?.let { includeTags(*it.toString().split(',').toTypedArray()) }
    }
    // -Pe2e.x=y reaches the scenarios as the system property e2e.x
    project.properties
        .filterKeys { it.startsWith("e2e.") }
        .forEach { (key, value) -> systemProperty(key, value.toString()) }
    systemProperty("e2e.repoRoot", rootDir.parentFile.absolutePath)
    // the browser container runs the Playwright server of the client's own version
    systemProperty("e2e.playwrightVersion", libs.versions.playwright.get())
    environment("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")
    // devices and servers change between runs: a run is never up to date
    outputs.upToDateWhen { false }
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

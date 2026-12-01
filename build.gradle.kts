import org.jlleitschuh.gradle.ktlint.KtlintExtension
import org.jlleitschuh.gradle.ktlint.reporter.ReporterType
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.ktlint) apply false
}
val ktlintToolVersion = libs.versions.ktlintTool.get()
allprojects {
    apply(plugin = "org.jlleitschuh.gradle.ktlint")
    configure<KtlintExtension> {
        version.set(ktlintToolVersion)
        ignoreFailures.set(false)
        reporters {
            reporter(ReporterType.PLAIN)
            reporter(ReporterType.SARIF)
        }
        filter {
            exclude { it.file.invariantSeparatorsPath.contains("/build/") }
        }
    }
}

// Robolectric's Android jar comes through Gradle, cached and retried, and the tests run offline against it:
// left to itself, each test JVM downloads it uncached, and Maven Central rate-limits CI runners (HTTP 429).
val robolectricAndroidAll: Configuration by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
dependencies {
    robolectricAndroidAll(libs.robolectric.android.all)
}
val robolectricJars =
    tasks.register<Sync>("robolectricJars") {
        description = "Copies the Android framework jars Robolectric runs the unit tests on."
        from(robolectricAndroidAll)
        into(layout.buildDirectory.dir("robolectric-jars"))
    }
val robolectricJarsDir =
    layout.buildDirectory
        .dir("robolectric-jars")
        .get()
        .asFile.absolutePath
subprojects {
    tasks.withType<Test>().configureEach {
        // by path, not the task itself, which the configuration cache can't store
        dependsOn(":robolectricJars")
        inputs
            .files(robolectricJarsDir)
            .withPropertyName("robolectricJars")
            .withPathSensitivity(PathSensitivity.NAME_ONLY)
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", robolectricJarsDir)
    }
}

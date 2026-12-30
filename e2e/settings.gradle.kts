pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
// A build of its own, outside the app's: CI, coverage and the app build never run it. Run it with
// ./gradlew -p e2e test (see MultiDeviceConfig for the -Pe2e.* settings).
rootProject.name = "abstrak-e2e"

import java.io.FileInputStream
import java.util.Properties
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
kotlin {
    jvmToolchain(21)
}
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties =
    Properties().apply {
        if (keystorePropertiesFile.exists()) {
            load(FileInputStream(keystorePropertiesFile))
        }
    }
val hasReleaseSigning = keystorePropertiesFile.exists()
android {
    namespace = "org.evoionosp.abstrak"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()
    defaultConfig {
        applicationId = "org.evoionosp.abstrak"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        // One more with every commit, so a build of a later commit updates an earlier one, here or
        // in CI (whose jobs that build APKs check out the full history); without git history it
        // falls back to the catalog's. A shallow clone counts only what it fetched: see below.
        versionCode = commitCount() ?: libs.versions.versionCode
            .get()
            .toInt()
        versionName = libs.versions.versionName.get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig =
                if (hasReleaseSigning) {
                    signingConfigs.getByName("release")
                } else {
                    signingConfigs.getByName("debug")
                }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }
    }
    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
        checkDependencies = true
        sarifReport = true
        htmlReport = true
        textReport = false
    }
    packaging {
        resources {
            excludes +=
                setOf(
                    "/META-INF/{AL2.0,LGPL2.1}",
                    "/META-INF/DEPENDENCIES",
                    "/META-INF/LICENSE*",
                    "/META-INF/NOTICE*",
                    "/META-INF/*.kotlin_module",
                )
        }
    }
}
dependencies {
    implementation(project(":presentation"))
    implementation(project(":data"))
    implementation(project(":domain"))
    implementation(project(":playback"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.hilt.android)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource)
    testImplementation(libs.bundles.unitTest)
    testImplementation(libs.bundles.androidUnitTest)
    testImplementation(testFixtures(project(":domain")))
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// A shallow clone (a CI checkout's default) counts only the commits it fetched, so an APK built from
// one carries a versionCode far below the real count, 1 for a depth-1 checkout, and won't install
// over a newer build. Say so when one is being built.
if (isShallowClone() && gradle.startParameter.taskNames.any(::buildsAnApk)) {
    logger.warn(
        "w: This is a shallow clone, so the APK's versionCode (${commitCount()}) counts only the commits " +
            "fetched, not the branch's. Run `git fetch --unshallow` first for an APK that updates others.",
    )
}

fun buildsAnApk(taskName: String): Boolean =
    taskName.substringAfterLast(':').let { name ->
        listOf("assemble", "bundle", "install", "package").any { name.startsWith(it) } || name == "build"
    }

fun isShallowClone(): Boolean =
    runCatching {
        providers
            .exec {
                commandLine("git", "rev-parse", "--is-shallow-repository")
                isIgnoreExitValue = true
            }.standardOutput.asText
            .get()
            .trim() == "true"
    }.getOrDefault(false)

fun commitCount(): Int? =
    runCatching {
        providers
            .exec {
                commandLine("git", "rev-list", "--count", "HEAD")
                isIgnoreExitValue = true
            }.standardOutput.asText
            .get()
            .trim()
            .toInt()
    }.getOrNull()

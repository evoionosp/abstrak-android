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

// The version is X.Y.Z (versionName) with versionCode = X * 10000 + Y * 100 + Z, Y and Z from 0 to 99:
// 1.0.15 is 10015, 1.1.15 is 10115. Both are literals in gradle/libs.versions.toml, where F-Droid's
// update check reads them, and the build fails when they disagree.
val appVersionName = libs.versions.versionName.get()
val appVersionCode =
    libs.versions.versionCode
        .get()
        .toInt()
check(appVersionCode == versionCodeFor(appVersionName)) {
    "gradle/libs.versions.toml: versionCode $appVersionCode doesn't match versionName $appVersionName; " +
        "it should be ${versionCodeFor(appVersionName)} (major * 10000 + minor * 100 + patch)"
}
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
        versionCode = appVersionCode
        // the flavor and the build type each add theirs: 1.0.15-play-release, 1.0.15-foss-debug
        versionName = appVersionName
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
    flavorDimensions += "distribution"
    productFlavors {
        // Google Play: the place for Play-only parts, such as the Android Auto declaration
        create("play") {
            dimension = "distribution"
            versionNameSuffix = "-play"
        }
        // F-Droid and other open-source channels: free software only
        create("foss") {
            dimension = "distribution"
            versionNameSuffix = "-foss"
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            isMinifyEnabled = false
        }
        release {
            versionNameSuffix = "-release"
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

/** The versionCode for an X.Y.Z [versionName]: X * 10000 + Y * 100 + Z, with Y and Z from 0 to 99. */
fun versionCodeFor(versionName: String): Int {
    val parts = Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(versionName)?.destructured
    checkNotNull(parts) { "versionName $versionName isn't X.Y.Z" }
    val (major, minor, patch) = parts.toList().map(String::toInt)
    check(minor in 0..99 && patch in 0..99) { "versionName $versionName: minor and patch go from 0 to 99" }
    return major * 10000 + minor * 100 + patch
}

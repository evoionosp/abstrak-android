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

// foss is the F-Droid build and stays free software. verifyFossDependencies, which CI runs, fails
// when its release runtime classpath holds a library from one of these groups (or a group below
// one) or one of these modules: well-known proprietary SDKs, most of them on F-Droid's non-free list.
val verifyFossDependencies =
    tasks.register<VerifyFossDependenciesTask>("verifyFossDependencies") {
        group = "verification"
        description = "Fails when a proprietary library is on the foss release runtime classpath."
        proprietaryGroups.set(
            listOf(
                "com.google.android.gms", // Google Play services
                "com.google.firebase", // Firebase, Crashlytics included
                "com.google.android.play", // Play Core, In-App Review and Updates, Integrity, Play delivery
                "com.android.billingclient", // Play Billing
                "com.android.installreferrer", // Play Install Referrer
                "com.google.android.ump", // Google's User Messaging Platform
                "com.google.android.libraries", // Places, Maps and Google's other Android SDKs
                "com.google.android.wearable", // Wear OS's platform library
                "com.google.mlkit", // ML Kit
                "com.google.ads", // Google's ads SDKs, IMA included
                "com.crashlytics.sdk.android", // Crashlytics before Firebase
                "io.fabric.sdk.android", // Fabric
                "com.huawei.hms", // Huawei Mobile Services
                "com.huawei.agconnect", // Huawei AppGallery Connect
                "com.amazon.device", // Amazon's device SDKs
            ),
        )
        proprietaryModules.set(
            listOf(
                "androidx.media3:media3-cast", // Cast, through Play services
                "androidx.media3:media3-datasource-cronet", // Cronet, through Play services
                "androidx.media3:media3-exoplayer-ima", // Google's IMA ads SDK
                "androidx.core:core-google-shortcuts", // Google shortcuts, through Play services
                "androidx.credentials:credentials-play-services-auth", // sign-in through Play services
                "androidx.navigation:navigation-dynamic-features", // Play Feature Delivery
                "androidx.work:work-gcm", // Google Cloud Messaging
            ),
        )
    }
androidComponents {
    onVariants(selector().withName("fossRelease")) { variant ->
        verifyFossDependencies.configure {
            rootComponent.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent)
        }
    }
}

/** The versionCode for an X.Y.Z [versionName]: X * 10000 + Y * 100 + Z, with Y and Z from 0 to 99. */
fun versionCodeFor(versionName: String): Int {
    val parts = Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(versionName)?.destructured
    checkNotNull(parts) { "versionName $versionName isn't X.Y.Z" }
    val (major, minor, patch) = parts.toList().map(String::toInt)
    check(minor in 0..99 && patch in 0..99) { "versionName $versionName: minor and patch go from 0 to 99" }
    return major * 10000 + minor * 100 + patch
}

/**
 * Fails when a proprietary library is on the foss release runtime classpath: one whose group is in
 * [proprietaryGroups] or below one of them, or whose `group:name` is in [proprietaryModules]. The
 * failure names each one and the dependencies that bring it in. A dependency that doesn't resolve
 * fails it too, since it can't be checked.
 */
abstract class VerifyFossDependenciesTask : DefaultTask() {
    @get:Input
    abstract val rootComponent: Property<ResolvedComponentResult>

    @get:Input
    abstract val proprietaryGroups: ListProperty<String>

    @get:Input
    abstract val proprietaryModules: ListProperty<String>

    @TaskAction
    fun verify() {
        val groups = proprietaryGroups.get()
        val modules = proprietaryModules.get().toSet()
        val offenders = mutableListOf<String>()
        val unresolved = mutableListOf<String>()
        // breadth first, so each library is reported with the shortest path that brings it in
        val visited = mutableSetOf<ComponentIdentifier>()
        val queue = ArrayDeque(listOf(rootComponent.get() to emptyList<String>()))
        while (queue.isNotEmpty()) {
            val (component, path) = queue.removeFirst()
            for (dependency in component.dependencies) {
                if (dependency is UnresolvedDependencyResult) {
                    unresolved += "${dependency.requested.displayName}: ${dependency.failure.message}"
                    continue
                }
                val selected = (dependency as ResolvedDependencyResult).selected
                if (!visited.add(selected.id)) continue
                val id = selected.id
                if (id is ModuleComponentIdentifier && isProprietary(id, groups, modules)) {
                    val through = if (path.isEmpty()) "" else " (through ${path.joinToString(" > ")})"
                    offenders += "${id.displayName}$through"
                }
                queue.addLast(selected to path + id.displayName)
            }
        }
        if (unresolved.isNotEmpty()) {
            throw GradleException(
                "Can't check the foss release runtime classpath; these dependencies don't resolve:\n" +
                    unresolved.joinToString("\n") { "  $it" },
            )
        }
        if (offenders.isNotEmpty()) {
            throw GradleException(
                "The foss release runtime classpath holds proprietary libraries:\n" +
                    offenders.sorted().joinToString("\n") { "  $it" } +
                    "\nA proprietary library goes in the play flavor only, through playImplementation " +
                    "(AGENTS.md, \"Build flavors\").",
            )
        }
        logger.lifecycle("No proprietary library on the foss release runtime classpath (${visited.size} components).")
    }

    private fun isProprietary(
        id: ModuleComponentIdentifier,
        groups: List<String>,
        modules: Set<String>,
    ): Boolean = groups.any { id.group == it || id.group.startsWith("$it.") } || "${id.group}:${id.module}" in modules
}

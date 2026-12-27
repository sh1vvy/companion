plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.chaquo.python")
    id("app.cash.paparazzi")
}

val wakewordDir = rootProject.layout.projectDirectory.dir("build/wakeword")
val checkWakewordRunner = tasks.register("checkWakewordRunner") {
    val runner = wakewordDir.file("arm64-v8a/libmuse_wakeword.so").asFile
    doLast {
        if (!runner.isFile || runner.length() == 0L) {
            throw GradleException(
                "Hey Muse runner is missing or empty at $runner. " +
                    "Run tools/build-wakeword.sh from the repository root, then retry the build."
            )
        }
    }
}

// Check before writing an APK, while keeping unit tests and lint independent of the NDK.
tasks.matching { it.name == "packageDebug" || it.name == "packageRelease" }.configureEach {
    dependsOn(checkWakewordRunner)
}

android {
    namespace = "com.sh1vvy.companion"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.sh1vvy.companion"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    // The SDK checks for a real file before loading the runner through ctypes.
    sourceSets.getByName("main").jniLibs.srcDir(wakewordDir)
    sourceSets.getByName("main").assets.srcDir("../build/wakeword-assets")
    packaging.jniLibs.useLegacyPackaging = true
    // Already stripped by the matching NDK in tools/build-wakeword.sh.
    packaging.jniLibs.keepDebugSymbols += "**/libmuse_wakeword.so"
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions {
        unitTests.all {
            // Logic tests and screen pictures run side by side.
            it.maxParallelForks = 2
            // Paparazzi's HTML report needs a class that Gradle 8.13 doesn't have, and fails the task
            // after the tests pass. Results are still written as XML.
            it.reports.html.required.set(false)
        }
    }
}

// Meta's gadget SDK is Python. Building needs Python 3.11, from the PATH or COMPANION_PYTHON.
chaquopy {
    defaultConfig {
        version = "3.11"
        providers.environmentVariable("COMPANION_PYTHON").orElse(providers.gradleProperty("companionPython")).orNull
            ?.let { buildPython(it) }
        pip {
            install("cryptography==42.0.8")
            install("websockets==17.2")
        }
    }
    sourceSets.getByName("main") { srcDir("../vendor/muse-gadget-sdk/src") }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("com.google.code.gson:gson:2.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    // Keep Paparazzi’s transitive coroutines aligned with the app runtime.
    testImplementation(enforcedPlatform("org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.8.1"))
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}

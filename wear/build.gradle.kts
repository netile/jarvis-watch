plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "se.jarvis.wear"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Must match the phone app's applicationId so the Data Layer connects them.
        applicationId = "se.jarvis.assistant"
        // Wear OS 5 and newer. The original Galaxy Watch Ultra runs Wear OS 6 today.
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

    // The wake word models are loaded straight from the APK.
    androidResources { noCompress += "tflite" }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Screenshot tests write PNGs to <module>/screenshots/ when run with -Proborazzi.record=true.
            all { test ->
                test.systemProperty("roborazzi.test.record", (project.findProperty("roborazzi.record") ?: "false").toString())
                test.systemProperty("roborazzi.output.dir", project.file("screenshots").absolutePath)
                test.systemProperty("frames", (project.findProperty("frames") ?: "false").toString())
            }
        }
    }

    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.litert)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.wear.compose.material3)
    implementation(libs.wear.compose.foundation)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

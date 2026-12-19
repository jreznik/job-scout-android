import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val releaseSigningProps = Properties().apply {
    val propsPath = (project.findProperty("signingPropertiesFile") as String?)
        ?: System.getenv("JOBSCOUT_SIGNING_PROPERTIES")
    if (!propsPath.isNullOrBlank()) {
        val f = file(propsPath)
        if (f.isFile) {
            f.inputStream().use { load(it) }
        }
    }
}

val releaseStorePath = System.getenv("JOBSCOUT_KEYSTORE_PATH")
    ?: releaseSigningProps.getProperty("storeFile")
val releaseStorePassword = System.getenv("JOBSCOUT_KEYSTORE_PASSWORD")
    ?: releaseSigningProps.getProperty("storePassword")
val releaseKeyAlias = System.getenv("JOBSCOUT_KEY_ALIAS")
    ?: releaseSigningProps.getProperty("keyAlias")
val releaseKeyPassword = System.getenv("JOBSCOUT_KEY_PASSWORD")
    ?: releaseSigningProps.getProperty("keyPassword")
val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    file(releaseStorePath).isFile &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "cz.jobscout.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "cz.jobscout.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "0.8.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            pickFirsts += "**/liblitertlm_jni.so"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")

    // Room (SQLite)
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Networking & HTML parsing
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.1")

    // Embedded HTTP server for Windows viewing over local Wi-Fi
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // On-device AI inference: LiteRT-LM (Apache-2.0) for Gemma 4 & ML Kit GenAI Prompt for AICore
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0") {
        // Keep app's lifecycle 2.8.4 (compatible with compileSdk 34 / AGP 8.5.2)
        exclude(group = "androidx.lifecycle")
    }
    implementation("com.google.mlkit:genai-prompt:1.0.0")

    // Unit tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")

    // Headless Compose screenshot rendering (Robolectric native graphics) — test-only
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

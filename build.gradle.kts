buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Newer D8/R8 to dex Java 25 (major version 69) bytecode in litertlm-android 0.21.0
        classpath("com.android.tools:r8:9.0.32")
    }
}

plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}

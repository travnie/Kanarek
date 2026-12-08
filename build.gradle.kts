// Top-level build file. Plugin versions come from gradle/libs.versions.toml.
buildscript {
    dependencies {
        constraints {
            // Plugin classpath (AGP/Kotlin) pulls Guava transitively; raise it past CVE fix 33.7.2.
            classpath("com.google.guava:guava:33.7.2-jre")
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.roborazzi) apply false
}

// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        // AGP 9's built-in Kotlin uses the Kotlin Gradle plugin on this classpath, so this sets the project's Kotlin.
        classpath(libs.kotlin.gradle.plugin)
        // Firebase reads app/google-services.json through this plugin; the app applies it only when that file exists.
        classpath(libs.google.services.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

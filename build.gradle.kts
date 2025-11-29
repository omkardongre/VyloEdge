// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        // ObjectBox Gradle plugin for vector database
        classpath("io.objectbox:objectbox-gradle-plugin:4.0.3")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
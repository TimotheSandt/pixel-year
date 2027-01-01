buildscript {
    dependencies {
        // AGP 9 compile Kotlin lui-même : cette ligne fixe la version de Kotlin qu'il utilise.
        classpath(libs.kotlin.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

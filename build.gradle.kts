buildscript {
    dependencies {
        // AGP 9 compiles Kotlin itself; this picks the version, which the Compose plugin must match.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.0")
    }
}

plugins {
    id("com.android.application") version "9.3.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}

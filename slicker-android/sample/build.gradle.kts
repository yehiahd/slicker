plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.slicker.sample"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.slicker.sample"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    debugImplementation(project(":slicker"))
    releaseImplementation(project(":slicker-noop"))
    // Compose screen for trying the Layout Inspector.
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3-android:1.4.0")
    debugImplementation("androidx.compose.ui:ui-tooling-data-android:1.10.0")
    // Sample data for the Storage plugin.
    implementation("androidx.datastore:datastore-preferences-android:1.1.7")
}

// Experiment: Compose live literals, so Slicker can edit literals from the desktop.
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (name.contains("Debug")) {
        compilerOptions.freeCompilerArgs.addAll(
            "-P", "plugin:androidx.compose.compiler.plugins.kotlin:liveLiterals=true",
        )
    }
}

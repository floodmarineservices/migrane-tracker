plugins {
    id("com.android.application")
    kotlin("android")
    kotlin("plugin.compose")
}

android {
    namespace = "com.barryflood.migranetracker"
    compileSdk = 36
    defaultConfig {
        // Provisional ID. Confirm ownership and availability before the first Play upload.
        applicationId = "com.barryflood.migranetracker"
        minSdk = 29 // Android 10
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "API_BASE", "\"https://api.barryflood.com/v1/\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

kotlin { jvmToolchain(17); compilerOptions { optIn.add("kotlin.time.ExperimentalTime") } }

dependencies {
    implementation("com.barryflood.migranetracker:migrane-core:0.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
}

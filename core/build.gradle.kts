import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    kotlin("multiplatform") version "2.4.21"
    kotlin("plugin.serialization") version "2.4.21"
}

group = "com.barryflood.migranetracker"
version = "0.1.0"

kotlin {
    jvmToolchain(21)
    jvm()
    // iOS targets build the XCFramework for apps/apple; they need macOS + Xcode.
    val hostIsMac = System.getProperty("os.name").startsWith("Mac")
    if (hostIsMac) {
        val xcf = XCFramework("MigraneCore")
        listOf(iosArm64(), iosSimulatorArm64(), watchosArm64(), watchosSimulatorArm64()).forEach {
            it.binaries.framework { baseName = "MigraneCore"; isStatic = true; xcf.add(this) }
        }
    }
    compilerOptions { optIn.add("kotlin.time.ExperimentalTime") }
    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.7.1")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Versions picked 2026-12-14 without access to Google Maven from the build container.
// Bump to the latest stable AGP / Compose BOM on the first local build.
plugins {
    id("com.android.application") version "8.13.0" apply false
    kotlin("android") version "2.4.21" apply false
    kotlin("plugin.compose") version "2.4.21" apply false
}

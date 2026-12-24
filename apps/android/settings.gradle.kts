pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "MigraneTracker"
include(":app")
// The shared engine, built from source.
includeBuild("../../core")

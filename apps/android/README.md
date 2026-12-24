# Android phone (and Wear OS, next)

Jetpack Compose app that uses the shared engine in `../../core` directly (composite build).

**Status: written but not yet compiled.** The build container cannot reach Google's Maven or the
Android SDK. Open this folder in Android Studio (or run `gradle :app:assembleDebug` with the SDK
installed), bump the AGP/Compose versions in `build.gradle.kts` if prompted, and fix anything the first
build reports.

What it does today: Today screen with Log symptoms (favourites, one tap each), I have a headache,
Migraine now (with the link prompt), End and Undo; a Diary timeline; and the month summary computed
by the shared engine. State is in memory only.

Next (milestone 02): encrypted local store with outbox, sign-in screens, sync client, medicines,
check-in, PDF/CSV export through the share sheet, and the Wear OS module.

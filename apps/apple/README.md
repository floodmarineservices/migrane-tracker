# iPhone and Apple Watch

SwiftUI app that calls the shared Kotlin engine (`../../core`) through the `MigraneCore` XCFramework
and its Swift-friendly `PhoneFacade`.

**Status: written but not yet compiled.** It needs macOS with Xcode 16+ and XcodeGen:

```sh
brew install xcodegen
cd core && gradle assembleMigraneCoreReleaseXCFramework   # builds the engine for iOS/watchOS
cd ../apps/apple && xcodegen && open MigraneTracker.xcodeproj
```

What it does today: Today screen with Log symptoms, I have a headache, Migraine now (with link prompt,
running timer), End and Undo; a Diary timeline; and the month summary from the shared engine. State is
in memory only.

Next (milestone 02): encrypted store with outbox, Sign in with Apple / Google / Facebook / email,
sync client, medicines, check-in, PDF/CSV export, and the watchOS target.

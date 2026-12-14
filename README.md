# Migrane Tracker

A symptom-first migraine and headache diary for iPhone, Android, Apple Watch and Wear OS.

Record the first sign, even with no pain. When an attack begins, one tap saves its start. Reports show
what happened beforehand, how often the same signs passed without an attack, and what is still unknown.

> Synthetic data only. Never load `fixtures/` into a production build.

## Layout

| Path | What it is |
| --- | --- |
| `core/` | Kotlin Multiplatform engine shared by both phone apps: diary timeline rules, report snapshot, plain-language summary, CSV export, access rules. JVM tests run on Linux; iOS/watchOS frameworks build on macOS. |
| `services/api/` | Laravel 13 API: email sign-in, provider token exchange, device sessions, offline-first sync, access and subscriptions, on-phone administration, account deletion. |
| `apps/apple/` | SwiftUI iPhone and watchOS apps (consume `core` as an XCFramework). |
| `apps/android/` | Jetpack Compose phone and Wear OS apps (consume `core` directly). |
| `contracts/` | OpenAPI 3.1, CSV dictionary. |
| `fixtures/` | The fictional November 2026 test month with known answers. |
| `docs/` | Decision log, milestone status, sign-in configuration guide. |

## Running the checks

```sh
# Shared engine: report, CSV and access rules against the test month
cd core && ./gradlew jvmTest

# API
cd services/api && composer install && cp .env.example .env && php artisan key:generate && php artisan test
```

See `docs/STATUS.md` for what is built, verified and still outstanding.

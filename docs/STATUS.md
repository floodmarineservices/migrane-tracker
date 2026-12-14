# Status

Updated 2026-12-14. Milestone 01 (set up) and the deterministic core of milestones 02, 03 and 05.

## Verified here (Linux container)

| Area | Evidence |
| --- | --- |
| Shared engine | `cd core && ./gradlew jvmTest`: 21 tests pass. |
| Test month (section 20) | Every value in `fixtures/…/expected` is computed from the records and matches: 4 attacks, 5 migraine days, 16 h 15 min total, median 3 h 45 min, 7 head-pain days, 6 acute doses on 5 days, 23 preventive days with 1 skipped, follow-ups 3/1/0/2, neck stiffness 3 of 6 vs 1 of 14 (42.9 pp), lead time 155 min, pressure −5.5 hPa and not usable at 08:00. |
| Report wording | The brief's sentences are produced exactly by the rules-based summary. |
| CSV contract | Header matches; all 9 contract rows appear verbatim (with the fixture's aliases); BOM, CRLF, 20 columns, quoting and formula neutralising tested. |
| Access rules | All 13 fixture cases pass in Kotlin and again in PHP, including the last free second and exact expiry. |
| Timeline rules | First acceptance test, relabel without double count, two attacks on one date, delete keeps linked entries, undo, reopen, 23/25-hour days, empty month, clear-day conflict. |
| API | `cd services/api && php artisan test`: 18 tests pass. Email registration and one-use links, Argon2id, refresh rotation with reuse detection, provider identity by subject, sync duplicate/conflict/no-revive/isolation/encryption at rest, two-phone convergence, free window and pre-expiry offline saves, admin roles, step-up MFA, idempotent grants, final-owner protection, append-only audit, account deletion. |

## Written, not yet compiled

| Area | Needs |
| --- | --- |
| Android phone app (`apps/android`) | Android SDK and Google Maven, which this container cannot reach. Build in Android Studio. |
| iPhone app (`apps/apple`) | macOS + Xcode + XcodeGen. |

## Not started

- Encrypted on-device stores, sync clients and sign-in screens on both phones.
- Live Apple, Google and Facebook token verification (needs client IDs and keys). The API answers 503 `provider_not_configured` until then.
- StoreKit 2 and Play Billing verification and store notifications (needs App Store Connect and Play Console access). The API answers 503 until then.
- Medicines, check-in, PDF export, weather worker (MET Norway), watch apps, health imports.
- Staging deployment on api.barryflood.com, privacy and clinical review, store listings and submissions.

## Owner actions outstanding

- Confirm D03 (one shared Kotlin engine for both phones) in `docs/DECISIONS.md`.
- Apple Developer and Google Play Console: confirm team, roles, agreements and that `com.barryflood.migranetracker` is free.
- Hosting preflight for api.barryflood.com (brief section 21).

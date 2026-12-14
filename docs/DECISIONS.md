# Decision log

Each entry: date, decision, reason, status. Owner decisions from the brief are recorded as given.

| # | Date | Decision | Reason | Status |
| - | ---- | -------- | ------ | ------ |
| D01 | 2026-12-14 | Display name is **Migrane Tracker** exactly; clinical text uses "migraine". | Owner decision. | Agreed |
| D02 | 2026-12-14 | Source control in private repo `floodmarineservices/migrane-tracker`. | The brief proposed owner `floodmarine`; the Claude GitHub App is installed on `floodmarineservices`, and the owner chose it. | Agreed |
| D03 | 2026-12-14 | Calculations live once, in a Kotlin Multiplatform `core` module, consumed natively by Android and by iOS/watchOS as an XCFramework. UI stays SwiftUI and Compose. | The brief requires identical fixtures and deterministic reports on both phones. One implementation removes drift between Swift and Kotlin copies. | Proposed (owner may veto; fallback is a Swift port tested against the same fixture) |
| D04 | 2026-12-14 | API on Laravel 13 (13.46). CI runs PHP 8.3; production target PHP 8.4. MySQL 8.4 in production, SQLite in tests. | Laravel 13 is the current supported release and needs PHP ≥ 8.3. | Proposed |
| D05 | 2026-12-14 | Access tokens: Sanctum personal tokens limited to 15 minutes. Refresh: our own per-device rotating tokens, SHA-256 hashed, family revoked on reuse. | Brief section 07. Sanctum alone has no rotation. | Proposed |
| D06 | 2026-12-14 | Offline access snapshot signed with Ed25519 (libsodium). Public key served at `/v1/access/public-key`. | Phones and watches can verify without a shared secret. | Proposed |
| D07 | 2026-12-14 | Synced diary payloads are stored encrypted with Laravel's encrypter (APP_KEY) for now. | Brief section 24 wants managed keys outside the DB; a KMS or separate key file is a deployment task. | Interim |
| D08 | 2026-12-14 | Admin step-up MFA uses TOTP (RFC 6238) set up from the phone, valid 10 minutes per session. | No web dashboard; works with any authenticator app. | Proposed |
| D09 | 2026-12-14 | Fixture month is November 2026 (GMT), so the zone is exercised by separate clock-change tests (25 Oct and 29 Mar). | Brief A06. | Done |
| D10 | 2026-12-14 | Forecasting is compiled out of public builds (`BuildFlags.PUBLIC_FORECAST_ENABLED = false`). | Brief sections 17 and 25. | Agreed |

# DUO — Android app for two

A private, Android-first shared space for two people. Built with Kotlin and Jetpack Compose.

**License:** [MIT](LICENSE)  
**Current version:** 0.7.0 release candidate — not approved for public release  
**Roadmap:** [ROADMAP.md](ROADMAP.md)  
**Release checklist:** [docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md)

## Included

- Five-section app shell: Home, Chat, Memories, Shared Life, and Closer.
- Encrypted local preferences backed by Android Keystore.
- Supabase email registration/login and one-time pair invitations with QR.
- Shared chat, memories, tasks, shopping, events, expenses, mood, wishes and answers.
- Private Supabase Storage for memory photos.
- Separate local-data and cloud ZIP export.
- In-app cloud-account deletion with partner-preserving anonymization.
- SQLCipher-encrypted Room outbox and WorkManager retries for supported JSON writes, completion RPCs, private photo uploads, and deletes of tasks/events/shopping/wishes.
- SQLCipher-encrypted cache for shared list reads, scoped by account and pair, with stale-cache fallback during network outages.
- Android CI that runs unit tests, builds an API 36 debug APK and uploads the artifact.

## Current limitations

This is a release candidate, not a finished production release. The user-confirmed Supabase test project has 15 migrations applied, including RLS policy/index hardening and private-schema RPC wrappers. Backend schema checks, rollback-only account-deletion tests, two-member/outsider RLS tests, and invite RPC wrapper tests passed. Supabase Advisor reports no security/performance warnings. The test project remains empty after rollback. The deletion Edge Function is deployed with JWT verification; full live Auth/Storage HTTP tests remain open.

Cloud export is implemented as a ZIP containing pair-scoped records and private memory photos, but needs staging tests with production-like data and missing media. Offline retry covers JSON/PostgREST writes, completion RPCs, private photo uploads, and deletes of tasks, events, shopping items and wishes. Shared list reads use an account/pair-scoped SQLCipher cache; cached data is not served for authorization errors or expired sessions. Concurrent edits currently use last successful server-write order; there is no field-level merge or conflict prompt, so a delayed offline update can overwrite a newer partner change. Reads refresh manually; realtime subscriptions and push notifications are not implemented.

The external deletion page and privacy policy are prepared but intentionally not published while legal contact, retention, age-group, Supabase and Auth redirect fields remain incomplete. The signed AAB has not been built. Physical two-device acceptance testing remains open.

## Build

Open the project in Android Studio (Ladybug or newer), sync Gradle, and run the `app` configuration.

The Android CI workflow runs unit tests and assembles a debug APK. This debug artifact is for testing; it is not a signed Play release.

## Backend security

The Android client uses only a Supabase publishable/anon key. Row Level Security is the data-access boundary. The account-deletion RPC and durable Storage-cleanup queue are restricted to `service_role`. Never embed a Supabase service-role key in the APK.

## Backend migrations

The repository includes `supabase/migrations/0001`–`0013` plus timestamped migrations `20261206160625` and `20261206160928` for schema, pair membership, one-time invitations, shared content, RLS, private media, grants, account deletion, RLS performance, and private SECURITY DEFINER implementations. See [SUPABASE_SETUP.md](SUPABASE_SETUP.md), [ARCHITECTURE.md](ARCHITECTURE.md), and the [account-deletion runbook](docs/ACCOUNT_DELETION_AND_RELEASE_RUNBOOK.md).

## Release signing

The `Android Release` workflow builds a signed APK and AAB when manually dispatched or when a `v*` tag is pushed. It requires these repository Actions secrets:

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_PASSWORD`
- `SUPABASE_URL`
- `SUPABASE_PUBLISHABLE_KEY`

Keep the keystore and passwords in a secure password manager and a protected backup. Do not commit the keystore or place it in a public artifact.

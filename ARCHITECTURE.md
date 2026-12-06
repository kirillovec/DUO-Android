# DUO — architecture

## Android client

- Kotlin + Jetpack Compose, minSdk 26, compileSdk/targetSdk 36.
- UI entry point: `DuoApp.kt`; screen modules: Home, Chat, Memories, Shared Life, Closer, Pairing and Settings.
- `data/LocalStore.kt` owns encrypted local preferences through AndroidX Security Crypto / Android Keystore. It migrates legacy `duo_local_v1` values before clearing the old store.
- `data/SupabaseClient.kt` contains Supabase Auth, PostgREST, RPC, private Storage, cloud ZIP export and account-deletion requests.
- `data/DuoOfflineQueue.kt` defines the SQLCipher-encrypted Room outbox and WorkManager retry worker.
- `DuoApplication` schedules persisted outbox work after process restart.

## Current feature boundary

When Supabase URL and publishable/anon key are configured and migrations are applied, the client supports email registration/login, refresh-token renewal, one-time pair invitations, shared chat, memories, private photo upload/download, tasks, shopping, calendar events, expenses, mood, wishes and question answers.

Cloud export streams pair-scoped records and private memory photos into a ZIP. Authenticated account deletion calls a server-side Edge Function. The Edge Function is in the repository but must be deployed to the intended staging project and tested with Auth + Storage before release.

Reads refresh manually. There are no realtime subscriptions. The SQLCipher Room/WorkManager outbox retries JSON/PostgREST writes, idempotent completion RPCs, private photo uploads (up to 20 MiB each), and idempotent deletes for tasks, events, shopping items and wishes. Shared list reads use an account/pair-scoped encrypted Room cache; pending delete tombstones hide records until replay resolves. Sign-out and cloud-account deletion are blocked while queued operations remain. Concurrent edits use last successful server-write order; no field-level merge or conflict prompt is implemented, so delayed offline updates may overwrite newer partner changes.

## Data ownership and isolation

- Every shared record carries `pair_id`.
- A user may belong to one pair; a pair has at most two members.
- Postgres Row Level Security (RLS) is the authorization boundary. Client-side filtering is not authorization.
- Pair invitations are created/accepted only through security-definer RPCs. Codes are one-time, expire after 24 hours, and are stored as SHA-256 hashes.
- Private media uses the non-public `duo-private` Storage bucket and pair/user-scoped object paths.
- Migration `0008` allows both pair members to update shared business fields while column-level grants protect `pair_id` and `created_by` from client changes.
- Migrations `0009`–`0012` implement privacy-preserving account deletion. Migration `0013` permits idempotent photo upserts only in the authenticated uploader's own folder. The remaining member becomes owner; shared content is retained with author identifiers anonymized. Final-member deletion removes relational pair data and enqueues private Storage cleanup durably. The cleanup queue and deletion RPC are service-role-only.

## Offline queue contract

- Operations are stored in SQLCipher-encrypted Room with stable operation IDs, account ownership, request path, JSON payload and retry metadata.
- WorkManager requires network connectivity and uses exponential backoff.
- JSON inserts use stable record IDs and conflict-safe PostgREST requests; completion RPCs are idempotent state assignments.
- Private photo uploads are stored as encrypted Room BLOB payloads and replayed with Storage upsert semantics to make uncertain retries idempotent.
- The worker refuses to replay an operation under a different account.
- The queue resumes after process restart. Sign-out and cloud-account deletion are blocked while queued operations remain, preventing silent loss.
- Permanent failures remain visible in the failed count; user-facing recovery/discard controls are still incomplete.

## Release security and operational gates

- Never embed a Supabase service-role key, database password, signing key or JWT secret in source or APK. Android uses only a publishable/anon key.
- Run `supabase/verification/verify_backend.sql` against the intended staging project.
- Run authorization tests with two members of one pair and a third unrelated account. Verify table CRUD, invite expiry/reuse/concurrency and private Storage isolation.
- Deploy and test account deletion including concurrent requests and durable Storage cleanup retries.
- Validate cloud ZIP export against large datasets and missing media.
- Add field-level conflict detection/merge and offline media-delete cleanup before claiming full offline sync.
- Complete public privacy/deletion pages, accurate Play Data Safety declarations, signed AAB and physical two-device QA.

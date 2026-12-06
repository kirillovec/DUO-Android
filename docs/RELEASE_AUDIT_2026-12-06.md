# Release readiness audit — 2026-12-06

Scope: release-candidate code, connected Supabase schema checks, and CI evidence. This document distinguishes automated checks from tests that require a deployed Edge Function, configured legal services, Play Console access, or physical devices.

## Verified

- Android CI on branch head `0d37926d992f70711826b055757843fcd97d9153` completed successfully (run `47647550855`, run #267): unit tests, API 36 debug APK build, APK existence verification, and artifact upload all passed. Artifact `DUO-debug-apk` ID `15987126761` was produced for this exact commit; its archive digest is `sha256:00c85a5d1d4567717a3559000305353881f0d2f4b289fe4bfb7d28b5888b66dd`. The earlier artifact `15987230126` was from app-code commit `818060b`.
- Supabase Function CI passed on current docs/security head `f87baae` (run `47673230022`): `deno check` and the live unauthenticated POST smoke test passed; the deployed `delete-account` endpoint returned HTTP 401 without a user JWT.
- Pure input-validation unit tests cover invite-code format, amount parsing/rounding/overflow, strict calendar dates, and Stockholm daylight-saving gaps/overlaps.
- Local preferences use AndroidX EncryptedSharedPreferences backed by Android Keystore. The Room outbox uses SQLCipher and WorkManager.
- The connected Supabase project is active in region `eu-west-2` (London, UK). Migrations `0001`–`0013` plus `20261206160625_rls_policy_performance_cleanup` and `20261206160928_move_security_definers_private` have been applied (15 total). Android CI embeds only the public project URL and publishable key; no service-role key or JWT secret was found in the candidate DEX. All 12 app tables have RLS enabled; the test project currently contains zero Auth users and app rows.
- `supabase/verification/verify_backend.sql` passed after the base schema and Storage migrations. The new `verify_rls_policy_performance.sql` also passed after the two latest migrations. It checks the absence of duplicate permissive policies, preserves shared-read/owner-write rules, and confirms all 16 foreign-key indexes.
- Supabase Advisor now reports no security or performance warnings. The three privileged implementations were moved into the non-exposed `private` schema; public RPC names remain as SECURITY INVOKER wrappers. The only remaining Advisor items are informational: the internal cleanup queue intentionally has no client policies, and three indexes appear unused because the test project has no persistent workload.
- A transaction-wrapped SQL fixture test passed for both deletion cases: one member leaves and shared records are retained/anonymized with the remaining member promoted to owner; final member leaves and pair records are deleted while a durable Storage-cleanup task is created. The fixture transaction was rolled back; no persistent test users or app records were created.
- `test_rls_access_transaction.sql` passed using two members and one unrelated account: shared reads work, users cannot insert/update another member's private answer or mood, both members can edit shared tasks, and the outsider cannot read or insert pair data. All fixtures were rolled back.
- `test_private_rpc_transaction.sql` passed: public create/accept-invite RPC wrappers work for two test users, membership checks behave correctly, public functions are SECURITY INVOKER, and the private implementation functions are executable only by authenticated/service roles. All fixtures were rolled back.
- The SQL test initially exposed two PL/pgSQL name-resolution errors. Migrations `0011` and `0012` corrected them, and the fixture test then passed.
- The deletion Edge Function was deployed to the user-confirmed test project `zjqtwpjzooczxlddtati` (region `eu-west-2`) as version 1 with JWT verification enabled. The deployed source matches the pinned `@supabase/supabase-js@2.105.0` implementation on this branch. A live unauthenticated HTTP POST was rejected with 401 in Supabase Function CI, confirming the gateway JWT gate. Authenticated account deletion, real Auth creation/deletion, and Storage upload/download/removal/retry remain unverified because no authenticated Auth-admin test interface or service-role credential is available to this session. The project still has zero Auth users, pairs, members, messages, and cleanup tasks.
- Cloud export is a streamed ZIP containing account/pair metadata, all pair-scoped content tables, and private memory photos. Photo downloads are capped at 25 MiB each and 500 MiB total. Production-like export tests remain open.
- Room/WorkManager retries supported JSON/PostgREST writes, idempotent completion RPCs, private photo uploads stored as SQLCipher-encrypted BLOBs, and idempotent deletes for tasks, events, shopping items and wishes. Shared list reads use an account/pair-scoped SQLCipher cache; pending delete tombstones hide queued deletions until replay succeeds or fails permanently. A network-only refresh failure may use cached data, but 401/403 and other authorization errors are never served from cache. The app resumes the queue after process restart and blocks sign-out/cloud-account deletion while queued changes remain. Concurrent edits use last successful server-write order; there is no field-level merge or conflict prompt, so delayed offline updates can overwrite newer partner changes.
- The signed-release workflow exists and verifies signed APK/AAB outputs, but no signed AAB has been produced.

## Remaining release blockers

### P0 — account and data lifecycle
- [x] All 15 migrations applied to the user-confirmed test Supabase project (0001–0013 plus two timestamped RLS/private-RPC hardening migrations).
- [x] Backend schema/RLS/privilege verification passed.
- [x] Transaction-wrapped deletion fixture test passed and rolled back.
- [x] User confirmed the connected Supabase project is a disposable test environment for deployment and isolated test data.
- [x] Deploy `delete-account` Edge Function (version 1, JWT verification enabled).
- [x] Re-run rollback-only SQL deletion fixtures after deployment; project remains empty.
- [x] Verify the deployed function rejects unauthenticated HTTP requests with 401.
- [ ] Invoke the deployed function with real temporary Auth accounts and verify Auth deletion and retryable private Storage cleanup; authenticated Auth-admin credentials are not available in this session.
- [ ] Configure Supabase Auth email OTP/SMTP and redirect URLs for the public deletion page.

### P0 — backend security and integration
- [x] SQL-level RLS access checks with two paired fixture users and a third unrelated account passed and rolled back.
- [x] Public invite create/accept RPC wrappers passed a rollback-only two-user transaction test.
- [ ] Complete live Auth/JWT HTTP tests for invite expiration, reuse, concurrent acceptance, full-pair rejection, and one-pair-per-user constraints.
- [ ] Test private Storage upload/download/delete with real Auth sessions and verify isolation between paired and unrelated accounts.
- [ ] Verify Auth email confirmation, SMTP, redirect URLs, project quotas, backups, logs, and secret handling.
- [ ] Validate that all private photos are reachable by pair members only and cannot be fetched by unrelated accounts.

### P1 — data reliability and product quality
- [x] SQLCipher Room outbox and WorkManager retries for supported JSON writes/completion RPCs, photo uploads, and deletes for tasks/events/shopping/wishes.
- [x] Resume pending outbox work after process restart.
- [x] Prevent sign-out and cloud-account deletion while unsynced operations remain.
- [x] Add encrypted offline photo-upload queue with idempotent Storage upsert.
- [x] Add idempotent offline delete queues for tasks, events, shopping items and wishes.
- [x] Add encrypted, account/pair-scoped cached reads for shared lists; pending delete tombstones persist across restarts.
- [x] Document the conflict policy: last successful server-write order wins; field-level merge and conflict prompts are not implemented, and delayed offline updates may overwrite newer partner changes.
- [ ] Add repository, auth/pairing, and Compose UI tests. SQLCipher Room v1→v3 and v2→v3 migration instrumentation tests have been added to the Android 16 emulator CI; their current run is pending.
- [ ] Verify cold start, token rotation, airplane mode, process death, low storage, and two-device convergence.

### P1 — Google Play and release operations
- [ ] Confirm required GitHub Actions release secrets and run the signed APK/AAB workflow.
- [ ] Verify the release AAB signature and inspect the minified release build.
- [ ] Complete legal developer name, contact email, postal address/country, effective date, age group, retention/backup periods, subprocessors, and request-processing timelines.
- [ ] Publish the two legal pages from `main` through GitHub Pages and verify both public HTTPS URLs. The workflow intentionally refuses to publish incomplete templates.
- [ ] Complete Play Console Data Safety, account/data deletion declarations, store listing, content rating, target audience, and testing tracks.
- [ ] Complete physical QA on at least two Android devices, including edge-to-edge behavior on Android 15/16.

## Current release decision

**Not release-ready.** Backend schema, RLS behavior, private RPC wrappers, and rollback-only account-deletion SQL fixtures passed. Supabase Advisor has no security/performance warnings. The deployed deletion Edge Function's unauthenticated HTTP gate returned 401; authenticated Auth/Storage end-to-end tests remain open. Public legal pages are not published; signing secrets/AAB are unverified; offline deletes and cached shared-list reads are implemented, but simultaneous-edit resolution remains last-write-wins without merge or conflict prompts; real two-device QA has not been performed.

No production account or app content was modified during the SQL fixture test.

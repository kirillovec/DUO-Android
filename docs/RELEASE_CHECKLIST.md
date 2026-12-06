# DUO 0.7.0 / 1.0 Release Checklist

Related issue: #1

## Backend

- [x] All 15 migrations applied to the user-confirmed test Supabase project (0001–0013 plus two timestamped RLS/private-RPC hardening migrations)
- [x] Read-only schema/RLS/privilege verification passed
- [x] Transaction-wrapped deletion fixture test passed for partner retention and final-member deletion (rolled back; no persistent test data)
- [ ] Confirm connected project is the intended staging environment before deploying destructive Edge Functions
- [x] Deploy `delete-account` Edge Function to the user-confirmed test project with JWT verification enabled
- [ ] Invoke it with real Auth sessions and verify Auth deletion + private Storage cleanup/retry end-to-end
- [x] Rollback-only SQL RLS tests passed with two pair members and one unrelated account
- [ ] Live Auth/JWT and private Storage tests with actual temporary accounts
- [x] Anon/publishable key only in client; service-role RPC and cleanup queue are restricted to service role
- [ ] Private Storage bucket policies verified at runtime
- [ ] Invite RPC expiry, reuse, concurrent acceptance and full-pair rejection tested

## Android client

- [ ] `SUPABASE_URL` + `SUPABASE_PUBLISHABLE_KEY` confirmed in release CI secrets
- [ ] Registration + login tested against staging
- [ ] Pair invite creation + QR + acceptance tested end-to-end
- [ ] Chat send/load and shared feature CRUD tested on two devices
- [x] Local preferences encrypted with Android Keystore
- [x] SQLCipher Room outbox and WorkManager retry worker implemented for JSON writes, completion RPCs, photo uploads, and deletes for tasks/events/shopping/wishes
- [x] Account/pair-scoped encrypted Room cache implemented for shared list reads
- [~] Cloud ZIP export implemented; validate large datasets, missing photos and complete restore/readability
- [x] Local-data wipe and offline-queue purge implemented
- [ ] No crashes on cold start without network, token refresh, process death and sign-out with queued operations

## Architecture / code quality

- [x] `DuoApp.kt` split into screens + data layer
- [x] Room introduced for encrypted durable outbox
- [x] WorkManager retry queue present and resumed on app start
- [x] Input-validation unit tests run in CI
- [ ] Add repository, auth/pairing, migration, and Compose UI tests
- [x] Add queued deletes and cached offline reads; document last-server-write-wins behavior
- [ ] Implement field-level conflict detection/merge and conflict prompts before claiming full offline sync

## Release

- [x] API 36 compile/target configuration
- [x] Version code/name set to 7 / 0.7.0 release candidate
- [ ] Configure release signing secrets and run signed APK + AAB workflow
- [ ] Public, complete Privacy Policy URL linked in app and Play Console
- [ ] Data Safety and account/data deletion declarations completed accurately
- [x] In-app cloud-account deletion flow implemented
- [ ] Deploy/test Edge Function and publish external account/data deletion URL
- [x] Shared-pair data retention/deletion semantics documented and implemented in database
- [x] Cloud export implementation added; full staging verification pending
- [x] Debug APK artifact builds on the latest tested branch commit

## Security

- [ ] Final release artifact secret scan and R8/minified build review
- [ ] ProGuard/R8 rules verified for release
- [ ] Two paired test accounts + one unrelated account pass table and private Storage isolation tests
- [ ] Real-device QA completed on at least two Android devices
- [ ] Keystore backed up offline

---

When all **Must** items from ROADMAP 0.7.0 and the items above are done, close issue #1 and tag `v0.7.0`.

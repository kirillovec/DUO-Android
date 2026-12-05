# DUO 0.7.0 — audit findings and release gates

Audit date: 2026-12-03
Baseline: `main` at `e021c4813f9da3778d1505cbc67822865fad7553`
Scope: static review of repository documentation, Gradle configuration, Android manifest, Kotlin client/UI sources, Supabase migrations and CI workflow. No live Supabase project, physical device, or runtime session was available for this review.

## Verified baseline

- Android app: Kotlin + Jetpack Compose; application ID `com.duo.app`; version `0.6.0` / code `6`; min SDK 26, target/compile SDK 35.
- Latest observed Android CI run for the baseline commit: success.
- Latest observed Android Release run for the baseline commit: success.
- Local storage uses AndroidX EncryptedSharedPreferences backed by Android Keystore and migrates legacy `duo_local_v1` values before clearing the old store.
- Supabase migrations are present in order `0001`–`0008`; setup documentation says they must be applied manually to a provisioned Supabase project.
- The backend verification SQL checks schema/RLS flags, RPC grants, private bucket state and selected column grants. It is a structural smoke check, not a two-user authorization integration test.

## Findings and priorities

### P0 — prove backend authorization with real identities

The migrations define pair membership and RLS policies, but repository documentation explicitly says they have not been applied to a live project and no end-to-end server test has been performed. The SQL verification script cannot prove that a third account is unable to read/write another pair's rows or media.

Release gate:
1. Apply migrations 0001–0008 to a staging Supabase project.
2. Run the structural verification SQL.
3. Exercise two accounts in one pair and a third unrelated account.
4. Verify read, insert, update, delete, invite expiry/reuse, concurrent invite acceptance and private Storage access boundaries.
5. Save reproducible test results without real personal data.

### P0 — offline writes need a durable retry path

The current architecture documentation and README state that failed cloud operations may remain local and are not automatically retried. Room and WorkManager dependencies are present in Gradle, but the reviewed architecture describes them as the next planned layer.

Release gate:
- Introduce a durable operation queue with stable IDs, retry/backoff, idempotency and explicit pending/failed/synced states.
- Ensure local records are not silently duplicated when a retry follows an uncertain network response.
- Add tests for process death, airplane mode, token expiry and repeated retries.

### P1 — separate local-only and cloud-backed state clearly

Calendar and budget screens maintain local and remote collections separately. On a failed cloud write they save a local fallback and display a local-save status; no automatic reconciliation is currently documented. The UI must make pending local-only data distinguishable from confirmed shared data.

### P1 — account lifecycle and data portability

The settings screen exports local records and clears local encrypted preferences. This is not equivalent to cloud export or account deletion. Documentation already identifies production account deletion and backend retention policy as unfinished.

Release gate:
- Define account deletion semantics for both members and shared pair data.
- Implement a server-authorized deletion workflow and retention policy.
- Clearly label local export versus full account export.
- Test logout, token revocation and local wipe independently.

### P1 — automated tests

No `app/src/test` or `app/src/androidTest` directory was found in the repository tree. CI currently builds a debug APK; a successful build does not test business logic, storage migration, RLS or UI flows.

Release gate:
- Add unit tests for input validation, serialization and local migration.
- Add integration tests for repositories and sync state.
- Add backend authorization tests against disposable staging users.
- Keep CI build, test and lint results as separate required checks.

### P2 — data and UX consistency

- Budget entry currently labels the shared currency as RUB and sends RUB from the client. Before release, confirm whether currency should be configurable per pair.
- Calendar date/time input is free-form text. Prefer platform date/time pickers and test timezone/DST conversion.
- Confirm that media upload followed by memory-record creation handles partial failure without leaving orphaned objects.
- Add bounded download handling and user-visible retry/error states for media.

## Proposed 0.7.0 acceptance criteria

- [ ] Staging backend migrations 0001–0008 applied and verification SQL passes.
- [ ] Two-member / third-user RLS and Storage integration tests pass.
- [ ] Durable offline queue and retry semantics implemented and tested.
- [ ] Local-only versus cloud-confirmed state is explicit in the UI.
- [ ] Account deletion and export scope are implemented and documented, or clearly excluded from the release.
- [ ] Unit and integration test suites run in CI.
- [ ] Release build, signing and artifact provenance verified.
- [ ] Privacy policy, backup/restore and data-retention behavior reviewed before public distribution.

## Audit limitations

This is a repository static review. It does not claim that a live Supabase deployment is configured, that the APK was installed or exercised on a device, or that RLS policies have passed adversarial runtime tests.

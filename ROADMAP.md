# DUO Roadmap

Current version: **0.7.0 release candidate** (not release-ready; see [release audit](docs/RELEASE_AUDIT_2026-12-06.md)).

## Status summary

| Area | Status |
|---|---|
| Local encrypted preferences | Done |
| Supabase Auth + pairing | Implemented; staging E2E pending |
| Shared chat, memories, tasks, shopping, mood, wishes | Implemented; two-device E2E pending |
| Calendar + budget | Implemented; two-device E2E pending |
| Private photo upload/download | Implemented; runtime Storage isolation pending |
| Cloud ZIP export | Implemented; volume/missing-media tests pending |
| Account deletion + partner retention | DB migrations, SQL fixtures and test-project Edge Function deployment done; live Auth/Storage HTTP E2E pending |
| Room + SQLCipher outbox/cache | Implemented for JSON writes, completion RPCs, photo uploads, task/event/shopping/wish deletes, and encrypted shared-list cache |
| WorkManager retries | Implemented; device validation pending |
| Offline photo upload | Implemented; device validation pending |
| Offline delete/cache/conflict handling | Delete queue and encrypted cache implemented; last-server-write-wins documented; field-level conflict detection/merge pending |
| Realtime / push | Not implemented |
| Public legal pages | Drafts ready; operator/legal fields and Pages deployment pending |
| Signed APK/AAB | Workflow ready; signing secrets and release run pending |
| Two-device physical QA | Not started |

---

## 0.7.0 — Hardening and release candidate

### Completed in code / connected backend
- [x] Split major Compose screens into modules.
- [x] API 36 compile/target configuration and Android 16 edge-to-edge handling.
- [x] Input validation for invite codes, amounts, dates and DST gaps/overlaps with unit tests.
- [x] Supabase schema/RLS hardening and private Storage policies.
- [x] Apply 15 migrations (0001–0013 plus two timestamped RLS/private-RPC hardening migrations) to the confirmed test project.
- [x] Backend verification for RLS, grants, RPCs and private Storage; Advisor has no security/performance warnings.
- [x] Transaction-wrapped SQL fixture test for partner-preserving and final-member account deletion (rolled back).
- [x] Cloud ZIP export for pair records and private memory photos.
- [x] In-app cloud-account deletion controls and retry-safe Edge Function source.
- [x] SQLCipher Room outbox and WorkManager retry for JSON inserts and completion RPCs.
- [x] Resume pending outbox work after process restart; block sign-out/deletion while writes remain.
- [x] Draft privacy policy, external deletion page, Data Safety worksheet and release runbook.
- [x] CI unit tests and debug APK build; Deno type-check for deletion function.

### Must close before public release
- [ ] Confirm the connected Supabase project is the intended staging environment.
- [ ] Deploy the deletion Edge Function to staging and test Auth + Storage cleanup retries, including simultaneous deletion.
- [x] Rollback-only SQL RLS tests with two paired fixtures and one unrelated account; live private Storage tests with Auth sessions remain pending.
- [ ] Validate invite expiry, reuse, concurrent acceptance and full-pair rejection.
- [ ] Test cloud export with large data, missing photos and complete ZIP integrity.
- [x] Add encrypted offline photo upload queue with idempotent Storage upsert.
- [x] Add queued deletes for tasks/events/shopping/wishes and account/pair-scoped encrypted cached reads.
- [x] Document last-server-write-wins behavior; [ ] implement field-level conflict detection/merge.
- [ ] Add repository, auth/pairing, migration and Compose UI tests.
- [ ] Complete legal operator/contact, age group, retention, subprocessors and processing-time fields.
- [ ] Publish public privacy/deletion pages and verify HTTPS.
- [ ] Configure release signing secrets and produce a signed APK/AAB.
- [ ] Complete physical two-device QA and third-account isolation tests.
- [ ] Complete Play Console Data Safety, deletion, store listing and testing track declarations.

## 1.0.0 — Production readiness

- [ ] Full offline-first data model with media queue and conflict resolution.
- [ ] Realtime updates and/or documented refresh strategy.
- [ ] Production QA on multiple real devices and Android versions.
- [ ] Signed AAB published through Play App Signing.
- [ ] Rate limits and abuse protection for invite and deletion flows.
- [ ] Monitoring, crash reporting and operational incident procedures.
- [ ] Store listing assets and staged rollout.


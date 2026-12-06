# Account deletion and legal-page deployment runbook

This is an operator checklist. Do not deploy destructive account-deletion behavior to production until the staging test matrix below passes.

## 1. Apply database migrations to staging

Migrations are in `supabase/migrations/`: base files `0001`–`0013`, followed by timestamped migrations `20261206160625_rls_policy_performance_cleanup.sql` and `20261206160928_move_security_definers_private.sql`. Apply all files in lexicographic order. The current account-deletion design is:

- If one member leaves, the remaining member becomes pair owner. Shared content and photos remain; the departing member's author identifiers are anonymized.
- If the final member leaves, the pair and its relational content are deleted in one database transaction.
- The transaction creates a durable Storage-cleanup task. The Edge Function removes the pair's private media and only then deletes the Auth user. Failed media cleanup remains retryable.
- The deletion RPC is executable only by `service_role`; the cleanup queue is inaccessible to client roles.

With the Supabase CLI authenticated and linked to the dedicated staging project:

```bash
supabase link --project-ref YOUR_STAGING_PROJECT_REF
supabase db push
```

Confirm all 15 migrations are recorded as applied. The two latest migrations consolidate duplicate RLS rules, add missing foreign-key indexes, and move SECURITY DEFINER implementations to the non-exposed `private` schema behind stable public SECURITY INVOKER RPC wrappers. Never put a service-role key in the Android app or Git repository.

## 2. Deploy the deletion Edge Function

The function is currently deployed to the user-confirmed test project `zjqtwpjzooczxlddtati` (London region), version 1, with JWT verification enabled. The deployed source matches `supabase/functions/delete-account/index.ts` on the release branch. For another environment, deploy with:

```bash
supabase functions deploy delete-account
```

The function requires the standard Supabase Edge Function environment values:
- `SUPABASE_URL`
- `SUPABASE_ANON_KEY`
- `SUPABASE_SERVICE_ROLE_KEY`

Keep the service-role key in Supabase's server-side secret store only. The function verifies the caller's JWT, invokes the pair-retention/anonymization transaction, drains durable private-Storage cleanup tasks, and deletes only the authenticated user's Auth account.

## 3. Verify deletion in staging

Create accounts A and B, pair them, and create records and photos from both accounts.

- Delete A while B remains: A can no longer sign in; B can still read all shared content and photos from both members; author IDs belonging to A are null; B is promoted to pair owner.
- Delete B after A has already left: the final pair and all its rows are removed; the pair's Storage folder is empty.
- Simultaneous deletion: start deletion for A and B at nearly the same time; exactly one request must enqueue final Storage cleanup, and no private files may remain.
- Retry after a simulated Storage failure: the durable cleanup task remains; retry completes cleanup without restoring membership or deleting B's content.
- Retry after the database cleanup succeeded but Auth deletion failed: the pending Storage cleanup (if any) is drained and Auth deletion completes safely.
- Try calling the Edge Function without a JWT and with an expired JWT: both must be rejected.
- Verify that a user cannot invoke the service-role RPC or read/write the cleanup queue directly.

Also test an account with no pair and a pair with only one member. The rollback-only SQL deletion fixture passed after deployment. Additional rollback-only fixtures now pass for two-user RLS access, outsider isolation, and the public invite RPC wrappers backed by private SECURITY DEFINER functions. The project remains empty afterward. Full HTTP invocation, real Auth account creation/deletion, and Storage upload/removal tests have not yet been performed because this session has no authenticated function-invocation or Auth-admin/Storage test interface. The SQL fixtures are not a substitute for those end-to-end checks.

## 4. Publish the external deletion page

The public page is `docs/account-deletion.html`. Before deployment:
- Replace `REPLACE_WITH_HTTPS_SUPABASE_PROJECT_URL` and `REPLACE_WITH_SUPABASE_PUBLISHABLE_KEY` with the correct project values.
- Configure Supabase Auth email OTP/SMTP and add the exact page URL to allowed redirect URLs.
- Confirm the email link returns to the page and the delete button invokes the deployed Edge Function successfully.

The GitHub Pages workflow publishes only `privacy-policy.html` and `account-deletion.html` from `docs/` on `main`, and intentionally fails while legal or Supabase placeholders remain. In repository Settings → Pages, select **GitHub Actions** as the deployment source. The intended URLs are:
- `https://kirillovec.github.io/DUO-Android/privacy-policy.html`
- `https://kirillovec.github.io/DUO-Android/account-deletion.html`

Do not submit these URLs to Google Play until Pages deployment succeeds and both pages load publicly over HTTPS.

## 5. Finish the privacy policy and Play disclosures

Complete the legal developer name, contact email, postal address/country, effective date, age group, retention/backup periods, subprocessors, and request-processing timelines in `docs/privacy-policy.html` and `docs/PRIVACY_POLICY_DRAFT.md`. The currently connected Supabase project reports region `eu-west-2` (London, UK); verify the actual production region before publication. Verify every statement against the production environment and applicable law. Templates are not legal advice and must not be published with placeholders.

Update the Play Console Data Safety and account/data deletion sections to match the shipped binary and production services.

## 6. Signed Android App Bundle

The existing `.github/workflows/release.yml` builds and verifies a signed APK and AAB. It requires these repository Actions secrets:
- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_PASSWORD`
- `SUPABASE_URL`
- `SUPABASE_PUBLISHABLE_KEY`

Use a dedicated release keystore, protect an offline backup, and enroll in Play App Signing. Do not create or upload the keystore to the repository. Trigger the release workflow only after the staging, security, and device-test gates pass. A successful debug APK build is not evidence of a signed AAB.

## 7. Physical two-device acceptance test

Use two separate Android devices and two distinct accounts:
- Pair A and B using an invite code.
- Send messages both directions; create a memory with a photo; add/complete tasks and shopping; create events and expenses; record mood, wishes and answers.
- Put device A in airplane mode, add supported queued writes and delete a task/shopping item/wish/event, force-stop the app, reopen offline and confirm cached shared lists hide pending deletions; restore connectivity and confirm the outbox drains exactly once.
- Repeat on device B and verify both devices converge after refresh/restart. Simultaneously edit the same record on both devices and confirm the documented last-write-wins behavior; record the fact that the later server-committed update prevails.
- Confirm an unrelated account C cannot read or modify pair data or fetch its private photos.
- Delete A and verify B retains the pair and shared content; then delete B and verify final cleanup.
- Test token expiry/refresh, sign-out with queued operations, process death, low storage, and failed photo upload.

The Room/WorkManager queue covers JSON/PostgREST writes, idempotent completion RPCs, private photo uploads (up to 20 MiB per photo), and deletes for tasks, events, shopping items and wishes. Shared list reads use an account/pair-scoped SQLCipher cache; pending delete tombstones remain hidden across process restarts. Concurrent edits use last successful server-write order; no field-level merge or conflict prompt exists, and a delayed offline update may overwrite a newer partner change. The rollback-only RLS fixture is at `supabase/verification/test_rls_access_transaction.sql`; the private RPC fixture is at `supabase/verification/test_private_rpc_transaction.sql`. The app now blocks sign-out and cloud-account deletion while queued changes remain, to avoid silently discarding unsynced operations.

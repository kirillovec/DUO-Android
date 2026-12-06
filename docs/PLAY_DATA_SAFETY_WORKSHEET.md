# Google Play Data Safety worksheet — DUO 0.7.0

**Status: draft for Play Console preparation, not a final disclosure.** Confirm every item against the production Supabase project, final SDK/dependency scan, and the actual release build before submitting the Data Safety form.

## Data categories visible in the current client/repository

| Data | Current client behavior | Purpose | Shared with paired member? |
|---|---|---|---|
| Email address | Sent to Supabase Auth for registration/login | Account creation and authentication | No, not through shared content tables |
| Password | Sent to Supabase Auth over HTTPS; not stored by LocalStore | Authentication | No |
| Auth/session tokens | Stored in encrypted local preferences | Keep the user signed in and authorize API calls | No |
| Account/pair identifiers | User ID and pair ID stored locally; pair membership stored in Supabase | Identify account and shared space | Pair ID is inherent in shared-space membership; user ID appears on authored records |
| Chat messages | Local fallback and Supabase `duo_messages` | Core communication | Yes |
| Memories and notes | Local fallback and Supabase `duo_memories` | Shared memories | Yes |
| Photos | Selected through Android Photo Picker; uploaded to private Supabase Storage when configured | Attach photos to memories | Yes, to members of the same pair |
| Tasks, shopping items, wishes | Local fallback and Supabase tables | Shared planning | Yes |
| Calendar events | Local fallback and Supabase `duo_events` | Shared planning | Yes |
| Expenses | Local fallback and Supabase `duo_expenses` (amount, currency, date, title) | Shared budgeting | Yes |
| Mood entries and question answers | Local fallback and Supabase tables | Relationship features | Yes |

## Processing and sharing

- The Android client uses a Supabase project configured by the release build. The release workflow requires an HTTPS `SUPABASE_URL` and a publishable key.
- The currently connected Supabase project is in region `eu-west-2` (London, UK). Confirm that this is also the production region before publication.
- Shared content is scoped to a pair in the database design. Migrations enable RLS and define pair-membership policies. Backend verification and rollback-only SQL tests passed with two pair members and a third unrelated account; live HTTP/Storage authorization tests remain open.
- A paired participant is an intended recipient of shared messages, memories, photos, tasks, shopping, events, expenses, mood entries, wishes, and answers.
- Photos are stored in the non-public `duo-private` bucket. Runtime Storage authorization still needs staging verification.
- The repository does not show an advertising SDK or analytics SDK integration. Re-check the final dependency tree and any production services before declaring that data is not shared for advertising or analytics.

## Security and user controls currently implemented

- Local records and auth/session tokens use AndroidX EncryptedSharedPreferences backed by Android Keystore.
- The Room offline outbox and shared-list cache use SQLCipher; WorkManager retries supported JSON writes, completion RPCs, private photo uploads, and deletes for tasks/events/shopping/wishes. Cache records are scoped by account and pair. Storage upsert is restricted to the authenticated user's own folder by RLS.
- Supabase requests use HTTPS when the release URL is correctly configured.
- Settings provides separate local-data export and cloud ZIP export. The cloud archive includes account/pair metadata, all pair-scoped content tables, and private memory photos (25 MiB per photo and 500 MiB total photo payload limit).
- Cloud export has not yet been verified with production-like data volume, missing media, or a full pair containing both members' content.
- Clearing local data does not delete the Supabase account or shared cloud records.
- An authenticated cloud-account deletion path is implemented. If one member remains, shared records/photos are retained, author identifiers are anonymized, and the remaining member becomes owner. If the final member leaves, pair records are deleted and private media cleanup is performed through a durable retry queue.
- The deletion Edge Function is deployed to the user-confirmed test project with JWT verification enabled. A live unauthenticated HTTP request was rejected with 401. Rollback-only SQL tests passed for account deletion, RLS isolation, and invite RPC wrappers. Authenticated account deletion, real Storage upload/download/removal, and retry after injected Storage/Auth failures remain unverified. Public Pages and Auth email-OTP configuration are not complete.

## Mandatory work before completing the Play Console form

- [ ] Confirm legal developer/operator name, support contact, country, and privacy contact.
- [ ] Confirm production Supabase provider/region, retention, backups, logs, and applicable subprocessors.
- [x] Define partner retention and implement/test the rollback-only database transaction.
- [ ] Complete authenticated Edge Function/Storage deletion tests, including failure retries, with temporary Auth accounts.
- [x] Implement cloud export of pair tables and private photos.
- [ ] Test export size, missing media, and all tables with production-like staging data.
- [x] Deploy the deletion Edge Function to the confirmed test project and verify the unauthenticated JWT gate returns 401.
- [ ] Configure and publish the public email-OTP deletion page after legal and Auth redirect details are supplied.
- [x] Verify SQL-level RLS isolation with two paired fixtures and a third unrelated fixture.
- [ ] Verify live HTTP and Storage isolation with real temporary accounts.
- [ ] Inspect the final release dependency tree and network behavior for additional data collection/sharing.
- [ ] Complete the Play Console Data Safety and Data deletion sections to match verified production behavior.

Do not copy this worksheet verbatim into Play Console. The developer is responsible for making the declarations accurate for the shipped binary and configured backend.

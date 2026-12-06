# DUO / Анна — Privacy Policy (draft)

> **DRAFT — DO NOT PUBLISH AS-IS.** Complete every bracketed field, verify the production Supabase configuration and deletion behavior, and obtain an appropriate legal review before linking this policy in Google Play.

- Effective date: [DATE]
- App name shown in Google Play: [FINAL APP NAME]
- Developer / data controller: [LEGAL NAME OR REGISTERED ENTITY]
- Contact: [PRIVACY / SUPPORT EMAIL]
- Country and postal address: [COUNTRY / ADDRESS]
- Public account-deletion request page: [HTTPS URL]

## 1. What the app does

DUO / Анна is an Android application for two people to create a private shared space. Depending on the features the user chooses and the backend configuration, the app may process account information, messages, memories, photos, tasks, shopping items, calendar events, expenses, mood entries, wishes, and answers.

## 2. Information processed

### Account and authentication
- Email address used to register and sign in.
- Supabase authentication identifiers and session tokens.
- Pair membership identifiers used to associate two accounts with a shared space.

Passwords are sent to the authentication provider for authentication and are not intentionally stored in the app's local content store. Access and refresh tokens are stored in encrypted local preferences.

### Shared content
When users use shared features, the app processes content they submit, including chat messages, memories and notes, photos, tasks, shopping items, calendar events, expenses, mood entries, wishes, and question answers.

Content submitted to a shared space is visible to the other member of that pair. Do not put information in shared areas unless you intend to share it with that person.

### Photos
If a user selects a photo through Android's photo picker and uploads it, the app sends it to the configured private Supabase Storage bucket and associates its object path with a memory. Photo uploads are limited by the app/backend configuration.

### Local device data
The app keeps local records and authentication tokens on the device. The current implementation uses AndroidX encrypted preferences backed by Android Keystore. Local export is limited to local records. A separate cloud ZIP export includes pair-scoped content tables and associated private memory photos, subject to a 25 MiB per-photo and 500 MiB total photo payload limit.

## 3. Why information is processed

Information is used to:
- create and authenticate user accounts;
- connect two users to a shared space;
- deliver shared messaging, memories, planning, budgeting, and relationship features;
- keep selected content available on the device;
- maintain service security and diagnose operational problems through the backend provider.

Do not claim additional purposes until they are verified against the production configuration.

## 4. Service providers and sharing

- Supabase is used as the backend provider for authentication, database APIs, and private photo storage. The currently connected project reports region eu-west-2 (London, UK). Confirm the production project region, applicable subprocessors, and contractual terms before publication.
- Shared content is intended to be available to the other member of the user's pair.
- The current client repository does not show an advertising SDK or analytics SDK integration. Verify the final release dependency tree and any production services before making a definitive no-advertising/no-analytics statement.

We do not sell personal information. [Confirm this statement against all actual business and service-provider practices before publication.]

## 5. Storage and security

- Local records and session tokens are stored using Android encrypted preferences backed by Android Keystore.
- Requests to the configured Supabase project use HTTPS when the release project URL is configured correctly.
- The backend migrations define Row Level Security and a private Storage bucket. SQL verification and rollback-only RLS tests with two paired fixtures and an unrelated third fixture passed in the confirmed test project. Live HTTP/Storage authorization tests with real Auth sessions remain required before public release.

No method of storage or transmission can be guaranteed to be completely secure.

## 6. Retention and deletion

[COMPLETE THIS SECTION BEFORE PUBLIC RELEASE.]

Specify:
- how long account and authentication data are retained;
- how long shared content and photos are retained;
- what happens to shared pair content when one member deletes their account;
- whether the remaining member can retain or export shared content;
- any limited retention required for security, fraud prevention, or legal obligations.

The app includes an authenticated in-app cloud-account deletion flow and an external email-OTP deletion page. The deletion migrations and Edge Function are deployed to the confirmed test project; the SQL transaction tests passed and the deployed endpoint rejects requests without a user JWT. Authenticated account deletion, real Storage upload/download/removal, and retry after injected Storage/Auth failures remain unverified. The external page is still unconfigured and must be published over HTTPS only after legal and Supabase redirect details are supplied. If a partner remains, that person becomes pair owner; shared pair content and photos are retained and author identifiers are anonymized. If no partner remains, the pair and its private Storage objects are deleted through a durable retryable cleanup task.

## 7. User choices and requests

Users can export local content separately. The app also provides a streamed ZIP export containing all pair-scoped content tables and associated private memory photos. The cloud export requires an authenticated pair member and an active Supabase configuration.

Users can request account and associated-data deletion:
- in the app: Settings and data → Delete cloud account;
- on the web: [PUBLIC DELETION REQUEST URL] after GitHub Pages deployment and Supabase Auth email-OTP configuration.

The request is confirmed through a one-time email link before deletion. Complete and publish the actual service-level processing time here: [PROCESSING TIMEFRAME].

## 8. Children

[STATE THE INTENDED AGE GROUP AND WHETHER THE APP IS DIRECTED TO CHILDREN. Confirm this against the Play Console target-audience selection and applicable law.]

## 9. Changes to this policy

We may update this policy when the app or its data practices change. The current version and effective date will be available at [PUBLIC POLICY URL].

## 10. Contact

For privacy questions or requests, contact:

[LEGAL DEVELOPER NAME]  
[PRIVACY CONTACT EMAIL]  
[POSTAL ADDRESS / COUNTRY]

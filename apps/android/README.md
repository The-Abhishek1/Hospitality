# Hospitality for Android

Native Kotlin / Jetpack Compose app for the hotel's daily work. Android 8.0 or later is required. The app uses the same accounts, properties, permissions and transactional workflows as the web workspace.

## Roles and navigation

| User | Main navigation | Daily work |
| --- | --- | --- |
| Owner / administrator | Today, Guests, Billing, More | Hotel-local date filters, scheduled and completed check-ins/checkouts, current in-house guests, collections/refunds and missed arrivals. Operational modules stay under More. |
| Front desk / manager | Today, Guests, Inbox, More, subject to access | Guest details, document review, check-in/out, no-shows, service requests, conversations and bills. |
| Housekeeping / maintenance | My work, Rooms, Requests, More | Assigned/available tasks, claim/start/finish, categorized checklists, room readiness and linked guest requests. |
| Kitchen | Kitchen first, plus permitted work modules | New orders → preparing → ready → serving → delivered. Guest WhatsApp messages use the existing backend events. |
| Accounts | Billing first, plus permitted summaries | Review a bill, record verified manual receipts/refunds, see invoices/delivery and credit notes. |

Role names choose a convenient landing screen. **Effective permissions decide which modules appear**, including custom roles; RLS and the existing RPCs authorize every read and action. An owner cannot select a hotel in another business, and ordinary staff see only assigned properties. Financial totals are omitted for housekeeping and kitchen users.

The selected property is shown once, with a searchable hotel switcher. Lists are paginated. The open app refreshes every 30 seconds; background push notifications and offline editing are not included in this release.

## Native workflows

- Sign in, restore a session, switch hotels and sign out. Pending team invitations are accepted using the same backend flow as the web app.
- Today: choose today, yesterday, the last seven days, this month or a custom range. Current in-house guests and room cleanliness are labelled separately from period activity. Collections are receipts, including deposits, rather than earned revenue.
- Reservations and walk-ins: a native two-step form checks live room availability, custom nightly/date prices, capacity and rate plans. Choose an available room or automatic assignment, then enter a new guest or explicitly select a returning profile. A walk-in checks the guest in when readiness checks pass; otherwise it retains the confirmed booking and explains what still needs attention. Booking welcome permission is recorded explicitly, with evidence, and uses the existing WhatsApp event rules.
- Guests: today's check-ins, in-house guests, checkouts, missed arrivals and searchable stay history. Edit guest contact details with a change reason; correcting a phone requires confirmation that old WhatsApp permissions will reset. Requote and change eligible direct stays, edit reception notes, cancel or mark a no-show while retaining history.
- Batch check-in/out: select guests or select the current page, then confirm a batch of up to 100 stays. Each stay retains its own document, room, billing and version checks. The result lists successes and blocked stays individually.
- Documents: view a short-lived, audited identity-photo preview and approve or request replacement. Only files that passed the configured preparation/scanning checks are reviewable. Photo viewing prevents screenshots; images are sampled before display and are not saved to the gallery.
- Tasks: managers create housekeeping, maintenance or general work, choose a room, department, teammate, priority and response target, and use the hotel’s default cleaning checklist (up to 200 checks in 25 categories). Tap an idle room to create cleaning work for it. Change assignments and add team notes in Android. Staff claim available work, start, complete each categorized checklist item, then finish. The server rejects incomplete required checks; housekeeping and linked guest-request events remain shared with the web app.
- Food orders: place room-service orders for an in-house guest or restaurant orders for a table. Search/filter the menu by category and dietary type; choose sizes, quantities and kitchen/allergy notes. Eight choices per page keep long menus manageable. Review exact line-rounded tax and totals before placing an order; current menu versions, room billing and prices are verified on the server. Changing the destination clears the cart; refreshing prices explicitly clears the cart while preserving guest/details.
- Kitchen: view item quantities, notes and priority; move orders through their allowed statuses. Food progress and guest feedback automation continue through the same database hooks.
- Guest requests: create a catalog service or custom request for an active stay; search guests on the server rather than limiting selection to the first 20 stays. Catalog requests keep configured routing. Set priority/response targets, assign linked tasks, add team notes, claim, start and complete service. In-house guest details also provide direct order/request actions. All actions follow the caller’s effective permissions.
- Billing: review → settle → invoice → checkout. Record money already received, with explicit confirmation and transaction references for UPI/bank receipts. Refunds after invoicing create matching credit notes. Razorpay collections/refunds continue through the existing server integration. Invoice status and safe retry are visible.
- Inbox: guest/enquiry filters, bounded chat history, fixed reply composer, human handoff and approved supported templates outside the reply window. Successful sends show queue/delivery status rather than claiming immediate delivery.

Hotel setup, creating multi-room group bookings, rate configuration, advanced task triage, image replies, full conversation history, attendance/pay and complex billing corrections open the existing web workspace. Browser pages use their own login session; app access tokens are never inserted into a URL. No WebView exposes a privileged session.

## Build

Requirements: JDK 17, Android SDK platform 35 and build tools, and network access to the pinned Gradle/Maven distributions. Use the included **Gradle 8.11.1 wrapper**, rather than an older system Gradle.

Apply database migrations through **154**. The new `mobile_workspace` and `mobile_summary` functions are authenticated, read-only adapters; all mutations use existing version-checked hotel workflows.

```bash
cd apps/android
cp local.properties.example local.properties
```

Set `sdk.dir` to the installed Android SDK, `supabase.url` to the intended project and `supabase.anonKey` to its **publishable or anon key**. Set `app.url` to the hotel web app. Never include a service-role key, database password, Meta token or Razorpay secret. The build rejects server keys.

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

The installable testing APK is `app/build/outputs/apk/debug/app-debug.apk`:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Sign in with an existing hotel owner or staff account. Hotel signup, email confirmation and password recovery open the web app. The Android app does not create a separate user database.

Release distribution requires your own Android signing key and an HTTPS backend. No signing secrets are checked in. The debug APK is for installation/testing, not a Play Store release.

## Local testing

For the emulator, use `http://10.0.2.2:54321` and the **local** public key from `supabase status`. A physical device needs a reachable development host address. HTTP is enabled only in debug builds.

An alternative private config file can be selected without changing normal build settings:

```bash
./gradlew -Phospitality.configFile=/absolute/path/to/local-test.properties :app:assembleDebug
```

Run local database isolation tests from the repository root:

```bash
supabase test db supabase/tests/154_android_workspace.test.sql supabase/tests/999_security_audit.test.sql
```

With an emulator running:

```bash
./gradlew :app:connectedDebugAndroidTest
```

Native UI tests use synthetic in-memory RPC responses; they do not contact real hotels or send guest messages. They exercise the owner view/property switcher, housekeeping checklist, booking form, returning guests, interrupted booking response/retry, walk-in readiness, stay/profile edits and partial batch completion. JVM tests cover capability-based navigation, custom roles, dates, exact monetary input and booking/contact validation.

`OperationsFlowTest` checks native task creation/assignment, service routing, guest search preserving drafts, sized-food pricing and identical-command retries after interrupted saves. `OperationsTest` checks line-level tax rounding, item eligibility, quantities, checklist/response limits and order destinations. `NativeOperationsBackendTest` uses an explicit **local-only** synthetic fixture to create assigned work, enforce required checks, create/complete a request, place an in-house order, advance it as kitchen staff and confirm its room charge.

`NativeBookingBackendTest` uses a fresh local fixture with three rooms. It checks the same native booking controller against real hotel transactions: create a reservation, correct its profile, change its dates, book the same returning profile, save a document-blocked walk-in, and process a mixed-readiness check-in batch. Provision a fresh fixture for each optional backend test; they intentionally modify their synthetic stays.

`NativeBackendTest` is an optional integration test against **local Supabase only**. It is skipped unless a private synthetic fixture is injected into the emulator's app files as `qa-native.json`. The fixture contains `owner`, `housekeeping` and `kitchen` test credentials (`email`, `password`, `id`), plus `property`, `second`, `reservation`, `task`, `document` and `menu` IDs. It requires a two-item cleaning checklist, a prepared synthetic photo, a ₹500 one-night reservation and a ₹100 menu item. Run the local `document-access` Edge Function as well. The test covers secure document viewing, role-scoped work, check-in, kitchen progress, service completion, exact settlement, automatic invoicing and checkout. Never use real identity documents, guest phones or hosted credentials in this fixture; it is deleted after the test.

## Session and action safety

Refresh tokens are encrypted using an Android Keystore AES-GCM key. App backups are disabled. Guest records and document previews stay in memory and clear on logout/property changes. The app does not queue offline writes or automatically retry financial mutations. Repeated attempts after an uncertain response retain their idempotency key, while record-version/balance checks prevent stale updates.

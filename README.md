# Xcloak Hospitality

A hotel management platform for multiple properties, with a staff workspace and a WhatsApp-first guest journey. Hotels manage reservations, rooms, dining, guest requests, housekeeping, bills and guest conversations from one application.

Guests communicate through WhatsApp. Documents, food selection and itemized bills open as focused, secure pages in the hotel app. The older guest-portal deployment preserves previously shared links; new installations do not require a separate guest app.

## Features

| Area | Available functionality |
| --- | --- |
| Hotel setup | Account confirmation, business and property onboarding, hotel settings, multiple-property switching, team roles and emailed invitations. |
| Today | Arrivals, checkouts, document review, room readiness and operational work needing attention. Detailed charts live in Reports & insights. |
| Reservations | Calendar-first availability, missed-arrival warnings across calendar dates, search and filters, guest profiles, room allocation, walk-ins, group reservations, bulk check-in/out, cancellations and no-shows. |
| Rooms and rates | Room types, units, inventory blocks, housekeeping status and date-specific nightly pricing for weekdays, weekends and selected periods. |
| WhatsApp setup | Guided connection and automation setup, Embedded Signup, supported WhatsApp Business app Coexistence, encrypted per-hotel credentials and connection controls. |
| Guest messages | Default template preparation and approval tracking, automatic assignments, custom templates with supported photos/links, grouped menus, event rules, consent and delivery history. |
| Booking in WhatsApp | Public hotel enquiries and saved photos, one configurable reminder for quiet room enquiries, single-room or group booking, one 50% deposit link, timed inventory holds and booking confirmation. |
| Inbox and campaigns | Conversation search, guest/enquiry views, staff assignment, human handoff, photo replies, filtered campaign audiences, scheduling and recipient delivery status. |
| Food and services | Menu photos, dietary labels, portions, restaurant/room-service availability, CSV/Excel menu import, kitchen progress, service requests and guest feedback. |
| Housekeeping and staff | Assigned tasks, room cleaning, categorized completion checklists, attendance, leave, staff import and individual/group salary settings. |
| Billing | Guided bill review, settlement, automatic invoicing and explicit checkout; invoice PDFs, per-hotel GSTIN/numbering/letterheads and WhatsApp delivery status/retry; manual collections, adjustments, refunds, credit notes, night audits and per-hotel Razorpay connections. |
| Administration | Business/hotel directories, plans, account suspension, property archive/reopen and platform-admin hotel/business deletion workflows. |

Feature access depends on the user's role and the selected property. External delivery and collection also require the relevant provider connection and background worker.

## Hotel invoices

Open **Property settings → Invoices & GST** (also linked from **Billing → Invoice settings**). Set the hotel's legal name and GSTIN, choose the next invoice number, prefix/suffix and minimum digits, then upload invoice references and A4 letterheads. Uploads accept JPG, PNG or PDF up to 4 MB; a background is one page, a reference may have up to five pages. Choose standard or compact layout and preview saved settings before issuing an invoice. Reference files are stored for comparison, not automatically converted into a billing formula.

Number allocation is atomic per hotel. Counters cannot move backwards. Issued invoices retain their original identity, stationery and financial snapshot; later changes affect future invoices. GSTIN configuration does not add or recalculate tax. Amounts come from the posted ledger. Uploads are private, rebuilt as static PDF pages, and included in hotel/business deletion. Migrations **155–156** are required.

Typed Inbox replies and photo attachments are available within the customer's 24-hour WhatsApp reply window. Outside it, use an approved template; the composer explains when free-form replies become available.

## WhatsApp guest flow

1. An unknown customer receives the hotel's enquiry welcome, with saved photos when configured. Public hotel questions can be answered from the hotel's saved information.
2. To book, the guest sends **BOOK** or selects the booking option. The app asks for **check-in and check-out dates together**, then **How many members?** A plain reply such as `4` means four members; the old adults/children format is not required.
3. The guest enters the room count and booking contact, selects room types and quantities, and reviews the quote. Groups can mix room types and contain up to **50 rooms**, subject to capacity and availability.
4. **One Razorpay link collects a 50% deposit for the whole booking.** Rooms are held for **15 minutes** and released if payment is not verified. A group creates normal room reservations, with each room's deposit share recorded on its own folio. Repeated callbacks do not duplicate payments or confirmations.
5. Verified payment confirms the booking. The confirmation includes the hotel's **check-in and check-out dates, times and timezone**. Enabled welcome/document messages continue the guest journey.
6. Hotel staff review identity documents. Guests can confirm check-in in WhatsApp after the configured document, arrival-time and room-readiness checks pass.
7. **Hi**, **Hello** or **MENU** opens the guest menu. Food ordering and bills use focused helper pages; service selections create real guest requests and linked staff tasks. Enabled event messages report document, order, service and stay progress.
8. At checkout, the guest settles the bill and explicitly confirms checkout. The app updates the stay, marks the room dirty and creates housekeeping work. Configured feedback and post-stay messages follow their permission rules.

Direct bookings made by staff can also trigger the booking welcome when prior contact permission is recorded and the hotel's welcome is enabled. Ongoing stay updates and optional offers have separate consent. STOP, the reply window and human handoff are respected. Template submission does not guarantee Meta approval or activate every message immediately.

See [guest journey](docs/whatsapp-guest-journey.md), [guest menus](docs/whatsapp-guest-menu.md), [automation](docs/whatsapp-automations.md), [settlement and enquiry reminders](docs/settlement-and-enquiry-reminders.md) and [group booking details](docs/local-development.md#whatsapp-room-and-group-bookings).

## Run locally

Prerequisites: **Node.js 22**, Docker, Supabase CLI and `psql` for database/concurrency checks. Run the following from the repository root.

### 1. Start Supabase

```bash
supabase start
supabase status
```

On a fresh local database, Supabase starts the services and applies the database migrations. Keep this local project separate from hosted hotel data.

### 2. Configure and start the hotel app

```bash
npm ci --prefix apps/web
cp -n apps/web/.env.example apps/web/.env.local
npm --prefix apps/web run dev
```

Before using the app, set `NEXT_PUBLIC_SUPABASE_URL` and `NEXT_PUBLIC_SUPABASE_ANON_KEY` in `apps/web/.env.local` to the local values printed by `supabase status`. Use `APP_URL=http://localhost:3000` locally. Restart the development server after changing environment variables.

Open **http://localhost:3000**. Create an account and complete hotel onboarding, or load the optional demo below. When local email confirmation is enabled, use the mail inbox URL from `supabase status`.

The [environment example](apps/web/.env.example) and [deployment guide](docs/vercel-deployment.md) describe server-only email, payment and WhatsApp settings. The basic app can run before those integrations are connected.

### 3. Load optional local demo data

```bash
npm ci --prefix scripts
eval "$(supabase status -o env | sed 's/^/export /')"
SUPABASE_URL="$API_URL" SUPABASE_ANON_KEY="$ANON_KEY" SUPABASE_SERVICE_ROLE_KEY="$SERVICE_ROLE_KEY" npm run seed
```

The seed creates **Demo Beach Hotel**, six rooms, food and service examples, sample stays, and these users:

- `owner@demo.test`
- `frontdesk@demo.test`
- `housekeeping@demo.test`
- `kitchen@demo.test`

The script prints the demo password. `DEMO_PASSWORD` can override it when creating fresh demo users; rerunning the seed does not reset existing account passwords. If the demo business already has a property, the script skips seeding to avoid duplicates. Run this against local Supabase, not an operating hotel's database.

### 4. Enable integrations as needed

- **Email:** configure Resend SMTP in Supabase Auth for account confirmation and recovery. Team invitations separately use the hotel app's `RESEND_API_KEY` and `TEAM_EMAIL_FROM`.
- **WhatsApp:** configure Meta, HTTPS onboarding, webhooks, encrypted credentials and the scheduled `whatsapp-worker`. A local Next.js server alone does not deliver background messages.
- **Payments:** connect each hotel's own Razorpay account, configure signed webhooks and enable `payments-worker`. Test and Live modes are separated; use a dedicated hotel for synthetic Test Mode payments.
- **Documents:** hosted photo-only review rebuilds JPG/PNG uploads in the hotel app and requires staff approval. It needs no scanner server and is not an antivirus scan. Antivirus mode requires the separate scanner; PDFs are disabled in photo-only mode.

Detailed instructions: [local development](docs/local-development.md), [WhatsApp onboarding](docs/whatsapp-onboarding.md), [deployment](docs/vercel-deployment.md), [guest documents](docs/guest-tasks.md) and [online payments](docs/online-payments.md).

## Repository layout

```text
apps/web/                     Hotel workspace, admin portal and focused guest pages
apps/guest-portal/            Compatibility deployment for older guest links
apps/android/                 Native staff app with role-based daily workflows
supabase/migrations/          Schema, permissions and transactional workflows
supabase/functions/           Webhooks, guest APIs and scheduled cloud workers
supabase/tests/               pgTAP and concurrency checks
packages/                     Shared permissions, provider/security code and types
services/notification-worker/ Alternative continuous WhatsApp worker
services/channel-manager/    Channel connectivity worker and provider adapters
services/document-scanner/   Optional antivirus-mode document worker
scripts/                      Local demo seed and maintenance utilities
docs/                         Setup, feature behavior and integration guides
```

The Android app provides a role-based owner summary, native reservations and walk-ins, guest/stay editing, batch check-in/out, document review, task creation/assignment, housekeeping checklists, native food ordering with sizes and tax, kitchen progress, guest request creation/routing, billing and conversations. Advanced setup opens the web workspace. See its [build, role and testing guide](apps/android/README.md).

## Checks

Run database tests against local Supabase:

```bash
npm run db:test
npm run db:race
supabase test db supabase/tests/135_whatsapp_enquiry_bookings.test.sql supabase/tests/150_whatsapp_group_booking.test.sql
```

Build and run relevant application/provider checks:

```bash
npm --prefix apps/web run build
npm --prefix apps/web run test:reservations
npm --prefix apps/web run test:automations
npm --prefix apps/web run test:concierge
npm run test:payments
npm run test:whatsapp-setup
```

Additional suites are listed in each package's `package.json`. [CI](.github/workflows/ci.yml) covers database security/workflows, concurrency, application builds, behavior tests, workers, Android assembly/unit tests/lint and Edge Function type checks. Synthetic provider tests do not establish live message delivery, merchant connectivity or OTA approval.

## Deployment and provider status

Deploy the hotel app to Vercel with **Root Directory `apps/web`**, Node.js 22 and source files outside the app root enabled for shared packages. Configure the final HTTPS origin in `APP_URL`, Supabase Auth redirects and Meta's allowed domains. Keep an existing guest-domain deployment while previously shared links remain in use.

Database migrations, Edge Functions, secrets and scheduled workers are deployed separately; pushing to GitHub or building Next.js does not apply them. Follow the [Vercel deployment guide](docs/vercel-deployment.md) and inspect the target project's migration history before applying changes. Do not reset or reseed hosted data as a deployment step.

- **WhatsApp:** Embedded Signup and supported Coexistence flows are implemented. Onboarding independent hotels depends on Meta Tech Provider requirements, App Review/Advanced Access and each account's eligibility. Default template review and approval remain controlled by Meta.
- **Razorpay:** per-hotel Test/Live credential connections, verified collection/refund reconciliation, booking deposits and checkout links are implemented. Merchant setup is required. WhatsApp Pay, Razorpay Route and merchant partner OAuth onboarding are not implemented.
- **Channels:** the channel manager is **not a completed live OTA integration**. It has mock workflows, Agoda sandbox product/rate and limited reservation support, and Booking.com availability-only sandbox adapters. MakeMyTrip and other providers still require implementation/access. Provider approval, certification and operational validation remain necessary. See the [channel manager](docs/channel-manager.md) and [distribution roadmap](docs/distribution-roadmap.md).

## Platform admin and security

Create and confirm a separate account for platform administration. A trusted database administrator can grant access using the account's actual email:

```sql
insert into public.platform_admins (user_id)
select id from auth.users where email = 'your-admin@example.com'
on conflict do nothing;
```

Then sign in and open **`/admin`**. Granting the role does not create an account or set its password. Business owners close/archive their own properties; permanent hotel or business deletion uses the platform-admin workflow with its confirmation and operational blockers.

Tenant/property isolation is enforced in PostgreSQL using row-level security, scoped relationships and permission-checked functions. Guest links are reservation-scoped, expiring and revocable. Timestamps are stored in UTC and shown in the hotel's IANA timezone; financial calculations use decimal amounts, with gateway allocations in integer paise.

Keep service-role keys, Resend keys, Meta secrets, encryption keys and merchant credentials server-side. Never put them in `NEXT_PUBLIC_` variables, commit local environment files or publish private guest links. Use the app's `/privacy` and `/data-deletion` pages for its published privacy and deletion information.

## Feature guides

- [Operational workflows](docs/operational-flows.md)
- [Room pricing](docs/room-pricing.md)
- [Food menu and ordering](docs/food-menu.md)
- [Focused guest tasks and document review](docs/guest-tasks.md)
- [WhatsApp setup and transport](docs/whatsapp.md)
- [Separate WhatsApp product: extraction plan](docs/whatsapp-product-extraction.md)
- [WhatsApp campaigns](docs/whatsapp-campaigns.md)
- [Property closure and reopening](docs/property-lifecycle.md)

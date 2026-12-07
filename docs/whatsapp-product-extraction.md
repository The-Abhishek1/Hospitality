# Separate WhatsApp product: implementation boundary

The current messaging engine can be reused, but deploying only `whatsapp-worker` is not a standalone customer application. Today its ownership, permissions and contacts are tied to hotel properties, guest records and reservations.

A separate messaging app can share Hospitality's Supabase Auth login while giving each business its own workspace, staff permissions, sender, encrypted credentials, contacts, Inbox, templates, menus, campaigns and delivery history. Being signed into one app must not grant access to another customer's workspace.

## Reuse

- Embedded Signup and supported Coexistence, encrypted sender credentials, connection checks and reconnect/disconnect controls.
- Provider template submission/sync and rich template/media preparation.
- Inbox, staff replies, customer-service-window checks, opt-out and handoff handling.
- Durable outbound queue, retry/reconciliation, provider webhooks and campaign scheduling.
- The security and template packages under `packages/` and the shared WhatsApp transport code under `supabase/functions/_shared/`.

## Decouple before launch

1. Introduce business messaging workspaces and contacts without requiring rooms or reservations. Preserve explicit ownership and existing hotel isolation.
2. Add a signed event-ingestion API: workspace-scoped credentials, event names such as `appointment.confirmed` or `order.completed`, a stable external event ID, validated payloads and idempotency. Customers map supported fields to a template and activate a rule.
3. Support generic menu actions: send a template, open a configured HTTPS link, create a service ticket or hand off to an agent. Keep private hotel links and check-in/payment actions in the hotel adapter.
4. Put hotel event generation behind an adapter. Hotel journeys must retain their booking matching, document, room-readiness and settlement checks.
5. Provide a separate web deployment/navigation and product entitlements. Keep provider secrets on the server; split the worker deployment only after routing and credentials work independently of hotel tables.
6. Verify the new use cases and customer onboarding against the Meta app's approved permissions, disclosures and account eligibility before enabling production customers.

## First standalone release

Same email/password login; business workspace setup; connect WhatsApp; import contacts and record their messaging preferences; create/sync templates; configure menus and event rules; manage Inbox and scheduled campaigns. No rooms, reservations, folios or hotel-specific guest portal.

This document is an extraction plan. A generic standalone messaging product and its event-ingestion API have not been implemented by the invoice update.

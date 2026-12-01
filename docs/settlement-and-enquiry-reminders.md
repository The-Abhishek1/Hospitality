# Bill settlement, invoices and quiet enquiries

## Hotel billing

Open **Billing → a guest's bill**. The next step opens automatically; previous steps can be expanded for review.

1. **Review bill**: check the full booked room charge, food/services, adjustments and payments. Resolve unfinished food orders. Confirming posts all remaining booked room nights and records an explicit instruction to settle the final bill.
2. **Settle balance**: collect through the hotel's connected Razorpay account, or record money actually received through cash, UPI or bank transfer. A negative balance requires an actual refund, and a charge correction requires a separate credit. Pending online collections must be resolved before another collection is recorded.
3. **Invoice & WhatsApp**: final settlement automatically issues one immutable invoice. Ordinary advance payments do not close an ongoing stay. Verified checkout payments also initiate final settlement. Repeated payment callbacks and invoice attempts reuse existing records.
4. **Checkout**: reception or the guest explicitly confirms departure. Payment and invoice creation do not silently check out a guest. Existing document, room and role checks still apply; checkout queues housekeeping.

After invoicing, refunds preserve the original invoice and create matching credit notes. Process Razorpay refunds through the hotel's Razorpay dashboard; verified provider updates record the refund and its credit note. The app's manual refund form is for money already refunded outside the gateway.

## Automatic invoice delivery

Invoice delivery uses the existing **Invoice issued** event and the hotel's messaging switch, event rule, verified guest permission and human-handling settings.

- Within the guest's current 24-hour reply window, the worker attaches a PDF generated from the issued invoice snapshot.
- Outside that window, a ready approved invoice template sends the secure bill link. The bill page includes the invoice and PDF download. This release does not add document-header templates.
- Delivery status and any blocking reason appear in step 3. Retry reuses the same invoice and, for a definite rejection, the same failed message. Accepted, queued and uncertain provider outcomes cannot be duplicated with Retry.
- Dedicated invoice links expire after seven days and expose only that issued invoice. They cannot open another invoice, guest documents, food ordering or other stay tasks. Existing valid stay links can also open their own issued invoice.
- PDF rendering runs in the web app; there is no additional PDF server. Bundled fonts support Latin text, Devanagari and Kannada. Unsupported scripts retain the original text in the secure HTML invoice and can use browser printing; they are not silently replaced in PDFs.

Provider acceptance and actual delivery still depend on Meta, the connected sender and the worker. An invoice shown in the app is not proof that WhatsApp delivered it.

## Quiet room enquiries

In **WhatsApp → Setup → Bookings from WhatsApp → Enquiry reminder**, choose On/Off, a delay of 15–180 minutes (default 30) and the message. `{{hotel_name}}` inserts the property name.

Only a real booking conversation or room enquiry schedules a reminder; **Hi** alone does not. The guest receives at most one reminder for that enquiry, with **Continue booking**, **Ask reception** and **No thanks** buttons. Continuing checks current availability and prices again.

A reply postpones a pending reminder and invalidates an already queued one. Booking, awaiting payment, cancellation, STOP, human handling, disconnection, disabled messaging and expiry of the 24-hour window stop delivery. No old conversations are backfilled when the feature is deployed.

## Missed arrivals

Reservations shows a missed-arrivals panel in both calendar and list views, including confirmed stays whose dates have left the visible calendar. It lists the first 20, with a link to all results. Visible late bookings also carry an amber warning. Review the guest and dates before marking no-show or cancelling; the dashboard does not automatically release their rooms.

## Deployment

Apply migrations 151–153, then deploy the web app and the document-capable WhatsApp worker. Migration 153 keeps PDF delivery off during rollout, preserving approved-template delivery. After both deployments are healthy, enable PDFs through the service-only `configure_invoice_pdf_delivery(true)` RPC. Set it to `false` to revert to approved-template delivery without disabling other hotel messages.

Both the cloud and continuous workers dispatch quiet-enquiry reminders only when `WHATSAPP_AUTOMATIONS_ENABLED=true`. Keep the worker's `GUEST_PORTAL_URL` pointed at the deployed hotel app that serves the invoice PDF route.

## Validation

Local pgTAP suites 151–152 cover quiet-enquiry eligibility, cancellation and deduplication, calendar isolation, settlement intent, invoice idempotency, PDF capability isolation, rollout gating, reply-window fallback and retry safety. Suite 114 covers verified gateway refund credit notes. Worker and PDF behavior tests cover attachment transport, automation flags, multilingual text and pagination. Local browser checks exercise review → cash collection → invoice download → checkout, including mobile layout.

The Android role redesign remains a proposal; this change does not implement it.

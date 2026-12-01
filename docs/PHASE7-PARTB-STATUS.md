# Phase 7 Part B: reminders and notifications (status)

All of Part B is mine: the notification service, its channels, tracked dates and reminders, preferences, and moving
earlier phases onto `publish()`. Migration: V53.

## The service

- `NotificationService.publish(Event)` is the one way to tell members something. It needs the caller's transaction.
  - An event carries: type (from the catalogue), organisation, recipients (membership ids), title, body, and
    optionally the entity, link, branch, dedupe key (`once`), urgency, and extra channels (`plus`).
  - It writes one in-app row per recipient. A dedupe key makes a second publish of the same thing do nothing.
  - It queues email and SMS deliveries. They are sent after the commit, and every 30 seconds by `DeliveryWorker`.
- Channels per member and type:
  - The member's choice, else the type's defaults.
  - Mandatory types (security notices) always keep their defaults.
  - A reminder rule's extra channels for custodians widen the defaults only; they never override a member's own
    choice.
- Digest (07:30 Accra):
  - Low-urgency digestible types are emailed once a day.
  - Items are grouped by type, then branch.
  - In-app rows appear at once.
- Quiet hours (the member's, else the organisation's) hold SMS until they end, unless the notice is critical. Retries
  of a failed SMS respect them too.
- SMS:
  - Only to a member who opted in at their verified number. Consent and the number are checked again just before each
    send, so an opt-out, an admin's resend or a changed phone never reaches the old number.
  - Each SMS counts once against the monthly allowance (retries are not counted again). Past the allowance, or with no
    gateway, the delivery falls back to email, and the Owner and Admins are told once that month.
- Retries: after 1, 5 and 30 minutes, then 2 and 6 hours; then FAILED. Admins can resend from the delivery log.
- Workers:
  - A claim leases a batch for 10 minutes, and a run stops sending after 6 minutes, so a slow provider never makes two
    runs send the same row.
  - A failing organisation does not hold up the others.
- Provider reports (`POST /webhooks/{channel}/{provider}`, public):
  - The body must carry an HMAC-SHA256 signature, using that channel's secret; an unset secret answers 404.
  - A report only moves a SENT delivery forward (to DELIVERED or FAILED) of its own channel. A replayed or late
    report never undoes DELIVERED.
  - SMS reports can be matched only once a gateway returns message ids (`SmsSender.sendTracked`). No gateway is
    chosen yet.

Still sent directly, by design: sign-in codes, invitations and security notices. They must not wait for a queue or
a digest, and they go to people who may not be members yet.

## Reminders

- Tracked dates are refreshed nightly (06:00) and at once when tracking changes. They come from:
  - asset date fields marked tracked (`field_definition.tracked`);
  - service contract end dates;
  - preventive due dates (only when a `preventive` rule exists).
- Rules (`reminder_rule`), by kind and category:
  - The nearest category's rule wins, then the kind's, then `*`, then the default.
  - The default reminds 60, 30, 7 and 0 days before, then weekly while overdue, telling the custodian and the branch
    managers. It escalates to the branch managers after 7 days and to Admins after 14.
- Who hears: only people who reach the date's branch (a contract's: the branches it names) and sector. Roles and
  named people in a rule are filtered by that reach.
- Renewing records the new date on the asset field or the contract, with evidence. Preventive dates move only when
  the work is done.
- Each reminder is keyed by date, step and due date, so a run twice makes it once and a new due date starts afresh.

## Moved onto publish()

- Maintenance notices: work orders, faults, low parts, contracts.
- Transfer notices.
- Movement overdue.
- Check-out overdue.

## Endpoints

| Method | Path | Permission | What |
|---|---|---|---|
| GET | /notifications | signed in | The bell list (unread filter), paged. |
| GET | /notifications/unread-count | signed in | The badge. |
| POST | /notifications/{id}/read, /notifications/read-all | signed in | Mark read. |
| GET, PUT | /me/notification-preferences | signed in | Per type: channels and digest; general digest and quiet hours. Mandatory types refuse to drop a default (409 `TYPE_MANDATORY`). |
| POST, DELETE | /me/sms-consent | signed in | Opt in at the verified phone; opt out (queued texts fail). |
| GET, PUT | /organisation/notification-settings | NOTIFICATION_SETTINGS | Sender name, reply-to, sign-off, quiet hours; the allowance and this month's use. |
| GET | /organisation/deliveries | NOTIFICATION_SETTINGS | Delivery log, by status and channel. |
| POST | /organisation/deliveries/{id}/resend | NOTIFICATION_SETTINGS | Queue a FAILED delivery again (409 `DELIVERY_NOT_FAILED`). |
| POST | /webhooks/{channel}/{provider} | none (signed body) | Provider delivery reports. |
| GET | /tracked-dates | ASSET_VIEW | Renewals page: dates in reach up to `to` (90 days by default), overdue included. Filters: from, branchId, kind, sector. |
| POST | /tracked-dates/{id}/renew | REMINDER_MANAGE | New due date plus evidence files. |
| GET, POST | /organisation/reminder-rules | REMINDER_MANAGE | Rules (POST takes an Idempotency-Key). |
| PATCH | /organisation/reminder-rules/{id} | REMINDER_MANAGE | Change or switch off a rule. |
| GET | /organisation/tracked-fields | REMINDER_MANAGE | The organisation's date fields and whether each is tracked. |
| PUT | /organisation/tracked-fields/{fieldId} | REMINDER_MANAGE | Track or stop tracking (audited). |

## Known limits

- Delivery is at least once. A crash between a provider accepting a message and the row being recorded sends it
  again after the lease.
- Provider report signatures carry no timestamp. Replays cannot undo a delivered state, but a replayed FAILED for a
  delivery still SENT is accepted.

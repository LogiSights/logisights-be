# Architecture

How `logisights-FE` and `logisights-be` fit together, and where the external providers sit.

## System diagram

```mermaid
flowchart LR
    subgraph Client
        FE["logisights-FE\n(Next.js, 4 role dashboards)"]
    end

    subgraph Backend["logisights-be (Quarkus)"]
        AUTH[auth]
        PARCEL[parcel]
        DRIVER[driver]
        PICKUP[pickup]
        PAYMENT[payment]
        ADMIN[admin]
        NOTIF[notification]
    end

    DB[(PostgreSQL\nlogisights)]
    RESEND[[Resend\ntransactional email]]
    MPESA[[Safaricom Daraja\nM-Pesa]]
    AT[["Africa's Talking\nSMS, off by default"]]

    FE -->|"JWT bearer, REST/JSON"| AUTH
    FE --> PARCEL
    FE --> DRIVER
    FE --> PICKUP
    FE --> PAYMENT
    FE --> ADMIN

    AUTH --> DB
    PARCEL --> DB
    DRIVER --> DB
    PICKUP --> DB
    PAYMENT --> DB
    ADMIN --> DB

    AUTH --> NOTIF
    PARCEL --> NOTIF
    PAYMENT --> NOTIF
    PICKUP --> NOTIF
    ADMIN --> NOTIF
    NOTIF --> RESEND
    NOTIF -.-> AT
    PARCEL -.->|"in the background"| ML[[Prediction service\nLogiSight repo]]

    PAYMENT -->|"STK push"| MPESA
    MPESA -->|"callback webhook"| PAYMENT
```

## Request flow: booking a parcel and paying for it

```mermaid
sequenceDiagram
    participant Sender as Sender (FE)
    participant API as parcel module
    participant Pay as payment module
    participant Daraja as M-Pesa Daraja
    participant Mail as notification module

    Sender->>API: POST /parcels (book)
    API->>API: PricingService computes cost server-side
    API-->>Sender: 201, trackingId, cost
    API->>Mail: booking confirmation email

    Sender->>Pay: POST /payments/mpesa/stk-push
    Pay->>Pay: verify sender owns the parcel
    Pay->>Daraja: STK push request
    Daraja-->>Sender: M-Pesa prompt on phone
    Daraja->>Pay: POST /payments/mpesa/callback/{secret}
    Pay->>Pay: cross-check callback amount against stored payment
    Pay->>API: mark parcel paid (delivery status unchanged)
    Pay->>Mail: payment confirmation email
    API->>Mail: tell the recipient, with the PIN and tracking link
```

## Parcel lifecycle

```mermaid
stateDiagram-v2
    [*] --> PENDING: booked
    PENDING --> COLLECTED: ready, driver assigned
    COLLECTED --> IN_TRANSIT
    COLLECTED --> OUT_FOR_DELIVERY
    COLLECTED --> READY_FOR_PICKUP: agent checks in
    IN_TRANSIT --> OUT_FOR_DELIVERY
    IN_TRANSIT --> ARRIVED: home delivery in another city
    ARRIVED --> OUT_FOR_DELIVERY: taken over by a driver there
    IN_TRANSIT --> READY_FOR_PICKUP: agent checks in
    OUT_FOR_DELIVERY --> DELIVERED: driver enters PIN
    OUT_FOR_DELIVERY --> READY_FOR_PICKUP: agent checks in
    READY_FOR_PICKUP --> DELIVERED: agent enters PIN
    FAILED --> IN_TRANSIT: retry
    FAILED --> OUT_FOR_DELIVERY: retry
    DELIVERED --> [*]
```

Any status except `DELIVERED` can become `FAILED`, with a reason. The allowed moves live in `common/ParcelStatus.next()` and every change goes through `ParcelService.changeStatus`, with the parcel row locked. Payment is separate from delivery status: `parcels.paid_at` is set once, when the delivery fee is confirmed. A parcel can be collected from `parcels.ready_at`: when the sender has paid, or at booking when the recipient pays.

## Why these boundaries

- **Modular monolith, not microservices.** One small team, one deployable, and the domain objects (`parcels`, `users`, `payments`) reference each other constantly; splitting them into services now would mean cross-service transactions for no operational benefit yet.
- **Auth: self-issued JWT via `smallrye-jwt`, not Keycloak.** A sibling project uses Keycloak, but that's a heavier fit for its case. Logisights has only 4 fixed roles (SENDER/DRIVER/PICKUP/ADMIN) and no SSO/enterprise-IdP requirement, so a Keycloak container plus realm/theme config would be overhead without payoff. Roles are carried as a JWT `groups` claim; `@RolesAllowed` on resources enforces them.
- **Email: Resend**, called via a thin typed REST client (`notification/client/ResendApi.java`) since Resend has no official Java SDK. Templates are Qute (`src/main/resources/templates/notification/`), with a shared base layout with header/footer partials, a dark-mode `prefers-color-scheme` CSS block, and a single `MailSender` interface so callers never talk to Resend directly.
- **Payments: M-Pesa (Safaricom Daraja)**, isolated entirely inside the `payment` package. Nothing outside that package knows Daraja-specific request/response shapes, so a second provider could be added later without touching `parcel` or `auth`.
- **M-Pesa callbacks are proven by a secret in the path**, since Daraja cannot send a token. The amount is checked against the stored payment, and only a `PENDING` payment can change, so a repeated callback does nothing.
- **`mpesa.mode=simulated`** (the dev and test default) approves payments without M-Pesa, through the same callback code. The app refuses to start with it in production.
- **Suspension takes effect at once.** `ActiveUserFilter` checks the account on every signed-in request, because a token alone stays valid until it expires.
- **New drivers and pickup agents wait for an admin.** They register as `PENDING` and cannot sign in until an admin approves them, because they handle other people's parcels. Accounts from before this rule stayed active.
- **Ready parcels are assigned to drivers automatically.** `dispatch` picks an online driver who collects in the parcel's origin city and has fewer than `dispatch.max-open-parcels` open. The fewest open parcels wins, then the longest wait since the last one. It runs when a parcel becomes ready, when a driver comes online, and on a timer. The parcel and the city's drivers are locked while choosing, so two runs cannot overfill a driver. An admin can switch it off, and can always choose another driver before collection. Suspending a driver releases the parcels they have not collected.
- **A parcel has to be collected in time.** After `dispatch.collect-within` (two hours) it is taken back, its driver goes offline, and another driver in the city gets it. When nobody is free, admins are told. The same limit applies to taking over a parcel that has arrived.
- **A home delivery in another city changes drivers there.** The first driver marks it `ARRIVED`, `dispatch` offers it to a driver based in that city (`parcels.next_driver_id`), and it becomes theirs when they confirm they have it. The first driver keeps responsibility until then. An admin can let the first driver finish the trip instead. At a pickup point the agent takes over, so no second driver is needed.
- **Drivers are paid per part of a trip**: `driver.earnings-per-long-trip-kes` for driving between cities and `driver.earnings-per-delivery-kes` for the delivery to the door. The database allows each part once per parcel.
- **Cash on delivery.** The recipient can owe the delivery fee, the price of the goods, or both. The parcel cannot become `DELIVERED` until that is recorded, not even by an admin. Cash is recorded in the same transaction as the PIN, after the PIN checks out. An M-Pesa prompt to the recipient is recorded when its callback arrives.
- **The ledger is only added to** (`cash`, `ledger_entries`). Cash a driver or agent took and goods money owed to a sender are each settled by a second entry for the same parcel, which the database allows once. Admins confirm cash handed in and record payouts with the exact amount, which is refused if the balance has changed. Goods money can be paid out only after its cash was handed in. The system records payouts and never sends money.
- **Drivers have a cash limit** (`cod.cash-limit-kes`). Automatic assignment counts the cash they hold plus what they will be paid at the door. A driver without other cash can take one larger parcel. An admin can still assign more.
- **Pickup agents are limited to their own points**, through `pickup_points.staff_user_id`. Drivers see only parcels assigned to them. Anything else answers 404, the same as a wrong tracking ID.
- **A delivery needs the recipient's PIN.** Drivers and pickup agents must enter it, and five wrong tries lock it for 15 minutes. Only the sender can read it (`GET /parcels/{trackingId}/pin`), and it is sent to the recipient. It is never in a response staff can see. An admin can complete a delivery without it, with a reason that goes into the history.
- **Recipients have no account**, so `GET /public/track/{trackingId}` is open to anyone. It returns status, cities and times only, and is limited per visitor address. The website passes on visitor addresses, which are believed only from `TRUSTED_PROXIES`.
- **The inbox** (`notification/inbox`) is for people with an account. Each message is saved in the same transaction as the change it describes, links to the page about it, and is deleted after 90 days. `ACTION` means the person has something to do. Texts live in `InboxService`, so callers only say what happened.
- **SMS sits behind `SmsSender`**, chosen by `sms.provider`. `log` is the default and sends nothing. `africastalking` needs an account, and the app refuses to start without one. Recipients are first contacted after payment, or after collection when they pay themselves, so a free booking cannot be used to message strangers.
- **Predictions are advice.** `intelligence` asks the prediction service in the background: an unusual booking check after booking, and a delivery estimate once the parcel is ready, because it cannot move before that. Calls stop after two seconds. Without an answer the parcel has no estimate and nothing else changes. Flags are for an admin to review and never hold a parcel up. Only parcel details go to the service, no names, contacts or addresses.
- **Pricing is server-authoritative**: `parcel/service/PricingService.java` is the only place a cost is computed. It adds a base, an amount per kilogram and, between towns, an amount per road kilometre with a minimum. The minimum keeps the lightest parcel above what both drivers are paid, which a test checks for every route. `GET /public/prices` gives the website the same numbers, so it can show a price without its own copy of the rules.
- **Towns are a fixed list** (`common/ParcelCity`). Adding one needs its road in `common/RoadNetwork`, a migration for the city checks, and the same road in the prediction service (`Logisight/product/towns.py`), which gives no estimate for a town it was not trained on.
- **`payment`, `notification` and `intelligence` are the only modules that talk to the outside world.** Daraja, Resend and Africa's Talking specifics stay inside those two packages so a second payment or email provider could be added without touching `parcel`, `auth`, or `admin`.
- **The frontend never talks to Postgres, Resend, or Daraja directly.** Everything goes through the Quarkus REST API, which is also where authorization (`@RolesAllowed`, ownership checks) and pricing integrity live, since the frontend is untrusted input.

## Module layout

Each module follows `resource` (JAX-RS) then `service` (business logic, `@Transactional` boundary) then `repository` (Panache) then `entity`. DTOs (records) sit at the resource boundary; entities never leak into JSON responses.

| Package | Owns | Notes |
|---|---|---|
| `auth` | `users`, `email_verification_tokens`, `password_reset_tokens` | Register/login/verify/reset. Tokens are stored as SHA-256 hashes only (`auth/service/TokenGenerator.java`); the raw token is emailed once. |
| `parcel` | `parcels`, `parcel_status_history` | Booking, tracking, status transitions, pricing. |
| `driver` | `driver_earnings` | Delivery task list (reuses `ParcelService`), earnings summary. |
| `dispatch` | `dispatch_settings` | Gives waiting parcels to drivers, and the switch for it. |
| `pickup` | `pickup_points`, `pickup_inventory`, `pickup_activity_log` | Pickup-point inventory plus check-in/check-out log. |
| `payment` | `payments` | M-Pesa STK push plus callback webhook, for the sender's fee and for what the recipient owes. |
| `cash` | `ledger_entries` | Cash held by drivers and agents, and money owed to senders for goods. |
| `notification` | `notifications` | Resend email client, Qute templates, SMS providers, and `RecipientNotifier` for messages to recipients. |
| `intelligence` | `parcel_anomalies` | Prediction service client, flags for admins, and the export of finished deliveries for retraining. |
| `tracking` | (none) | Public tracking lookup and its rate limit. |
| `admin` | (none) | User management plus analytics endpoints. All stats are live SQL aggregates over the tables above (`admin/service/AdminService.java`), not separately stored. |
| `common` | (none) | Shared enums (`UserRole`, `ParcelStatus`, ...) and `ApiException`/`ApiExceptionMapper` for consistent JSON error bodies. |

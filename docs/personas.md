# Personas, Scenarios and User Stories

This document describes who uses EcoDelivery, how they use it, and the user stories the platform
implements. It comes from the *Personas and User Stories* working document. Where the two differ,
the acceptance criteria below follow the current implementation in `ProjX/backend`.

## 1. System actors

| Actor | Role in the code | Responsibilities |
| :--- | :--- | :--- |
| **Fleet Operator (Provider)** | `OPERATOR` | Fleet lifecycle, bike registration, hub provisioning, telemetry monitoring, maintenance dispatching and availability. |
| **Field Maintenance Technician** | `TECHNICIAN` | Physical repairs, battery swaps and sensor diagnostics in assigned hub zones, driven by maintenance tickets in the web application. |
| **Institutional Client Manager** | `COMPANY_MANAGER` | Uses the client backoffice to set usage rules and courier eligibility for their company and to monitor KPIs and SLA compliance. |
| **Courier (End User)** | `COURIER` | Uses the web application to find, reserve, unlock and return e-bikes at hubs during delivery shifts. |
| **Platform Administrator** | `ADMIN` | System setup, onboarding of client companies, user accounts and role assignment, security and global configuration. |

## 2. Personas

There is one persona for each main actor: courier, fleet operator, field technician and
institutional client manager. The platform administrator has no persona; their work is described
in [Scenario E](#scenario-e--system-administration-and-institutional-onboarding).

### Persona 1: Alex Ramos, Last-Mile Delivery Courier

<img src="images/personas/alex-ramos-courier.jpg" alt="Alex Ramos" width="220">

- **Background:** 24-year-old full-time courier at a partner logistics firm. Relies on e-bikes for daily delivery shifts in dense urban areas.
- **Objectives:** Quickly find a charged e-bike near where the shift starts, lose as little time as possible, and unlock and lock bikes without friction during busy shifts.
- **Motivation:** Complete as many deliveries per shift as possible without running into unreported defects or being locked out by a low battery.

### Persona 2: Sofia Mendes, Fleet Operations Manager (Provider)

<img src="images/personas/sofia-mendes-fleet-operator.jpg" alt="Sofia Mendes" width="220">

- **Background:** 34-year-old logistics supervisor managing a regional e-bike fleet across several urban hubs.
- **Objectives:** Keep fleet availability high, watch the health of every asset through telemetry, dispatch technicians fast and meet client SLAs.
- **Motivation:** Avoid uncoordinated maintenance, stop hardware failures from going untracked and get the most out of the fleet.

### Persona 3: Daniel Oliveira, Field Maintenance Technician

<img src="images/personas/daniel-oliveira-technician.jpg" alt="Daniel Oliveira" width="220">

- **Background:** 29-year-old field service technician responsible for upkeep, diagnostics and repairs in the assigned hub zones.
- **Objectives:** Receive, carry out and close assigned work orders in the web interface, swap depleted batteries and repair defects within the SLA.
- **Motivation:** Make diagnostic reporting simple, keep fleet management informed and keep as many bikes in service as possible.

### Persona 4: Carlos Silva, Logistics Operations Director (Institutional Client)

<img src="images/personas/carlos-silva-client-manager.jpg" alt="Carlos Silva" width="220">

- **Background:** 42-year-old executive managing how a large third-party delivery company allocates bikes to its couriers.
- **Objectives:** Control transport costs, enforce company usage policies, make sure couriers can get a bike when they need one, and track contract compliance.
- **Motivation:** See fleet performance indicators in full, stop usage outside shift hours and enforce the contract with figures he can act on.

## 3. Usage scenarios

### Scenario A: Courier shift start and vehicle checkout

Before his shift, Alex opens the EcoDelivery web application and searches for hubs near an address.
For the hub he picks, the app lists only the bikes he can book now: they meet the minimum battery
level (20 %), report no fault, and are allowed by his company's policy. The bike with the most
battery is listed first. Alex places a reservation, which holds the bike for 15 minutes. At the hub
he starts the session from the app. The platform checks that he is eligible:

- he belongs to a registered company;
- he has no other active reservation;
- his unpaid charges are below the debt limit;
- the time is inside his company's usage window.

It then charges the security deposit, unlocks the bike and starts the session.

### Scenario B: Automated fault detection and telemetry ingestion

During a trip, an e-bike reports a sensor fault and a low battery. Its telemetry reaches the
backend, which updates the bike's state. Sofia sees *hardware fault* and *low battery* alerts in
the operator overview. She opens a high-priority maintenance ticket with a target resolution time
and assigns it to a technician. Opening the ticket automatically puts the bike in `MAINTENANCE`, so
couriers can no longer reserve it.

### Scenario C: Institutional governance and analytics review

At the end of the billing cycle, Carlos opens the client backoffice. His KPI dashboard shows fleet
utilisation and availability, uses per day, average repair time and maintenance SLA compliance,
along with the platform's API latency, error rate and telemetry lag. He finds too much
out-of-hours use. He shortens the maximum usage duration and sets a usage window for his couriers.
The new rules apply to every reservation and session from then on.

### Scenario D: Field maintenance execution and work order processing

Daniel logs in and sees the tickets assigned to him, most urgent SLA first. He picks a bike that
needs maintenance at a hub and reads the reported fault. At the hub he starts work on the ticket.
He inspects the bike, swaps its depleted battery and makes the repairs. He then records the
intervention: what he did, any parts replaced, the battery level, and whether the fault is cleared.
Then he completes the ticket.

The platform checks whether the bike can go back into service. It must have:

- no other open tickets;
- no unresolved fault;
- a battery level at or above the minimum;
- an active administrative state.

If all of these hold, the bike becomes `AVAILABLE`. Otherwise it stays in maintenance and the
platform lists what is still blocking it.

### Scenario E: System administration and institutional onboarding

When a new delivery company joins EcoDelivery, the Platform Administrator registers it and creates
its first user accounts. The administrator gives each account a role and links company managers to
their company and couriers to their courier record. Each user can then reach only what their role
allows. From that point the company's client manager can log in, set the usage policy and monitor
fleet performance.

## 4. User stories

The acceptance criteria describe the behaviour currently implemented. The business rules (BR) and
decisions (DEC) they cite are listed in [`AGENTS.md`](../AGENTS.md).

### Epic 1 (ECO-5): Fleet and Hub Management

#### US01: Hub & Vehicle Inventory Management (High)

> **As a** fleet operator, **I want to** register new e-bikes and set the coordinates and capacity of hubs, **so that** new assets and service locations become part of daily operations.

**Acceptance criteria**
- The operator defines each hub's name, address, GPS coordinates, geofence radius and maximum vehicle capacity.
- The operator registers e-bikes with a unique serial number, model, cargo capacity and battery level, and assigns them to a hub.
- Every hub and bike that is provisioned, updated, moved or deactivated is recorded immediately in the inventory audit log (`/api/inventory/logs`).

#### US02: Vehicle Status Override & Availability Control (High)

> **As a** fleet operator, **I want to** change an e-bike's state by hand (`AVAILABLE`, `MAINTENANCE`, `RETIRED`) and activate or deactivate it, **so that** damaged or decommissioned bikes cannot be found or booked by couriers.

**Acceptance criteria**
- A bike that is inactive, in `MAINTENANCE` or `RETIRED` no longer appears among the bookable bikes of its hub (BR2).
- Taking a bike out of service cancels its pending reservations that have not started.
- Every change of state is recorded in the bike's history and in the inventory log.

### Epic 2 (ECO-6): Maintenance and Operations

#### US03: Maintenance Ticket Generation & Assignment (High)

> **As a** fleet operator, **I want to** create repair work orders with a target SLA and assign them to field technicians, **so that** reported defects and battery swaps are resolved systematically.

**Acceptance criteria**
- A ticket records the bike, description, defect category (battery, sensor, brakes, tyres, frame, electronics, other), priority and assigned technician.
- The SLA deadline is the requested target resolution time or, if none is given, the default for the priority: high 4 h, medium 24 h, low 72 h.
- Opening a ticket puts the bike in `MAINTENANCE`. A retired bike cannot get a ticket.
- The operator assigns a ticket to a technician account; tickets can be reassigned until they are closed. Assigned tickets appear on that technician's dashboard.

#### US04: Field Service Work Order Execution (High)

> **As a** maintenance technician, **I want to** view, carry out and complete my assigned tickets in the web interface, **so that** repaired bikes are checked and returned to service.

**Acceptance criteria**
- The technician dashboard lists the technician's tickets ordered by SLA deadline.
- Only the assigned technician can start a ticket (`ASSIGNED → IN_PROGRESS`) and complete it (`→ CLOSED`), recording the resolution, parts replaced, measured battery level and whether the fault is cleared.
- On completion the bike returns to `AVAILABLE` only if nothing still blocks it (BR6): no other open ticket, no active session, no unresolved fault, administratively active, and battery at or above the minimum. Otherwise it stays in `MAINTENANCE` and the blocking reasons are returned.

### Epic 3 (ECO-7): Telemetry and Monitoring

#### US05: Telemetry Ingestion & Fault Alerting (High)

> **As a** fleet operator, **I want to** see low-battery and hardware-fault alerts in the operator overview, **so that** bikes needing attention are spotted quickly.

**Acceptance criteria**
- Bikes send periodic telemetry (battery level, lock state, fault flag, timestamp) to the telemetry endpoint, authenticated with a telemetry API key. Invalid readings are rejected.
- Each valid reading updates the bike's battery, lock state, fault flag and last telemetry time.
- The operator overview shows a *low battery* alert for every bike below the minimum battery level and a *hardware fault* alert for every bike reporting a fault.

#### US06: Fleet Operational Dashboard (Medium)

> **As a** fleet operator, **I want to** see live fleet metrics and a summary of open tickets, **so that** availability and operations are monitored in one place.

**Acceptance criteria**
- The operator console combines the fleet status (bikes per state, bookable and inactive bikes, active rentals, tickets per state), the open maintenance queue with SLA breaches, and the telemetry alerts, and refreshes them.

#### US07: Institutional KPI & SLA Performance Monitoring (Medium)

> **As an** institutional client manager, **I want to** monitor fleet utilisation, availability and maintenance performance, **so that** I can judge service quality and check SLA compliance.

**Acceptance criteria**
- For a chosen period (by default the last 30 days), the client dashboard shows:
  - fleet utilisation;
  - availability;
  - number of uses per day;
  - average repair time;
  - maintenance tickets that met or breached their SLA;
  - the company's usage fees, overtime penalties and amount owed.
- It also shows the platform's API latency (mean and p95), error rate and telemetry lag.
- A manager sees only their own company's dashboard.

### Epic 4 (ECO-8): Reservation and Usage

#### US08: Hub Search & Availability Discovery (High)

> **As a** courier, **I want to** see e-bike availability at nearby hubs in the web interface, filtered by the battery threshold, **so that** I can find a suitable bike for my next shift.

**Acceptance criteria**
- The courier searches hubs within a radius of an address. Addresses are geocoded through a geocoding port backed by Nominatim, and results are sorted nearest first.
- For a hub, the app lists the bikes that can be booked now: available, active, fault-free and at or above the minimum battery level. The highest battery is listed first, and the list also respects the courier's company eligibility rules.

#### US09: Vehicle Reservation (High)

> **As a** courier, **I want to** put a temporary hold on an available e-bike, **so that** it is still there when I reach the hub.

**Acceptance criteria**
- A reservation locks the bike in `RESERVED` for the configured hold window (`hold-duration`, 15 minutes by default).
- If the session is not started in time, a scheduled job marks the reservation `EXPIRED` and the bike returns to `AVAILABLE`.
- The courier can cancel the reservation before it starts.
- A reservation is refused if the courier already has an active reservation or session (DEC-4), if it overlaps another reservation of the same bike (BR3), or if the bike is not eligible (BR1, BR2, PROP-2).

#### US10: Vehicle Unlock & Session Start (High)

> **As a** courier, **I want to** start a usage session with an available bike or one I reserved, **so that** I can start riding.

**Acceptance criteria**
- A courier can start a session from their own reservation, within the start window around its planned time (DEC-5, ±15 min), or use an available bike immediately.
- Before the session starts, the system checks:
  - the courier belongs to a registered company (BR7);
  - the courier has no other active session (DEC-4);
  - the courier's debt is below the limit (DEC-33);
  - the company's usage window and vehicle-type eligibility allow it (US13);
  - the bike is active and not in maintenance or retired;
  - the bike has no fault, at least 20 % battery, and is parked at a hub.
- When required, the security deposit is charged first (US15).
- On success the bike is unlocked, its state becomes `IN_USE` and the start time is recorded.
- Invalid or unauthorised attempts are rejected and the bike's state is left unchanged.

#### US11: Geofenced Return & Lock Engagement (High)

> **As a** courier, **I want to** return a bike at an authorised hub and end my usage session, **so that** the bike is registered as returned and my usage time is recorded.

**Acceptance criteria**
- The courier ends their active session at a hub. Hubs can also report a docked bike themselves.
- The return time, return hub and usage duration are recorded. The bike is locked, parked at that hub and set back to `AVAILABLE`; a bike sent to maintenance during the session stays in `MAINTENANCE`.
- A return is rejected when there is no active session or the hub is full.
- When a GPS position is sent, it must be inside the hub's geofence. Requiring the position from couriers is a configuration option (`require-courier-return-position`).
- On return, the usage fee and any overtime penalty are charged and the deposit is refunded.

#### US12: Usage History & Fee Reporting (Medium)

> **As a** courier, **I want to** look back at my past trips and an itemised list of my fees, **so that** I can check my shift activity, trip durations and charges.

**Acceptance criteria**
- The history covers a date range, by default the last 6 months (DEC-39). Each trip shows its timestamps, start and end hubs, bike, duration, usage fee and penalties.
- The current session in use is shown separately. The history also shows the amount owed and whether it blocks new reservations.
- The history can be exported as CSV or PDF.
- A company manager can see only their own company's couriers (DEC-43).

#### US13: Configurable Usage Policy Governance (High)

> **As an** institutional client manager, **I want to** set usage limits and eligibility rules for my company, **so that** fleet use follows my organisation's policies.

**Acceptance criteria**
- The manager can set, for their own company:
  - maximum usage duration;
  - deposit amount;
  - overtime rate per minute;
  - maximum active reservations per courier;
  - a usage time window;
  - which couriers may use each vehicle type (bike model).
- Any limit that is left unset falls back to the platform default (`ecodelivery.policy.*`).
- The rules are checked before reservations and sessions; attempts outside the usage window or by ineligible couriers are refused. Going over the usage limit is billed through the overtime penalty (US16).
- Couriers can read the policy in force for them (`/api/couriers/{id}/policy`).

### Epic 5 (ECO-9): Administration and Payments

#### US14: System Authentication & User Account Provisioning (High)

> **As a** platform administrator, **I want to** manage user accounts, authentication and role assignment securely, **so that** each organisation's access is kept separate and security rules are enforced.

**Acceptance criteria**
- Users log in with email and password and receive a JWT access token, valid for 30 minutes by default. Passwords are stored hashed.
- The administrator creates, lists and updates accounts and assigns one of the roles: `ADMIN`, `OPERATOR`, `TECHNICIAN`, `COMPANY_MANAGER` or `COURIER`. Managers are linked to a company and couriers to a courier record.
- Every endpoint is restricted by role (RBAC), and managers and couriers can reach only their own company's or their own data.
- The first administrator is created from configuration. Demo accounts for each role can be seeded optionally.

#### US15: Credit Account Management & Deposit Funding (High)

> **As a** courier, **I want to** pay the required security deposit before using a bike, **so that** I can start my session in line with the applicable financial rules.

**Acceptance criteria**
- When a deposit is required (BR8; the amount comes from the company policy or the platform default), it is charged through the payment gateway port before the session starts.
- Every deposit transaction, approved or declined, is recorded with its courier and reservation. If the deposit fails, the session does not start.
- The deposit is refunded when the bike is returned.
- All transactions appear in the courier's charge history.

#### US16: Automated Overtime Surcharge Processing (High)

> **As an** institutional client manager, **I want** the platform to calculate and charge penalties when usage goes over the allowed time, **so that** my organisation's usage policies are enforced.

**Acceptance criteria**
- When a session starts, its planned end is set to the start time plus the maximum usage duration allowed by the company policy, or the platform default (DEC-1). On return, the actual end time is compared with that planned end.
- Every started minute past the planned end is charged at the company's overtime rate, or the platform rate if the company has none, and sent for payment.
- No penalty is applied when the bike is returned on time.
- The penalty and its payment result are recorded in the courier's charge history.
- A declined penalty becomes a debt that the courier can pay later. A debt at or above the configured limit blocks new reservations and sessions (DEC-33).

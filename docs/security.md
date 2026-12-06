# US14: Authentication and Access Control

Security is disabled by default to preserve the current API behavior and the other user stories' tests.

## Enable the API security layer

Set these environment variables before starting the backend:

```text
ECODELIVERY_SECURITY_ENABLED=true
ECODELIVERY_JWT_SECRET=<at-least-32-UTF-8-bytes>
ECODELIVERY_ADMIN_EMAIL=<initial-admin-email>
ECODELIVERY_ADMIN_PASSWORD=<initial-admin-password>
```

The first administrator is created only when no ADMIN account exists. Credentials are never stored in source control. The JWT signing secret is required only when security is enabled. Access tokens expire after 30 minutes.

## Accounts

`POST /api/auth/login` accepts `email` and `password`, and returns a bearer token. An administrator can list accounts with `GET /api/admin/users`, create accounts with `POST /api/admin/users`, and enable/disable an account or reset its password with `PATCH /api/admin/users/{id}`.

The `COURIER` role requires `courierId`; `COMPANY_MANAGER` requires `companyId`. `ADMIN`, `OPERATOR`, and `TECHNICIAN` accounts do not link to either entity.

## Role access

| Role | Access |
|---|---|
| `ADMIN` | All classified API functions and account administration |
| `OPERATOR` | Hub/bike inventory, fleet operations, inventory logs, and creating, assigning and closing maintenance tickets |
| `TECHNICIAN` | Reading, starting and completing their own tickets (the technician name is the account email); hub/bike discovery |
| `COMPANY_MANAGER` | Usage policy of the linked company and its couriers, and its KPI/SLA dashboard (US07) |
| `COURIER` | Hub/bike discovery, own reservations/sessions and returns, own profile, history and payments |

`POST /api/telemetry` does not use accounts: the producer sends `ECODELIVERY_TELEMETRY_API_KEY` in the `X-Telemetry-Key` header.

Disabled accounts are rejected during token validation, so existing tokens stop working immediately after deactivation. Unclassified `/api/**` routes are denied when security is enabled.

The existing static frontend still uses its placeholder login and does not send bearer tokens; it remains usable while security is disabled. Browser login integration is separate from this backend US14 slice.
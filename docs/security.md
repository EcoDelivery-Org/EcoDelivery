# US14: Authentication and Access Control

Security is enabled by default: in Docker Compose (`ProjX/docker-compose.yml` and `ProjX/docker-compose.deploy.yml`) and in a backend started directly (`mvn spring-boot:run`, `java -jar`). With security enabled the backend refuses to start without `ECODELIVERY_JWT_SECRET` (32+ bytes). For local development without accounts, set `ECODELIVERY_SECURITY_ENABLED=false` explicitly. The test suite disables it in `src/test/resources/application.yml`, so the other user stories' tests are unaffected; the security tests enable it themselves.

## Enable the API security layer

Set these environment variables (in `ProjX/.env` for Compose) before starting the backend:

```text
ECODELIVERY_SECURITY_ENABLED=true
ECODELIVERY_JWT_SECRET=<at-least-32-UTF-8-bytes>
ECODELIVERY_ADMIN_EMAIL=<initial-admin-email>
ECODELIVERY_ADMIN_PASSWORD=<initial-admin-password>
ECODELIVERY_TELEMETRY_API_KEY=<key-shared-with-the-telemetry-producer>
# optional
ECODELIVERY_DEMO_PASSWORD=<password-for-the-demo-accounts>
```

The first administrator is created only when no ADMIN account exists. Credentials are never stored in source control. The JWT signing secret is required only when security is enabled. Access tokens expire after 30 minutes.

## Demo accounts

When `ECODELIVERY_DEMO_PASSWORD` is set (and security is enabled), one account per role is created for the demo data, all with that password. Existing accounts are never changed.

| Email | Role |
|---|---|
| `operador@ecodelivery.pt` | `OPERATOR` |
| `tecnico@ecodelivery.pt` | `TECHNICIAN` |
| `gestor@ecocargo.pt` | `COMPANY_MANAGER` of *EcoCargo Lda* |
| `ana.silva@ecocargo.pt` | `COURIER` (Ana Silva) |

## Accounts

`GET /api/auth/status` is public and tells the web client whether security is enabled.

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

## Web client

The frontend signs in with `POST /api/auth/login`, keeps the token in `sessionStorage` (cleared when the tab closes) and sends it as `Authorization: Bearer …` on every API call, file exports included. It shows only the views the role may use, signs out when the token expires or the API answers 401, and gives administrators a *Utilizadores* view to create accounts, reset passwords and enable/disable accounts. When security is disabled, any email signs in as administrator.
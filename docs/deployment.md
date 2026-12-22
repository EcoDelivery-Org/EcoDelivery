# Deployment on deti-tqs-12.ua.pt

| Push after CI Gate | GitHub environment | Compose project and directory | GHCR image tag |
| --- | --- | --- | --- |
| `dev` | [Staging](../ProjX/docker-compose.deploy.yml) | `ecodelivery` in `/opt/ecodelivery` | Commit SHA |
| `main` with `PRODUCTION_ENABLED=true` | [Production](../ProjX/docker-compose.production.yml) | `ecodelivery-production` in `/opt/ecodelivery-production` | `production-<SHA>` |

## Deployment triggers

The [CI workflow](../.github/workflows/ci.yml) starts deployment only after Repository Check, Backend Verification and Dependency Vulnerability Scan all pass. Pull requests, tags and pushes to other branches never deploy.

On pull requests and pushes to `main`, CI skips SonarCloud for documentation changes, even when they include `ci.yml`. Changes to `ci.yml` alone or to application code still require SonarCloud. All other checks run in either case.

We introduced this exception solely because CI could not authenticate with the original SonarCloud token, and the maintainer who configured SonarCloud had not added us to the team and didn't answer during the final release day.

Despite that, the previous push to main, which has the latest code changes, passed through the normal CI pipeline with no problem (including SonarCloud checks).

Merging a reviewed `dev` pull request into `main` triggers production CI. When production is enabled, the [deployment workflow](../.github/workflows/deploy.yml) builds new images for the resulting `main` commit. It rejects outdated commits and records the deployed SHA after health checks pass.

## Environment isolation

Staging and production share a VM and Docker daemon. Each Compose project runs its own frontend, backend, telemetry simulator and PostgreSQL instance, with separate configuration, credentials, application networks, database volumes and frontend ports.

The [shared monitoring network](../ProjX/docker-compose.observation.yml) gives Prometheus and Blackbox Exporter access to the production frontend and backend. Production PostgreSQL stays on its private network.

## Successful deployments

- [Staging — `2c8cacc`](https://github.com/EcoDelivery-Org/EcoDelivery/actions/runs/50345987087/job/155313061643)
- [Production — `2cfee76`](https://github.com/EcoDelivery-Org/EcoDelivery/actions/runs/50351675125/job/155357495646)

# Deployment on deti-tqs-12.ua.pt

| Push after CI Gate | GitHub environment | Compose project and directory | GHCR image tag |
| --- | --- | --- | --- |
| `dev` | [Staging](../ProjX/docker-compose.deploy.yml) | `ecodelivery` in `/opt/ecodelivery` | Commit SHA |
| `main` with `PRODUCTION_ENABLED=true` | [Production](../ProjX/docker-compose.production.yml) | `ecodelivery-production` in `/opt/ecodelivery-production` | `production-<SHA>` |

## Deployment triggers

The [CI workflow](../.github/workflows/ci.yml) starts deployment only after Repository Check, Backend Verification and Dependency Vulnerability Scan all pass. Pull requests, tags and pushes to other branches never deploy.

Merging a reviewed `dev` pull request into `main` triggers production CI. When production is enabled, the [deployment workflow](../.github/workflows/deploy.yml) builds new images for the resulting `main` commit. It rejects outdated commits and records the deployed SHA after health checks pass.

## Environment isolation

Staging and production share a VM and Docker daemon. Each Compose project runs its own frontend, backend, telemetry simulator and PostgreSQL instance, with separate configuration, credentials, application networks, database volumes and frontend ports.

The [shared monitoring network](../ProjX/docker-compose.observation.yml) gives Prometheus and Blackbox Exporter access to the production frontend and backend. Production PostgreSQL stays on its private network.

## Successful deployments

- [Staging — `2c8cacc`](https://github.com/EcoDelivery-Org/EcoDelivery/actions/runs/50345987087/job/155313061643)
- [Production — `2cfee76`](https://github.com/EcoDelivery-Org/EcoDelivery/actions/runs/50351675125/job/155357495646)

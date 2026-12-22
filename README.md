# EcoDelivery

## 1. Project abstract

**EcoDelivery** is a Fleet-as-a-Service platform for urban delivery companies that share a fleet of electric cargo bikes. Couriers can find a bike at a nearby hub, reserve it or start a ride immediately, and return it to a hub with a free dock. They can also review past trips and charges.

Fleet operators use simulated telemetry to identify low batteries and faults, then assign repairs to technicians. Company managers set usage limits and eligibility rules, track costs and monitor fleet availability and maintenance performance. A payment sandbox handles deposits, refunds, usage fees and overtime penalties.

## 2. Project team

| Student | Role |
|---|---|
| `Eduardo Laranjeiro` | `Team Coordinator` |
| `João Tomásio` | `DevOps Master` |
| `Matilde Sarabando` | `QA Engineer` |
| `João Neves` | `Product Owner` |
| `All` | `Developer` |

## 3. Project bookmarks

| Resource | Link |
|---|---|
| Jira backlog | [EcoDelivery backlog](https://eco-delivery.atlassian.net/jira/software/projects/SCRUM/boards/1/backlog) |
| Source code | [EcoDelivery on GitHub](https://github.com/EcoDelivery-Org/EcoDelivery) |
| API documentation | [OpenAPI 3.1 JSON](http://localhost:8080/v3/api-docs) (local Spring Boot backend). In Docker, only the internal backend serves `/v3/api-docs`. |
| Static analysis | [SonarQube Cloud dashboard](https://sonarcloud.io/dashboard?id=EcoDelivery-Org_EcoDelivery) |
| Observability | [Grafana dashboard](http://localhost:3001/d/ecodelivery-infrastructure/ecodelivery-infrastructure-slo-monitoring) · [Metrics and alerts](docs/observability.md) |
| Deployed application | [Production](http://deti-tqs-12.ua.pt:3002/) · [Staging](http://deti-tqs-12.ua.pt:3000/) · [Deployment records](docs/deployment.md) |

## Repository structure

```text
EcoDelivery/
├── .github/workflows/
├── docs/
├── ProjX/
├── .gitignore
├── AGENTS.md
└── README.md
```

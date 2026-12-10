# Cucumber tests and Xray

The BDD features live in `ProjX/backend/src/test/resources/features/` and run with `mvn test`
(single runner `CucumberSuiteTest`, which yields one `cucumber.json` for all features; glue in `pt.ua.tqs.ecodelivery.bdd`).

| Feature | User story | Tags |
| :--- | :--- | :--- |
| `vehicle_lifecycle.feature` | US02 | `@REQ_ECO-18` (scenarios: `@US02 @BR2`) |
| `vehicle_reservation.feature` | US09 | `@REQ_ECO-33 @US09 @AC-LOCK @AC-EXPIRE @BR1 @BR2 @BR3 @BR7 @DEC1 @DEC4 @PROP2` |
| `vehicle_usage_start.feature` | US10 | `@REQ_ECO-34 @US10 @BR1 @BR4 @BR7 @BR8 @DEC4` |
| `vehicle_return.feature` | US11 | `@REQ_ECO-35 @ECO-35 @US11 @BR2 @BR5` |
| `usage_history.feature` | US12 | `@REQ_ECO-46 @ECO-46 @US12` |

## Traceability to Xray

Every run writes `target/cucumber-reports/cucumber.json` (see `junit-platform.properties`).
The CI step `Report Cucumber results to Xray` runs `ProjX/scripts/xray_report.py`, which

1. creates (once, found again by summary on later runs) one Xray Test of type Cucumber per scenario, named
   `<Feature>: <Scenario>` (a Scenario Outline is one Test), linked to the story named by its `@REQ_ECO-<n>` tag;
2. creates one Test Execution, `Cucumber run #<n> (<commit>)`, with the PASSED/FAILED result of every Test.

It runs on pull requests only. It needs the repository secrets `XRAY_CLIENT_ID` and `XRAY_CLIENT_SECRET` (Xray API Key, scope *Standard*);
without them the step is skipped, and an Xray error never fails the build.

Xray's own Cucumber import (`/import/execution/cucumber`) is **not** used: in the team-managed Jira space it
always answers "There are no valid tests imported", even for an existing Test, while the GraphQL API and the
Xray JSON import work. Run the conversion without network with
`python ProjX/scripts/xray_report.py target/cucumber-reports/cucumber.json --dry-run`.

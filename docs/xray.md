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
The CI job `Backend CI` imports it into Xray Cloud (`/api/v2/import/execution/cucumber`) and creates a
Test Execution. It needs the repository secrets `XRAY_CLIENT_ID` and `XRAY_CLIENT_SECRET`; without them the step is skipped.

To tie a scenario to Jira issues, add Xray tags above it (or above the `Feature:` for all scenarios):

* `@REQ_ECO-<n>` - the user story / requirement the scenario covers (gives requirement coverage);
* `@TEST_ECO-<n>` - an existing Xray Test; without it, the first import creates the Test.

Manual import: `mvn test` then POST the JSON to Xray with a token from `/api/v2/authenticate`.

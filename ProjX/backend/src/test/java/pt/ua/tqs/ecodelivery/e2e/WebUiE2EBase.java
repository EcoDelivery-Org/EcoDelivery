package pt.ua.tqs.ecodelivery.e2e;

import static io.restassured.RestAssured.given;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Tracing;
import io.restassured.http.ContentType;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pt.ua.tqs.ecodelivery.model.Coordinates;
import pt.ua.tqs.ecodelivery.port.GeocodingPort;

/**
 * T4: end-to-end tests of the web UI with Playwright, against the whole application (static web app
 * served by Spring Boot, H2 database, accounts enabled). Only the external geocoding service is
 * stubbed. Run nightly with {@code mvn -Pe2e verify}; the regular build does not run them.
 *
 * <p>Test data (companies, couriers, hubs, bikes, accounts) is created through the REST API as the
 * admin, so each journey starts from the screens its user really uses. Names carry a random suffix
 * because every journey shares one application context and database.
 *
 * <p>When a test fails, a full-page screenshot and a Playwright trace are kept in
 * {@code target/e2e-evidence} (open the trace with {@code npx playwright show-trace <file>}).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ecodelivery.security.enabled=true",
        "ecodelivery.security.jwt-secret=e2e-secret-0123456789-0123456789-0123",
        "ecodelivery.security.bootstrap-admin.email=" + WebUiE2EBase.ADMIN_EMAIL,
        "ecodelivery.security.bootstrap-admin.password=" + WebUiE2EBase.ADMIN_PASSWORD,
        "ecodelivery.telemetry.api-key=" + WebUiE2EBase.TELEMETRY_KEY
})
@ExtendWith(WebUiE2EBase.KeepEvidenceOnFailure.class)
abstract class WebUiE2EBase {

    static final Path EVIDENCE = Path.of("target", "e2e-evidence");

    static final String ADMIN_EMAIL = "admin@e2e.test";
    static final String ADMIN_PASSWORD = "admin-e2e-password";
    static final String PASSWORD = "account-e2e-password";
    static final String TELEMETRY_KEY = "e2e-telemetry-key";

    /** Universidade de Aveiro: every hub of the journeys is placed here. */
    static final double LATITUDE = 40.6302;
    static final double LONGITUDE = -8.6576;

    private static Playwright playwright;
    private static Browser browser;

    @LocalServerPort
    private int port;

    @MockitoBean
    private GeocodingPort geocoding;

    protected BrowserContext context;
    protected Page page;
    protected String suffix;

    @BeforeAll
    static void launchBrowser() {
        playwright = Playwright.create();
        browser = playwright.chromium().launch();
    }

    @AfterAll
    static void closeBrowser() {
        if (playwright != null) {
            playwright.close();
        }
    }

    @BeforeEach
    void openPage() {
        when(geocoding.geocode(anyString())).thenReturn(Optional.of(new Coordinates(LATITUDE, LONGITUDE)));
        context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1280, 900));
        context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true));
        page = context.newPage();
        suffix = UUID.randomUUID().toString().substring(0, 8);
    }

    @AfterEach
    void closePage() {
        context.close();
    }

    /** Runs after the test and before {@code closePage}, while the page is still open. */
    static class KeepEvidenceOnFailure implements AfterTestExecutionCallback {
        @Override
        public void afterTestExecution(ExtensionContext extension) {
            if (extension.getExecutionException().isEmpty()) {
                return;
            }
            WebUiE2EBase test = (WebUiE2EBase) extension.getRequiredTestInstance();
            String name = extension.getRequiredTestClass().getSimpleName() + "-"
                    + extension.getRequiredTestMethod().getName();
            test.page.screenshot(new Page.ScreenshotOptions().setPath(EVIDENCE.resolve(name + ".png"))
                    .setFullPage(true));
            test.context.tracing().stop(new Tracing.StopOptions().setPath(EVIDENCE.resolve(name + "-trace.zip")));
        }
    }

    protected String baseUrl() {
        return "http://localhost:" + port + "/";
    }

    // ---------------------------------------------------------------- browser steps

    protected void login(String email, String password) {
        page.navigate(baseUrl());
        page.locator("#loginEmail").fill(email);
        page.locator("#loginPassword").fill(password);
        page.locator("#loginForm button[type=submit]").click();
    }

    protected void logout() {
        page.locator("#logoutBtn").click();
    }

    protected void openMenu(String view) {
        page.locator(".nav-item[data-view=" + view + "]").click();
    }

    // ---------------------------------------------------------------- test data through the API

    protected String adminToken() {
        Map<String, String> body = Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD);
        String token = given().port(port).contentType(ContentType.JSON).body(body)
                .post("/api/auth/login").then().statusCode(200).extract().path("accessToken");
        return "Bearer " + token;
    }

    private long create(String path, Map<String, Object> body) {
        Number id = given().port(port).header("Authorization", adminToken()).contentType(ContentType.JSON).body(body)
                .post(path).then().statusCode(201).extract().path("id");
        return id.longValue();
    }

    protected long createCompany(String name) {
        return create("/api/companies", Map.of("name", name));
    }

    protected long createCourier(String name, String email, long companyId) {
        return create("/api/couriers", Map.of("name", name, "email", email, "companyId", companyId));
    }

    protected long createHub(String name) {
        return create("/api/hubs", Map.of("name", name, "address", "Universidade de Aveiro", "capacity", 10,
                "latitude", LATITUDE, "longitude", LONGITUDE, "boundaryRadiusMeters", 100));
    }

    protected long createBike(String serial, long hubId, int battery) {
        return create("/api/bikes", Map.of("serialNumber", serial, "model", "CargoMax 500",
                "cargoCapacityKg", 50, "batteryLevel", battery, "hubId", hubId));
    }

    protected void createAccount(String email, String role, Long courierId, Long companyId) {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        body.put("password", PASSWORD);
        body.put("role", role);
        body.put("courierId", courierId);
        body.put("companyId", companyId);
        create("/api/admin/users", body);
    }

    /** A finished trip: the courier takes the bike now and the hub's dock reports it back (US10, US11). */
    protected void completeTrip(long courierId, long bikeId, long hubId) {
        given().port(port).header("Authorization", adminToken()).contentType(ContentType.JSON)
                .body(Map.of("courierId", courierId, "bikeId", bikeId))
                .post("/api/reservations/immediate").then().statusCode(201);
        given().port(port).header("Authorization", adminToken()).contentType(ContentType.JSON)
                .body(Map.of("bikeId", bikeId, "batteryLevel", 80))
                .post("/api/hubs/" + hubId + "/docked").then().statusCode(200);
    }

    /** A reading from the bike's telemetry producer (US05). */
    protected void sendTelemetry(long bikeId, long hubId, int battery, boolean fault) {
        given().port(port).header("X-Telemetry-Key", TELEMETRY_KEY).contentType(ContentType.JSON)
                .body(Map.of("bikeId", bikeId, "batteryLevel", battery, "hubId", hubId, "locked", true,
                        "fault", fault, "timestamp", Instant.now().toString()))
                .post("/api/telemetry").then().statusCode(204);
    }
}

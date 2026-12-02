package pt.ua.tqs.ecodelivery.integration;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * The reservation and usage API, called over HTTP with REST Assured, on the application running on
 * a random port with a real PostgreSQL 16 database (Testcontainers).
 *
 * <p>Nothing is rolled back: each test creates its own hub, bike, company and courier with unique
 * names, so the tests do not depend on each other. Skipped when Docker is not available.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresContainerConfiguration.class)
@TestPropertySource(properties = PostgresContainerConfiguration.DIALECT)
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("Reservation and usage API on PostgreSQL (REST Assured + Testcontainers)")
class PostgresReservationApiIT {

    @LocalServerPort
    private int port;

    private String suffix;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        RestAssured.basePath = "/api";
        suffix = UUID.randomUUID().toString().substring(0, 8);
    }

    private long create(String path, Map<String, Object> body) {
        return given().contentType(ContentType.JSON).body(body)
                .when().post(path)
                .then().statusCode(201)
                .extract().jsonPath().getLong("id");
    }

    private long hub() {
        return create("/hubs", Map.of("name", "Hub " + suffix, "address", "Aveiro", "capacity", 5,
                "latitude", 40.64, "longitude", -8.65, "boundaryRadiusMeters", 50.0));
    }

    private long bike(long hubId, int battery) {
        return create("/bikes", Map.of("serialNumber", "EB-" + suffix + "-" + battery, "model", "Cargo",
                "cargoCapacityKg", 50.0, "hubId", hubId, "batteryLevel", battery, "status", "AVAILABLE"));
    }

    private long courier(String name) {
        long companyId = create("/companies", Map.of("name", "Company " + name + " " + suffix));
        return create("/couriers", Map.of("name", name, "email", name + "-" + suffix + "@co.pt", "phone", "910",
                "companyId", companyId));
    }

    @Test
    @DisplayName("US09/BR3: a reservation holds the bike, and a second courier is refused with 409")
    void reservationHoldsTheBike() {
        long bikeId = bike(hub(), 90);
        long ana = courier("ana");
        long rui = courier("rui");

        given().contentType(ContentType.JSON).body(Map.of("courierId", ana, "bikeId", bikeId))
                .when().post("/reservations")
                .then().statusCode(201).body("status", equalTo("RESERVED"));

        given().when().get("/bikes/{id}", bikeId)
                .then().statusCode(200).body("status", equalTo("RESERVED"));

        given().contentType(ContentType.JSON).body(Map.of("courierId", rui, "bikeId", bikeId))
                .when().post("/reservations")
                .then().statusCode(409);
    }

    @Test
    @DisplayName("US10/BR8: immediate use starts a session, records the deposit and takes the bike out of its hub")
    void immediateUseStartsASession() {
        long bikeId = bike(hub(), 90);
        long ana = courier("ana");

        given().contentType(ContentType.JSON).body(Map.of("courierId", ana, "bikeId", bikeId))
                .when().post("/reservations/immediate")
                .then().statusCode(201).body("status", equalTo("IN_USE"));

        given().when().get("/bikes/{id}", bikeId)
                .then().statusCode(200).body("status", equalTo("IN_USE")).body("hubId", equalTo(null));

        given().queryParam("courierId", ana).when().get("/payments")
                .then().statusCode(200).body("$", hasSize(1))
                .body("[0].type", equalTo("DEPOSIT")).body("[0].status", equalTo("SUCCEEDED"));
    }

    @Test
    @DisplayName("BR1: a bike under 20 % battery cannot be used, and nothing changes")
    void lowBatteryIsRefused() {
        long bikeId = bike(hub(), 19);
        long ana = courier("ana");

        given().contentType(ContentType.JSON).body(Map.of("courierId", ana, "bikeId", bikeId))
                .when().post("/reservations/immediate")
                .then().statusCode(409);

        given().when().get("/bikes/{id}", bikeId)
                .then().statusCode(200).body("status", equalTo("AVAILABLE"));
        given().queryParam("courierId", ana).when().get("/payments")
                .then().statusCode(200).body("$", hasSize(0));
    }

    @Test
    @DisplayName("BR7: a courier without a company cannot use a bike")
    void courierWithoutCompanyIsRefused() {
        long bikeId = bike(hub(), 90);
        long freelancer = create("/couriers", Map.of("name", "Freelancer", "email", "free-" + suffix + "@x.pt",
                "phone", "910"));

        given().contentType(ContentType.JSON).body(Map.of("courierId", freelancer, "bikeId", bikeId))
                .when().post("/reservations/immediate")
                .then().statusCode(409);
    }
}

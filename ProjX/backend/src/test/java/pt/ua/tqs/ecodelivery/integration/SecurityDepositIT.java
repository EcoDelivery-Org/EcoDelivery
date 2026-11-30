package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/**
 * US15 / BR8 against the payment sandbox, set to decline every charge: a refused deposit stops the
 * session from starting, leaves the bike where it was, and is recorded with its reason.
 */
@SpringBootTest(properties = "ecodelivery.payment.sandbox.approve=false")
@AutoConfigureMockMvc
@Transactional
class SecurityDepositIT {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper json = new ObjectMapper();

    private ResultActions send(MockHttpServletRequestBuilder req, Object body) throws Exception {
        return mockMvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private long idOf(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private long courierOfNewCompany(String email) throws Exception {
        long companyId = idOf(send(post("/api/companies"), map("name", "Deposit Co " + email))
                .andExpect(status().isCreated()));
        return idOf(send(post("/api/couriers"),
                map("name", "Courier", "email", email, "phone", "910", "companyId", companyId))
                .andExpect(status().isCreated()));
    }

    private long hub() throws Exception {
        return idOf(send(post("/api/hubs"),
                map("name", "Deposit Hub", "address", "Somewhere", "capacity", 5,
                        "latitude", 40.64, "longitude", -8.65, "boundaryRadiusMeters", 50.0))
                .andExpect(status().isCreated()));
    }

    private long bike(String serial, long hubId) throws Exception {
        return idOf(send(post("/api/bikes"),
                map("serialNumber", serial, "model", "Cargo", "cargoCapacityKg", 50.0, "hubId", hubId,
                        "batteryLevel", 90, "status", "AVAILABLE"))
                .andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("BR8: a declined deposit blocks an immediate use, keeps the bike at the hub and is recorded as FAILED")
    void declinedDepositBlocksImmediateUse() throws Exception {
        long courierId = courierOfNewCompany("declined@co.pt");
        long hubId = hub();
        long bikeId = bike("EB-DEP-1", hubId);

        send(post("/api/reservations/immediate"), map("courierId", courierId, "bikeId", bikeId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("deposit")));

        mockMvc.perform(get("/api/bikes/" + bikeId))
                .andExpect(jsonPath("$.status", is("AVAILABLE")))
                .andExpect(jsonPath("$.hubId", is((int) hubId)));

        mockMvc.perform(get("/api/payments?courierId=" + courierId))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].type", is("DEPOSIT")))
                .andExpect(jsonPath("$[0].status", is("FAILED")))
                .andExpect(jsonPath("$[0].amount", is(10.0)))
                .andExpect(jsonPath("$[0].failureReason", notNullValue()));

        mockMvc.perform(get("/api/reservations?courierId=" + courierId + "&status=CANCELLED"))
                .andExpect(jsonPath("$", hasSize(1)));
        mockMvc.perform(get("/api/reservations?courierId=" + courierId + "&status=IN_USE"))
                .andExpect(jsonPath("$", hasSize(0)));
    }
}

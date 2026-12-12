package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;

/** ECO-48/ECO-49: who can reach the endpoints added for the role-based web app, with security on. */
@SpringBootTest(properties = {
        "ecodelivery.security.enabled=true",
        "ecodelivery.security.jwt-secret=01234567890123456789012345678901",
        "ecodelivery.security.bootstrap-admin.email=webui-admin@example.test",
        "ecodelivery.security.bootstrap-admin.password=bootstrap-password"
})
@AutoConfigureMockMvc
@Transactional
class WebUiAccessIT {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private CompanyRepository companyRepository;
    @Autowired
    private CourierRepository courierRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private String login(String email, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("email", email, "password", password));
        String reply = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + objectMapper.readTree(reply).get("accessToken").asText();
    }

    private void createAccount(String admin, String email, String role, Long courierId) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("email", email);
        body.put("password", "account-password");
        body.put("role", role);
        body.put("courierId", courierId);
        mockMvc.perform(post("/api/admin/users").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated());
    }

    private Courier courier(String email, Company company) {
        Courier courier = new Courier();
        courier.setName("Web UI Courier");
        courier.setEmail(email);
        courier.setCompany(company);
        return courierRepository.save(courier);
    }

    @Test
    void authModeIsPublicAndReportsSecurityOn() throws Exception {
        mockMvc.perform(get("/api/auth/mode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.securityEnabled", is(true)));
    }

    @Test
    void courierReadsOnlyTheirOwnPolicy() throws Exception {
        String admin = login("webui-admin@example.test", "bootstrap-password");
        Company company = new Company();
        company.setName("Web UI Company");
        company = companyRepository.save(company);
        Courier own = courier("webui-own@example.test", company);
        Courier other = courier("webui-other@example.test", company);
        createAccount(admin, "webui-courier@example.test", "COURIER", own.getId());
        String courier = login("webui-courier@example.test", "account-password");

        mockMvc.perform(get("/api/couriers/" + own.getId() + "/policy").header("Authorization", courier))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courierId", is(own.getId().intValue())))
                .andExpect(jsonPath("$.depositRequired", is(true)));
        mockMvc.perform(get("/api/couriers/" + other.getId() + "/policy").header("Authorization", courier))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/operator/technicians").header("Authorization", courier))
                .andExpect(status().isForbidden());
    }

    @Test
    void operatorListsTechnicianAccounts() throws Exception {
        String admin = login("webui-admin@example.test", "bootstrap-password");
        createAccount(admin, "webui-op@example.test", "OPERATOR", null);
        createAccount(admin, "webui-tech@example.test", "TECHNICIAN", null);
        String operator = login("webui-op@example.test", "account-password");

        mockMvc.perform(get("/api/operator/technicians").header("Authorization", operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].email", hasItem("webui-tech@example.test")));
        mockMvc.perform(get("/api/operator/technicians"))
                .andExpect(status().isUnauthorized());
    }
}

package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

@SpringBootTest(properties = {
        "ecodelivery.security.enabled=true",
        "ecodelivery.security.jwt-secret=01234567890123456789012345678901",
        "ecodelivery.security.bootstrap-admin.email=admin@example.test",
        "ecodelivery.security.bootstrap-admin.password=bootstrap-password"
})
@AutoConfigureMockMvc
@Transactional
class SecurityFeatureIT {

    @Autowired
    private MockMvc mockMvc;

        private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private CourierRepository courierRepository;

        @Autowired
        private UserAccountRepository userAccountRepository;

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginBody(email, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private long createAccount(String token, String email, String role, Long courierId, Long companyId)
            throws Exception {
        String content = objectMapper.writeValueAsString(
                new AccountBody(email, "account-password", role, courierId, companyId));
        MvcResult result = mockMvc.perform(post("/api/admin/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    @Test
    void authStatusIsPublicAndReportsSecurityEnabled() throws Exception {
        mockMvc.perform(get("/api/auth/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.securityEnabled", is(true)));
    }

    @Test
    void bootstrapLoginAndRoleScopes() throws Exception {
        mockMvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginBody("admin@example.test", "wrong-password"))))
                .andExpect(status().isUnauthorized());

        String adminToken = login("admin@example.test", "bootstrap-password");
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        Long adminId = userAccountRepository.findByEmailIgnoreCase("admin@example.test").orElseThrow().getId();
        mockMvc.perform(patch("/api/admin/users/" + adminId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateBody(false, null))))
                .andExpect(status().isConflict());

        Company company = new Company();
        company.setName("Security Company");
        company = companyRepository.save(company);
        Company otherCompany = new Company();
        otherCompany.setName("Other Security Company");
        otherCompany = companyRepository.save(otherCompany);

        Courier courier = createCourier("own-courier@example.test", company);
        Courier otherCourier = createCourier("other-courier@example.test", otherCompany);
        createAccount(adminToken, "manager@example.test", "COMPANY_MANAGER", null, company.getId());
        createAccount(adminToken, "courier@example.test", "COURIER", courier.getId(), null);
        long technicianAccountId = createAccount(adminToken, "tech@example.test", "TECHNICIAN", null, null);

        String managerToken = login("manager@example.test", "account-password");
        mockMvc.perform(get("/api/companies/" + company.getId() + "/policy")
                        .header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/companies/" + otherCompany.getId() + "/policy")
                        .header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isForbidden());

        // US07: the dashboard is open to the company's own manager only
        mockMvc.perform(get("/api/companies/" + company.getId() + "/dashboard")
                        .header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/companies/" + otherCompany.getId() + "/dashboard")
                        .header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isForbidden());

        String courierToken = login("courier@example.test", "account-password");
        mockMvc.perform(get("/api/companies/" + company.getId() + "/dashboard")
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/couriers/" + courier.getId())
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(courier.getId().intValue())));
        mockMvc.perform(get("/api/couriers/" + otherCourier.getId())
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reservations?courierId=" + otherCourier.getId())
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isForbidden());

        String technicianToken = login("tech@example.test", "account-password");
        mockMvc.perform(get("/api/maintenance/tickets").header("Authorization", "Bearer " + technicianToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/operator/fleet-status").header("Authorization", "Bearer " + technicianToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/admin/users/" + technicianAccountId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateBody(false, null))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/maintenance/tickets")
                        .header("Authorization", "Bearer " + technicianToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void operatorTechnicianCourierAndProducerScopes() throws Exception {
        String adminToken = login("admin@example.test", "bootstrap-password");
        Company company = new Company();
        company.setName("Scopes Company");
        company = companyRepository.save(company);
        Courier courier = createCourier("scoped@example.test", company);
        Courier stranger = createCourier("stranger@example.test", company);
        createAccount(adminToken, "scoped-courier@example.test", "COURIER", courier.getId(), null);
        createAccount(adminToken, "scoped-op@example.test", "OPERATOR", null, null);
        createAccount(adminToken, "scoped-tech@example.test", "TECHNICIAN", null, null);
        createAccount(adminToken, "scoped-manager@example.test", "COMPANY_MANAGER", null, company.getId());
        String courierToken = login("scoped-courier@example.test", "account-password");
        String operatorToken = login("scoped-op@example.test", "account-password");
        String technicianToken = login("scoped-tech@example.test", "account-password");
        String managerToken = login("scoped-manager@example.test", "account-password");

        mockMvc.perform(get("/api/couriers/" + courier.getId() + "/history")
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/couriers/" + stranger.getId() + "/history")
                        .header("Authorization", "Bearer " + courierToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/couriers").header("Authorization", "Bearer " + managerToken))
                .andExpect(status().isOk());

        // US03: the operator opens work orders, the technician does not
        String ticket = "{\"bikeId\":999999,\"description\":\"x\",\"priority\":\"LOW\"}";
        mockMvc.perform(post("/api/maintenance/tickets").header("Authorization", "Bearer " + operatorToken)
                        .contentType(MediaType.APPLICATION_JSON).content(ticket))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/maintenance/tickets").header("Authorization", "Bearer " + technicianToken)
                        .contentType(MediaType.APPLICATION_JSON).content(ticket))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/maintenance/tickets?technician=someone-else@example.test")
                        .header("Authorization", "Bearer " + technicianToken))
                .andExpect(status().isForbidden());

        // the producer needs its key; none is configured here, so nothing is accepted
        mockMvc.perform(post("/api/telemetry").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bikeId\":1,\"batteryLevel\":50,\"locked\":true,\"fault\":false,"
                                + "\"timestamp\":\"2026-01-01T00:00:00Z\"}"))
                .andExpect(status().isUnauthorized());
    }

    private Courier createCourier(String email, Company company) {
        Courier courier = new Courier();
        courier.setName("Security Courier");
        courier.setEmail(email);
        courier.setCompany(company);
        return courierRepository.save(courier);
    }

    private record LoginBody(String email, String password) {
    }

    private record AccountBody(String email, String password, String role, Long courierId, Long companyId) {
    }

        private record UpdateBody(Boolean enabled, String password) {
        }
}
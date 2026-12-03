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

        String courierToken = login("courier@example.test", "account-password");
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
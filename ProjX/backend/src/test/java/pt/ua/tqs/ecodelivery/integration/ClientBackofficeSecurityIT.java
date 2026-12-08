package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.model.Payment;
import pt.ua.tqs.ecodelivery.model.PaymentStatus;
import pt.ua.tqs.ecodelivery.model.PaymentType;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;
import pt.ua.tqs.ecodelivery.repository.PaymentRepository;

/**
 * ECO-50: what an institutional client manager can reach in the backoffice, with authentication on.
 * He sees his own company's couriers, their history (DEC-43), vehicle types and costs, and nothing of
 * another company; he does not manage couriers (DEC-45).
 */
@SpringBootTest(properties = {
        "ecodelivery.security.enabled=true",
        "ecodelivery.security.jwt-secret=01234567890123456789012345678901",
        "ecodelivery.security.bootstrap-admin.email=admin@backoffice.test",
        "ecodelivery.security.bootstrap-admin.password=bootstrap-password"
})
@AutoConfigureMockMvc
@Transactional
@DisplayName("Client backoffice — access of the institutional client manager (ECO-50)")
class ClientBackofficeSecurityIT {

    @Autowired private MockMvc mockMvc;
    @Autowired private CompanyRepository companyRepository;
    @Autowired private CourierRepository courierRepository;
    @Autowired private PaymentRepository paymentRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Company company;
    private Company otherCompany;
    private Courier courier;
    private Courier otherCourier;
    private String managerToken;
    private String courierToken;

    @BeforeEach
    void setUp() throws Exception {
        company = company("Backoffice Company");
        otherCompany = company("Other Backoffice Company");
        courier = courier("own@backoffice.test", company);
        otherCourier = courier("other@backoffice.test", otherCompany);

        String adminToken = login("admin@backoffice.test", "bootstrap-password");
        createAccount(adminToken, "manager@backoffice.test", "COMPANY_MANAGER", null, company.getId());
        createAccount(adminToken, "courier@backoffice.test", "COURIER", courier.getId(), null);
        managerToken = login("manager@backoffice.test", "account-password");
        courierToken = login("courier@backoffice.test", "account-password");
    }

    private Company company(String name) {
        Company c = new Company();
        c.setName(name);
        return companyRepository.save(c);
    }

    private Courier courier(String email, Company of) {
        Courier c = new Courier();
        c.setName(email);
        c.setEmail(email);
        c.setCompany(of);
        return courierRepository.save(c);
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginBody(email, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private void createAccount(String token, String email, String role, Long courierId, Long companyId)
            throws Exception {
        mockMvc.perform(post("/api/admin/users")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new AccountBody(email, "account-password", role, courierId, companyId))))
                .andExpect(status().isCreated());
    }

    private static MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token);
    }

    @Test
    @DisplayName("DEC-44: the manager lists his company's couriers with what they owe, not another company's")
    void couriersOfTheOwnCompanyOnly() throws Exception {
        mockMvc.perform(as(managerToken, get("/api/companies/" + company.getId() + "/couriers")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()", is(1)))
                .andExpect(jsonPath("$[0].email", is("own@backoffice.test")))
                .andExpect(jsonPath("$[0].owedAmount", is(0.0)));
        mockMvc.perform(as(managerToken, get("/api/companies/" + otherCompany.getId() + "/couriers")))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(courierToken, get("/api/companies/" + company.getId() + "/couriers")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DEC-43: the manager sees and exports the history of his couriers only")
    void historyOfTheOwnCouriersOnly() throws Exception {
        String own = "/api/couriers/" + courier.getId() + "/history";
        String other = "/api/couriers/" + otherCourier.getId() + "/history";

        mockMvc.perform(as(managerToken, get(own)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courierId", is(courier.getId().intValue())));
        mockMvc.perform(as(managerToken, get(own + "/export?format=csv"))).andExpect(status().isOk());
        mockMvc.perform(as(managerToken, get(other))).andExpect(status().isForbidden());
        mockMvc.perform(as(managerToken, get(other + "/export?format=pdf"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DEC-47: the manager reads the vehicle types for his own company only")
    void vehicleTypesOfTheOwnCompanyOnly() throws Exception {
        mockMvc.perform(as(managerToken, get("/api/companies/" + company.getId() + "/vehicle-types")))
                .andExpect(status().isOk());
        mockMvc.perform(as(managerToken, get("/api/companies/" + otherCompany.getId() + "/vehicle-types")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DEC-46: the dashboard shows the costs of the company's couriers")
    void dashboardCosts() throws Exception {
        Payment fee = new Payment();
        fee.setCourier(courier);
        fee.setType(PaymentType.USAGE);
        fee.setAmount(new BigDecimal("2.00"));
        fee.setStatus(PaymentStatus.FAILED);
        fee.setCreatedAt(LocalDateTime.now().minusDays(1));
        paymentRepository.save(fee);

        mockMvc.perform(as(managerToken, get("/api/companies/" + company.getId() + "/dashboard")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.costs.usageFees", is(2.0)))
                .andExpect(jsonPath("$.costs.owed", is(2.0)));
    }

    @Test
    @DisplayName("DEC-45: the manager cannot create couriers")
    void managerDoesNotManageCouriers() throws Exception {
        mockMvc.perform(as(managerToken, post("/api/couriers")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"New\",\"email\":\"new@backoffice.test\",\"companyId\":"
                                + company.getId() + "}"))
                .andExpect(status().isForbidden());
    }

    private record LoginBody(String email, String password) {
    }

    private record AccountBody(String email, String password, String role, Long courierId, Long companyId) {
    }
}

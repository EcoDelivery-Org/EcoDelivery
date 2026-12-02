package pt.ua.tqs.ecodelivery.integration;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** US13 through the REST API and the database: a company's usage policy is set, read and reset. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CompanyPolicyIT {

    @Autowired
    private MockMvc mockMvc;

    @PersistenceContext
    private EntityManager entityManager;

    private long createCompany(String name) throws Exception {
        String body = mockMvc.perform(post("/api/companies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(body).get("id").asLong();
    }

    @Test
    @DisplayName("Scenario D: a company's policy starts at the defaults, is changed, kept per company and reset")
    void policyLifecycle() throws Exception {
        long acme = createCompany("Policy ACME");
        long other = createCompany("Policy Other");

        mockMvc.perform(get("/api/companies/" + acme + "/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(240)))
                .andExpect(jsonPath("$.customized", is(false)));

        mockMvc.perform(put("/api/companies/" + acme + "/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxUsageDurationMinutes\":360,\"depositAmount\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(360)))
                .andExpect(jsonPath("$.depositRequired", is(false)))
                .andExpect(jsonPath("$.configuredMaxUsageDurationMinutes", is(360)))
                .andExpect(jsonPath("$.configuredDepositAmount", is(0)))
                .andExpect(jsonPath("$.updatedAt", notNullValue()));

        mockMvc.perform(get("/api/companies/" + acme + "/policy"))
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(360)))
                .andExpect(jsonPath("$.overtimeRatePerMinute", is(0.1)))
                .andExpect(jsonPath("$.configuredOvertimeRatePerMinute").doesNotExist())
                .andExpect(jsonPath("$.customized", is(true)));
        mockMvc.perform(get("/api/companies/" + other + "/policy"))
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(240)))
                .andExpect(jsonPath("$.customized", is(false)));

        mockMvc.perform(put("/api/companies/" + acme + "/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxUsageDurationMinutes\":0}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(delete("/api/companies/" + acme + "/policy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUsageDurationMinutes", is(240)))
                .andExpect(jsonPath("$.configuredMaxUsageDurationMinutes").doesNotExist())
                .andExpect(jsonPath("$.customized", is(false)));

        mockMvc.perform(get("/api/companies/999999/policy")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A company with its own policy can still be deleted; its policy goes with it")
    void deleteCompanyWithPolicy() throws Exception {
        long company = createCompany("Policy Gone");
        mockMvc.perform(put("/api/companies/" + company + "/policy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"maxUsageDurationMinutes\":60}"))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/companies/" + company)).andExpect(status().isNoContent());
        entityManager.flush();

        mockMvc.perform(get("/api/companies/" + company + "/policy")).andExpect(status().isNotFound());
    }
}

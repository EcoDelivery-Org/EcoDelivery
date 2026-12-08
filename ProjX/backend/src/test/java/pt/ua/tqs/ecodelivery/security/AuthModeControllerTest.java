package pt.ua.tqs.ecodelivery.security;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

/** US14: the web app asks whether login is enabled before showing the login form. */
@WebMvcTest(AuthModeController.class)
class AuthModeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /api/auth/mode - security is off by default, so the web app offers its demo mode")
    void securityOffByDefault() throws Exception {
        mockMvc.perform(get("/api/auth/mode"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.securityEnabled", is(false)));
    }

    @Test
    @DisplayName("GET /api/auth/mode - reports the configured value")
    void reportsConfiguredValue() {
        org.assertj.core.api.Assertions.assertThat(new AuthModeController(true).mode().securityEnabled()).isTrue();
    }
}

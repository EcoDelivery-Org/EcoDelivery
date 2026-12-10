package pt.ua.tqs.ecodelivery.security;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.model.UserAccount;
import pt.ua.tqs.ecodelivery.model.UserRole;
import pt.ua.tqs.ecodelivery.repository.UserAccountRepository;

/** US03: the operator picks the technician of a work order from the technician accounts. */
@WebMvcTest(TechnicianDirectoryController.class)
class TechnicianDirectoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserAccountRepository userRepository;

    @Test
    @DisplayName("GET /api/operator/technicians - lists the active technician accounts by email")
    void listsActiveTechnicians() throws Exception {
        UserAccount daniel = new UserAccount("daniel@ecodelivery.pt", "hash", UserRole.TECHNICIAN);
        ReflectionTestUtils.setField(daniel, "id", 4L);
        when(userRepository.findByRoleAndEnabledTrueOrderByEmailAsc(UserRole.TECHNICIAN))
                .thenReturn(List.of(daniel));

        mockMvc.perform(get("/api/operator/technicians"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is(4)))
                .andExpect(jsonPath("$[0].email", is("daniel@ecodelivery.pt")));
    }

    @Test
    @DisplayName("GET /api/operator/technicians - an empty list when there are no technician accounts")
    void emptyWithoutTechnicians() throws Exception {
        when(userRepository.findByRoleAndEnabledTrueOrderByEmailAsc(UserRole.TECHNICIAN)).thenReturn(List.of());

        mockMvc.perform(get("/api/operator/technicians"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}

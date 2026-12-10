package pt.ua.tqs.ecodelivery.backoffice;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import pt.ua.tqs.ecodelivery.dto.CompanyCourierResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;

@WebMvcTest(ClientBackofficeController.class)
@DisplayName("ClientBackofficeController — couriers and vehicle types of a company (ECO-50)")
class ClientBackofficeControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ClientBackofficeService service;

    @Test
    @DisplayName("DEC-44: GET /api/companies/{id}/couriers returns the couriers with their owed amount")
    void couriers() throws Exception {
        when(service.couriers(7L)).thenReturn(List.of(
                new CompanyCourierResponse(2L, "Ana", "ana@ecocargo.pt", null, new BigDecimal("3.00"))));

        mockMvc.perform(get("/api/companies/7/couriers"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id", is(2)))
                .andExpect(jsonPath("$[0].name", is("Ana")))
                .andExpect(jsonPath("$[0].owedAmount", is(3.00)));
    }

    @Test
    @DisplayName("DEC-47: GET /api/companies/{id}/vehicle-types returns the models")
    void vehicleTypes() throws Exception {
        when(service.vehicleTypes(7L)).thenReturn(List.of("Cargo L", "Cargo S"));

        mockMvc.perform(get("/api/companies/7/vehicle-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", contains("Cargo L", "Cargo S")));
    }

    @Test
    @DisplayName("An unknown company returns 404 Not Found")
    void unknownCompany() throws Exception {
        when(service.couriers(99L)).thenThrow(new ResourceNotFoundException("Company 99 not found"));
        when(service.vehicleTypes(99L)).thenThrow(new ResourceNotFoundException("Company 99 not found"));

        mockMvc.perform(get("/api/companies/99/couriers")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/companies/99/vehicle-types")).andExpect(status().isNotFound());
    }
}

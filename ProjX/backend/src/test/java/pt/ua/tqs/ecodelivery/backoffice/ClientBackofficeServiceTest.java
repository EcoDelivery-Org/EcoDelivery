package pt.ua.tqs.ecodelivery.backoffice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import pt.ua.tqs.ecodelivery.dto.CompanyCourierResponse;
import pt.ua.tqs.ecodelivery.exception.ResourceNotFoundException;
import pt.ua.tqs.ecodelivery.model.Bike;
import pt.ua.tqs.ecodelivery.model.BikeStatus;
import pt.ua.tqs.ecodelivery.model.Company;
import pt.ua.tqs.ecodelivery.model.Courier;
import pt.ua.tqs.ecodelivery.payment.BillingService;
import pt.ua.tqs.ecodelivery.repository.BikeRepository;
import pt.ua.tqs.ecodelivery.repository.CompanyRepository;
import pt.ua.tqs.ecodelivery.repository.CourierRepository;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("ClientBackofficeService — the company's couriers and vehicle types (ECO-50)")
class ClientBackofficeServiceTest {

    @Mock private CompanyRepository companies;
    @Mock private CourierRepository couriers;
    @Mock private BikeRepository bikes;
    @Mock private BillingService billing;

    private ClientBackofficeService service;

    @BeforeEach
    void setUp() {
        service = new ClientBackofficeService(companies, couriers, bikes, billing);
        Company company = new Company();
        ReflectionTestUtils.setField(company, "id", 7L);
        company.setName("EcoCargo");
        when(companies.findById(7L)).thenReturn(Optional.of(company));
        when(companies.findById(99L)).thenReturn(Optional.empty());
    }

    private static Courier courier(long id, String name) {
        Courier c = new Courier();
        ReflectionTestUtils.setField(c, "id", id);
        c.setName(name);
        c.setEmail(name.toLowerCase() + "@ecocargo.pt");
        c.setPhone("910000000");
        return c;
    }

    private static Bike bike(String model, BikeStatus status) {
        Bike b = new Bike();
        b.setModel(model);
        b.setStatus(status);
        return b;
    }

    @Test
    @DisplayName("DEC-44: the company's couriers, sorted by name, each with what they owe (DEC-33)")
    void couriersWithOwedAmount() {
        when(couriers.findByCompanyId(7L)).thenReturn(List.of(courier(1, "Zé"), courier(2, "Ana")));
        when(billing.getOwedAmount(1L)).thenReturn(new BigDecimal("3.00"));
        when(billing.getOwedAmount(2L)).thenReturn(new BigDecimal("0.00"));

        List<CompanyCourierResponse> list = service.couriers(7L);

        assertThat(list).extracting(CompanyCourierResponse::name).containsExactly("Ana", "Zé");
        assertThat(list.get(0).id()).isEqualTo(2L);
        assertThat(list.get(0).email()).isEqualTo("ana@ecocargo.pt");
        assertThat(list.get(0).phone()).isEqualTo("910000000");
        assertThat(list.get(0).owedAmount()).isEqualByComparingTo("0.00");
        assertThat(list.get(1).owedAmount()).isEqualByComparingTo("3.00");
    }

    @Test
    @DisplayName("DEC-44: a company without couriers has an empty list")
    void noCouriers() {
        when(couriers.findByCompanyId(7L)).thenReturn(List.of());

        assertThat(service.couriers(7L)).isEmpty();
    }

    @Test
    @DisplayName("DEC-47: the vehicle types are the models of the bikes not retired, sorted and without repeats")
    void vehicleTypes() {
        when(bikes.findAll()).thenReturn(List.of(
                bike("Cargo S", BikeStatus.AVAILABLE),
                bike("Cargo L", BikeStatus.IN_USE),
                bike("Cargo L", BikeStatus.MAINTENANCE),
                bike("Old Cargo", BikeStatus.RETIRED),
                bike(null, BikeStatus.AVAILABLE),
                bike(" ", BikeStatus.AVAILABLE)));

        assertThat(service.vehicleTypes(7L)).containsExactly("Cargo L", "Cargo S");
    }

    @Test
    @DisplayName("An unknown company is reported (404)")
    void unknownCompany() {
        assertThatThrownBy(() -> service.couriers(99L)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.vehicleTypes(99L)).isInstanceOf(ResourceNotFoundException.class);
    }
}

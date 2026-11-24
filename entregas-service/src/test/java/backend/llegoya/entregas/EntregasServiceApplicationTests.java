package backend.llegoya.entregas;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.DireccionRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import jakarta.persistence.EntityManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "spring.flyway.enabled=false"
})
class EntregasServiceApplicationTests {

    @MockitoBean
    private DepositoRepository depositoRepository;

    @MockitoBean
    private DireccionRepository direccionRepository;

    @MockitoBean
    private EntregaRepository entregaRepository;

    @MockitoBean
    private EstadoRepository estadoRepository;

    @MockitoBean
    private HistoricoEstadoEntregaRepository historicoEstadoEntregaRepository;

    @MockitoBean
    private ParadaRepository paradaRepository;

    @MockitoBean
    private VehiculoRepository vehiculoRepository;

    @MockitoBean
    private ReservaActivaRepository reservaActivaRepository;

    @MockitoBean
    private EntityManager entityManager;

    @Autowired
    private CorrelationIdFilter correlationIdFilter;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Test
    void contextLoadsConBeansDeCommons() {
        assertThat(correlationIdFilter).isNotNull();
        assertThat(globalExceptionHandler).isNotNull();
    }
}

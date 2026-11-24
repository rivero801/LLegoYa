package backend.llegoya.entregas;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.DireccionRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.IntentoFallidoPendienteRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import jakarta.persistence.EntityManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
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
    private IntentoFallidoPendienteRepository intentoFallidoPendienteRepository;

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

    @Autowired
    private MockMvc mvc;

    @Test
    void contextLoadsConBeansDeCommons() {
        assertThat(correlationIdFilter).isNotNull();
        assertThat(globalExceptionHandler).isNotNull();
    }

    @Test
    void publicaContratoOpenApiYErroresDeAutenticacionEstandarizados() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.info.title").value("LlegoYa - Servicio de Entregas"))
                .andExpect(jsonPath("$.components.securitySchemes.BearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ErrorResponseDTO").exists())
                .andExpect(jsonPath("$.paths['/entregas'].post").exists());

        mvc.perform(get("/depositos"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.path").value("/depositos"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }
}

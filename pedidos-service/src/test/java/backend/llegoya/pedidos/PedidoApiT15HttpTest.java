package backend.llegoya.pedidos;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.api.PedidoCreadoResponse;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
class PedidoApiT15HttpTest {

    private static final String PEDIDO_VALIDO = """
            {
              "idDeposito": 4,
              "destinatario": "Ana Sosa",
              "peso": 2.5,
              "volumen": 0.04,
              "valorDeclarado": 12000.0,
              "esFragil": true,
              "direccionDestino": {
                "calle": "Av. Colon",
                "altura": 1250,
                "barrio": "Alberdi",
                "ciudad": "Cordoba",
                "provincia": "Cordoba",
                "codigoPostal": "X5000",
                "latitud": -31.4125,
                "longitud": -64.1982
              }
            }
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PedidoRepository pedidoRepository;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositoClient;

    @MockitoBean
    private PedidoWriter pedidoWriter;

    @BeforeEach
    void limpiarInteracciones() {
        clearInvocations(pedidoRepository, depositoClient, pedidoWriter);
    }

    @Test
    void postPedidoDevuelveCreatedLocationEstadoInicialYToken() throws Exception {
        when(pedidoWriter.crear(any())).thenReturn(creado(42));

        mvc.perform(post("/pedidos").contentType("application/json").content(PEDIDO_VALIDO))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/pedidos/42")))
                .andExpect(jsonPath("$.pedido.nroPedido").value(42))
                .andExpect(jsonPath("$.pedido.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.tokenSeguimiento").isNotEmpty());

        verify(depositoClient).validarActivo(4);
        verify(pedidoWriter).crear(any());
    }

    @Test
    void postPedidoInvalidoDevuelveBadRequestSinPersistir() throws Exception {
        String requestInvalido = PEDIDO_VALIDO.replace("\"peso\": 2.5", "\"peso\": -2.5");

        mvc.perform(post("/pedidos").contentType("application/json").content(requestInvalido))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDACION_INVALIDA"));

        verify(depositoClient, never()).validarActivo(any());
        verify(pedidoWriter, never()).crear(any());
    }

    @Test
    void postPedidoRechazaDepositoInexistenteOInactivoSinPersistir() throws Exception {
        doThrow(new BusinessException(HttpStatus.NOT_FOUND, "RECURSO_NO_ENCONTRADO", "El depósito no existe."))
                .when(depositoClient).validarActivo(4);
        mvc.perform(post("/pedidos").contentType("application/json").content(PEDIDO_VALIDO))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECURSO_NO_ENCONTRADO"));
        verify(pedidoWriter, never()).crear(any());

        clearInvocations(depositoClient, pedidoWriter, pedidoRepository);
        doThrow(new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DEPOSITO_INCOMPATIBLE", "El depósito está inactivo."))
                .when(depositoClient).validarActivo(4);
        mvc.perform(post("/pedidos").contentType("application/json").content(PEDIDO_VALIDO))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("DEPOSITO_INCOMPATIBLE"));
        verify(pedidoWriter, never()).crear(any());
        verify(pedidoRepository, never()).save(any(Pedido.class));
    }

    @Test
    void postPedidoDevuelve503SiEntregasNoEstaDisponibleSinPersistir() throws Exception {
        doThrow(new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICIO_REMOTO_NO_DISPONIBLE", "Entregas no disponible.")).when(depositoClient).validarActivo(4);

        mvc.perform(post("/pedidos").contentType("application/json").content(PEDIDO_VALIDO))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICIO_REMOTO_NO_DISPONIBLE"));

        verify(pedidoWriter, never()).crear(any());
        verify(pedidoRepository, never()).save(any(Pedido.class));
    }

    @Test
    void getPedidosAplicaFiltroPorEstadoDepositoYCombinacion() throws Exception {
        mvc.perform(get("/pedidos").param("estado", "pendiente"))
                .andExpect(status().isOk());
        verify(pedidoRepository).findByEstadoActual("PENDIENTE");

        mvc.perform(get("/pedidos").param("idDeposito", "4"))
                .andExpect(status().isOk());
        verify(pedidoRepository).findByIdDeposito(4);

        mvc.perform(get("/pedidos").param("estado", "EN_RUTA").param("idDeposito", "4"))
                .andExpect(status().isOk());
        verify(pedidoRepository).findByEstadoActualAndIdDeposito("EN_RUTA", 4);
    }

    @Test
    void getPedidoYSeguimientoCubrenExistenteEInexistente() throws Exception {
        Pedido pedido = pedido(42, "PENDIENTE");
        when(pedidoRepository.findById(42)).thenReturn(Optional.of(pedido));
        when(pedidoRepository.findByTokenSeguimiento("token-valido")).thenReturn(Optional.of(pedido));

        mvc.perform(get("/pedidos/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));
        mvc.perform(get("/pedidos/999"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/seguimiento/token-valido"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));
        mvc.perform(get("/seguimiento/token-inexistente"))
                .andExpect(status().isNotFound());
    }

    private Pedido pedido(Integer id, String nombreEstado) {
        Direccion direccion = new Direccion("Av. Colon", 1250, null, null,
                "Alberdi", "Cordoba", "Cordoba", "X5000", -31.4125, -64.1982);
        direccion.setIdDireccion(1);
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 2.5, 0.04, 12000.0,
                true, "no-expuesto", Instant.parse("2026-01-01T12:00:00Z"));
        pedido.setNroPedido(id);
        pedido.addHistorico(new HistoricoEstadoPedido(new Estado(nombreEstado, "PEDIDO"),
                pedido.getFechaCreacion(), null));
        return pedido;
    }

    private PedidoCreadoResponse creado(Integer id) {
        Pedido pedido = pedido(id, "PENDIENTE");
        PedidoResponse response = new PedidoResponse(id, pedido.getIdDeposito(), pedido.getDestinatario(),
                pedido.getPeso(), pedido.getVolumen(), pedido.getValorDeclarado(), pedido.getEsFragil(),
                "PENDIENTE", new backend.llegoya.commons.dto.DireccionDTO(1, "Av. Colon", 1250,
                null, null, "Alberdi", "Cordoba", "Cordoba", "X5000", -31.4125, -64.1982),
                pedido.getFechaCreacion(), 0);
        return new PedidoCreadoResponse(response, "token-seguimiento-aleatorio");
    }
}

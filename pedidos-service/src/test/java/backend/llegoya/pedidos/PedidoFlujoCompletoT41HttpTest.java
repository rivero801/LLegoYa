package backend.llegoya.pedidos;

import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de flujo HTTP del módulo Pedidos para T41. Los repositorios y el gestor
 * de transacciones se simulan en memoria; la planificación y el cierre de entregas
 * se verifican en la prueba de flujo de {@code entregas-service}.
 */
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
@Tag("e2e")
class PedidoFlujoCompletoT41HttpTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PedidoRepository pedidos;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicos;

    @MockitoBean
    private DireccionRepository direcciones;

    @MockitoBean
    private EstadoRepository estados;

    @MockitoBean
    private ComandoPedidoAplicadoRepository comandos;

    @MockitoBean
    private DepositoClient depositos;

    @MockitoBean
    private PlatformTransactionManager transactionManager;

    private final Map<Integer, Pedido> pedidosStore = new HashMap<>();
    private final Map<String, ComandoPedidoAplicado> comandosStore = new HashMap<>();
    private final AtomicInteger secDireccion = new AtomicInteger(100);
    private final AtomicInteger secPedido = new AtomicInteger(4100);
    private final AtomicInteger secHistorico = new AtomicInteger(1);

    @BeforeEach
    void configurarAlmacenEnMemoria() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        pedidosStore.clear();
        comandosStore.clear();
        secDireccion.set(100);
        secPedido.set(4100);
        secHistorico.set(1);

        doNothing().when(depositos).validarActivo(anyInt());

        when(estados.findByNombreAndAmbito(anyString(), eq("PEDIDO")))
                .thenAnswer(call -> Optional.of(new Estado(call.getArgument(0), "PEDIDO")));

        when(direcciones.save(any(Direccion.class))).thenAnswer(call -> {
            Direccion dir = call.getArgument(0);
            if (dir.getIdDireccion() == null) {
                dir.setIdDireccion(secDireccion.getAndIncrement());
            }
            return dir;
        });

        when(pedidos.save(any(Pedido.class))).thenAnswer(call -> {
            Pedido p = call.getArgument(0);
            if (p.getNroPedido() == null) {
                p.setNroPedido(secPedido.getAndIncrement());
            }
            for (HistoricoEstadoPedido h : p.getHistoricos()) {
                if (h.getIdHistoricoEstado() == null) {
                    asignarIdHistorico(h, secHistorico.getAndIncrement());
                }
            }
            pedidosStore.put(p.getNroPedido(), p);
            return p;
        });

        when(pedidos.findById(anyInt())).thenAnswer(call -> Optional.ofNullable(pedidosStore.get(call.getArgument(0))));
        when(pedidos.findWithLockByNroPedido(anyInt()))
                .thenAnswer(call -> Optional.ofNullable(pedidosStore.get(call.getArgument(0))));
        when(pedidos.existsById(anyInt())).thenAnswer(call -> pedidosStore.containsKey(call.getArgument(0)));
        when(pedidos.findEstadoActualByNroPedido(anyInt())).thenAnswer(call ->
                Optional.ofNullable(pedidosStore.get(call.getArgument(0)))
                        .map(Pedido::getEstadoActual)
                        .map(Estado::getNombre));
        when(pedidos.findByTokenSeguimiento(anyString())).thenAnswer(call -> {
            String token = call.getArgument(0);
            return pedidosStore.values().stream()
                    .filter(p -> token.equals(p.getTokenSeguimiento()))
                    .findFirst();
        });
        when(pedidos.findAllById(anyIterable())).thenAnswer(call -> {
            Iterable<Integer> ids = call.getArgument(0);
            return java.util.stream.StreamSupport.stream(ids.spliterator(), false)
                    .map(pedidosStore::get)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        });

        when(historicos.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(anyInt()))
                .thenAnswer(call -> {
                    Pedido p = pedidosStore.get(call.getArgument(0));
                    if (p == null) {
                        return List.of();
                    }
                    return p.getHistoricos().stream()
                            .sorted(Comparator.comparing(HistoricoEstadoPedido::getFechaInicio)
                                    .thenComparing(h -> h.getIdHistoricoEstado() == null ? 0 : h.getIdHistoricoEstado()))
                            .toList();
                });

        when(comandos.save(any(ComandoPedidoAplicado.class))).thenAnswer(call -> {
            ComandoPedidoAplicado cmd = call.getArgument(0);
            comandosStore.put(cmd.getCodParada() + ":" + cmd.getTipo(), cmd);
            return cmd;
        });
        when(comandos.findByCodParadaAndTipo(anyInt(), anyString())).thenAnswer(call ->
                Optional.ofNullable(comandosStore.get(call.getArgument(0) + ":" + call.getArgument(1))));
        when(comandos.existsByCodParadaAndTipo(anyInt(), anyString())).thenAnswer(call ->
                comandosStore.containsKey(call.getArgument(0) + ":" + call.getArgument(1)));
        when(comandos.findByPedido_NroPedidoAndTipo(anyInt(), anyString())).thenAnswer(call -> {
            Integer nroPedido = call.getArgument(0);
            String tipo = call.getArgument(1);
            return comandosStore.values().stream()
                    .filter(c -> c.getPedido() != null
                            && nroPedido.equals(c.getPedido().getNroPedido())
                            && tipo.equals(c.getTipo()))
                    .findFirst();
        });
        when(comandos.findByPedido_NroPedidoAndIdEntregaAndTipo(anyInt(), anyInt(), anyString())).thenAnswer(call -> {
            Integer nroPedido = call.getArgument(0);
            Integer idEntrega = call.getArgument(1);
            String tipo = call.getArgument(2);
            return comandosStore.values().stream()
                    .filter(c -> c.getPedido() != null
                            && nroPedido.equals(c.getPedido().getNroPedido())
                            && idEntrega.equals(c.getIdEntrega())
                            && tipo.equals(c.getTipo()))
                    .findFirst();
        });
    }

    @Test
    @WithMockUser(roles = {"OPERADOR_LOGISTICO", "INTERNAL_SERVICE"})
    void flujoCompletoDeEntregaExitosaDesdeAltaHastaSeguimientoYHistorial() throws Exception {
        // 1. Alta del pedido -> PENDIENTE
        MvcResult alta = mvc.perform(post("/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Lucia Fernandez", 4.5)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.pedido.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.pedido.cantIntentosFallidos").value(0))
                .andReturn();

        JsonNode altaJson = JSON.readTree(alta.getResponse().getContentAsString());
        int nroPedido = altaJson.path("pedido").path("nroPedido").asInt();
        String tokenSeguimiento = altaJson.path("tokenSeguimiento").asText();
        assertThat(tokenSeguimiento).isNotBlank();

        // 2. Edición válida mientras está PENDIENTE
        mvc.perform(put("/pedidos/{id}", nroPedido)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Lucia Fernandez Actualizada", 5.0)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.destinatario").value("Lucia Fernandez Actualizada"))
                .andExpect(jsonPath("$.peso").value(5.0))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));

        // 3. Consulta por lote desde entregas-service antes de planificar
        mvc.perform(get("/pedidos").param("ids", String.valueOf(nroPedido)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].nroPedido").value(nroPedido))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[0].peso").value(5.0));

        // 4. Inicio de ruta -> EN_RUTA (incluye reintento idempotente)
        for (int intento = 0; intento < 2; intento++) {
            mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                            .header("X-Idempotency-Key", "parada-701-inicio-ruta")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"idEntrega": 70, "codParada": 701}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("EN_RUTA"));
        }

        // 5. Mientras está EN_RUTA no admite modificación ni cancelación
        mvc.perform(put("/pedidos/{id}", nroPedido)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Otro Destinatario", 3.0)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));

        mvc.perform(patch("/pedidos/{id}/cancelacion", nroPedido))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));

        // 6. Confirmación de entrega exitosa -> ENTREGADO (incluye reintento idempotente)
        String fechaEntrega = Instant.now().plusSeconds(5).toString();
        String bodyEntrega = """
                {"idEntrega": 70, "codParada": 701, "fechaEntrega": "%s"}
                """.formatted(fechaEntrega);
        for (int intento = 0; intento < 2; intento++) {
            mvc.perform(patch("/pedidos/{id}/entrega", nroPedido)
                            .header("X-Idempotency-Key", "parada-701-entrega")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(bodyEntrega))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.estado").value("ENTREGADO"));
        }

        // 7. Verificación de seguimiento público (sin datos personales) e historial cronológico
        mvc.perform(get("/seguimiento/{token}", tokenSeguimiento))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(nroPedido))
                .andExpect(jsonPath("$.estado").value("ENTREGADO"))
                .andExpect(jsonPath("$.destinatario").doesNotExist())
                .andExpect(jsonPath("$.direccionDestino").doesNotExist());

        mvc.perform(get("/pedidos/{id}/historial-estados", nroPedido))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[1].estado").value("EN_RUTA"))
                .andExpect(jsonPath("$[2].estado").value("ENTREGADO"))
                .andExpect(jsonPath("$[2].fechaFin").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    @WithMockUser(roles = {"OPERADOR_LOGISTICO", "INTERNAL_SERVICE"})
    void flujoCompletoDeTresIntentosFallidosReplanificacionesYDevolucionTerminal() throws Exception {
        MvcResult alta = mvc.perform(post("/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Carlos Gomez", 3.2)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode altaJson = JSON.readTree(alta.getResponse().getContentAsString());
        int nroPedido = altaJson.path("pedido").path("nroPedido").asInt();
        String tokenSeguimiento = altaJson.path("tokenSeguimiento").asText();

        // Intento 1: EN_RUTA -> intento fallido -> vuelve a PENDIENTE con contador = 1
        mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-801-inicio-ruta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idEntrega": 81, "codParada": 801}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("EN_RUTA"));

        mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                        .header("X-Idempotency-Key", "parada-801-fallo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idEntrega": 81,
                                  "codParada": 801,
                                  "motivo": "Destinatario ausente",
                                  "fechaIntento": "2026-11-21T10:15:00Z"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cantIntentosFallidos").value(1));

        // Intento 2 (replanificado): EN_RUTA -> intento fallido -> vuelve a PENDIENTE con contador = 2
        mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-802-inicio-ruta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idEntrega": 82, "codParada": 802}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("EN_RUTA"));

        mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                        .header("X-Idempotency-Key", "parada-802-fallo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "idEntrega": 82,
                                  "codParada": 802,
                                  "motivo": "Domicilio cerrado",
                                  "fechaIntento": "2026-11-22T11:30:00Z"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.cantIntentosFallidos").value(2));

        // Intento 3 (replanificado): EN_RUTA -> tercer intento fallido -> pasa a DEVUELTO (terminal)
        mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-803-inicio-ruta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idEntrega": 83, "codParada": 803}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("EN_RUTA"));

        String tercerFallo = """
                {
                  "idEntrega": 83,
                  "codParada": 803,
                  "motivo": "Rechazado en puerta",
                  "fechaIntento": "2026-11-23T16:00:00Z"
                }
                """;
        mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                        .header("X-Idempotency-Key", "parada-803-fallo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tercerFallo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DEVUELTO"))
                .andExpect(jsonPath("$.cantIntentosFallidos").value(3));

        // Repetir el tercer fallo reconoce el mismo comando sin aplicar un cuarto intento.
        mvc.perform(patch("/pedidos/{id}/intento-fallido", nroPedido)
                        .header("X-Idempotency-Key", "parada-803-fallo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tercerFallo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DEVUELTO"))
                .andExpect(jsonPath("$.cantIntentosFallidos").value(3));

        // Un pedido DEVUELTO no puede volver a iniciar ruta
        mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-804-inicio-ruta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idEntrega": 84, "codParada": 804}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));

        // Seguimiento público e historial completo de 7 transiciones
        mvc.perform(get("/seguimiento/{token}", tokenSeguimiento))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DEVUELTO"));

        mvc.perform(get("/pedidos/{id}/historial-estados", nroPedido))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[1].estado").value("EN_RUTA"))
                .andExpect(jsonPath("$[2].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[3].estado").value("EN_RUTA"))
                .andExpect(jsonPath("$[4].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[5].estado").value("EN_RUTA"))
                .andExpect(jsonPath("$[6].estado").value("DEVUELTO"));
    }

    @Test
    @WithMockUser(roles = {"OPERADOR_LOGISTICO", "INTERNAL_SERVICE"})
    void flujoCompletoDeCancelacionEnEstadoPendienteBloqueaOperacionesPosteriores() throws Exception {
        MvcResult alta = mvc.perform(post("/pedidos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Marta Diaz", 1.8)))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode altaJson = JSON.readTree(alta.getResponse().getContentAsString());
        int nroPedido = altaJson.path("pedido").path("nroPedido").asInt();
        String tokenSeguimiento = altaJson.path("tokenSeguimiento").asText();

        mvc.perform(patch("/pedidos/{id}/cancelacion", nroPedido))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADO"));

        mvc.perform(put("/pedidos/{id}", nroPedido)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crearPedidoJson("Marta Diaz", 2.0)))
                .andExpect(status().isConflict());

        mvc.perform(patch("/pedidos/{id}/inicio-ruta", nroPedido)
                        .header("X-Idempotency-Key", "parada-901-inicio-ruta")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"idEntrega": 90, "codParada": 901}
                                """))
                .andExpect(status().isConflict());

        mvc.perform(get("/seguimiento/{token}", tokenSeguimiento))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADO"));

        mvc.perform(get("/pedidos/{id}/historial-estados", nroPedido))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$[1].estado").value("CANCELADO"));
    }

    private static String crearPedidoJson(String destinatario, double peso) {
        return """
                {
                  "idDeposito": 4,
                  "destinatario": "%s",
                  "peso": %s,
                  "volumen": 0.05,
                  "valorDeclarado": 15000.0,
                  "esFragil": false,
                  "direccionDestino": {
                    "calle": "Av. Rafael Nunez",
                    "altura": 4541,
                    "barrio": "Cerro de las Rosas",
                    "ciudad": "Cordoba",
                    "provincia": "Cordoba",
                    "codigoPostal": "X5009",
                    "latitud": -31.3675,
                    "longitud": -64.2348
                  }
                }
                """.formatted(destinatario, peso);
    }

    private static void asignarIdHistorico(HistoricoEstadoPedido historico, int id) {
        try {
            var field = HistoricoEstadoPedido.class.getDeclaredField("idHistoricoEstado");
            field.setAccessible(true);
            field.set(historico, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}

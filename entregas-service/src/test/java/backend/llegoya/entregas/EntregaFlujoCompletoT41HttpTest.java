package backend.llegoya.entregas;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pruebas de integración HTTP del flujo de entregas T41, con persistencia H2 y un servidor HTTP
 * simulado para {@code pedidos-service}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.jpa.open-in-view=false", "server.address=127.0.0.1"})
@Tag("e2e")
class EntregaFlujoCompletoT41HttpTest {

    private static final String MATRICULA = "TT410AA";
    private static final String OPERADOR = "OPERADOR_LOGISTICO";
    private static final String REPARTIDOR = "REPARTIDOR";
    private static final int PEDIDO_1 = 94101;
    private static final int PEDIDO_2 = 94102;
    private static final int PEDIDO_REPLAN = 94103;
    private static final int PEDIDO_TERCER_FALLO = 94104;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Proveedores STUB = new Proveedores();

    @LocalServerPort
    private int puerto;

    @Autowired
    private JdbcTemplate db;

    private int direccion;
    private int deposito;

    @DynamicPropertySource
    static void configurarProveedores(DynamicPropertyRegistry propiedades) {
        propiedades.add("llegoya.security.jwt.issuer", STUB::issuer);
        propiedades.add("llegoya.security.jwt.jwk-set-uri", () -> STUB.url() + "/certs");
        propiedades.add("PEDIDOS_BASE_URL", STUB::url);
        propiedades.add("LLEGOYA_TOKEN_URI", () -> STUB.url() + "/token");
        propiedades.add("LLEGOYA_ENTREGAS_CLIENT_SECRET", () -> "secreto-t41-local");
        propiedades.add("NOMINATIM_ENABLED", () -> true);
        propiedades.add("NOMINATIM_BASE_URL", STUB::url);
        propiedades.add("OSRM_BASE_URL", STUB::url);
        propiedades.add("OPEN_METEO_BASE_URL", STUB::url);
    }

    @BeforeEach
    void prepararEscenario() {
        direccion = 0;
        deposito = 0;
        direccion = insertarYObtenerId("""
                INSERT INTO direccion(calle, altura, ciudad, provincia, latitud, longitud)
                VALUES ('Colectora Circunvalacion', 2750, 'Cordoba', 'Cordoba', -31.4, -64.1)
                """);
        deposito = insertarYObtenerId("INSERT INTO deposito(id_direccion, nombre, activo) VALUES (?, ?, TRUE)",
                direccion, "Deposito T41");
        db.update("""
                INSERT INTO vehiculo (cod_matricula, id_deposito, id_estado, capacidad_peso, capacidad_volumen)
                SELECT ?, ?, id_estado, 1000, 10 FROM estado WHERE nombre = 'DISPONIBLE' AND ambito = 'VEHICULO'
                """, MATRICULA, deposito);
        STUB.reiniciar(deposito);
    }

    @AfterEach
    void limpiarDatos() {
        STUB.limpiarSincronizacion();
        if (deposito != 0) {
            String entregasVehiculo = "SELECT id_entrega FROM entrega WHERE cod_matricula = ?";
            db.update("DELETE FROM reserva_pedido_activa WHERE id_entrega IN (" + entregasVehiculo + ")", MATRICULA);
            db.update("DELETE FROM reserva_vehiculo_activa WHERE id_entrega IN (" + entregasVehiculo + ")", MATRICULA);
            db.update("DELETE FROM parada WHERE id_entrega IN (" + entregasVehiculo + ")", MATRICULA);
            db.update("DELETE FROM historico_estado_entregas WHERE id_entrega IN (" + entregasVehiculo + ")", MATRICULA);
            db.update("DELETE FROM entrega WHERE cod_matricula = ?", MATRICULA);
            db.update("DELETE FROM vehiculo WHERE cod_matricula = ?", MATRICULA);
            db.update("DELETE FROM deposito WHERE id_deposito = ?", deposito);
        }
        if (direccion != 0) {
            db.update("DELETE FROM direccion WHERE id_direccion = ?", direccion);
        }
    }

    @AfterAll
    static void liberarRecursos() {
        STUB.cerrar();
        HTTP.close();
    }

    @Test
    void flujoCompletoDeEntregaMultiParadaDesdePlanificacionHastaCierre() throws Exception {
        // 1. Planificar entrega con 2 pedidos -> PLANIFICADO
        var respPlanificacion = post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR);
        assertThat(respPlanificacion.statusCode()).isEqualTo(201);
        JsonNode planificada = JSON.readTree(respPlanificacion.body());
        int idEntrega = planificada.path("idEntrega").asInt();
        assertThat(planificada.path("estado").asText()).isEqualTo("PLANIFICADO");
        assertThat(planificada.path("paradas")).hasSize(2);

        int codParada1 = planificada.path("paradas").get(0).path("codParada").asInt();
        int nroPedidoParada1 = planificada.path("paradas").get(0).path("nroPedido").asInt();
        int codParada2 = planificada.path("paradas").get(1).path("codParada").asInt();
        int nroPedidoParada2 = planificada.path("paradas").get(1).path("nroPedido").asInt();

        // 2. Consultar detalle, ruta y paradas antes de iniciar
        var respDetalle = get("/entregas/" + idEntrega, OPERADOR);
        assertThat(respDetalle.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(respDetalle.body()).path("estado").asText()).isEqualTo("PLANIFICADO");

        var respRuta = get("/entregas/" + idEntrega + "/ruta", OPERADOR);
        assertThat(respRuta.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(respRuta.body()).path("distanciaMetros").asDouble()).isPositive();

        var respParadas = get("/entregas/" + idEntrega + "/paradas", OPERADOR);
        assertThat(respParadas.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(respParadas.body())).hasSize(2);

        // 3. Iniciar entrega como REPARTIDOR -> EN_CURSO, vehículo EN_VIAJE y pedidos EN_RUTA
        var respInicio = patch("/entregas/" + idEntrega + "/inicio", null, REPARTIDOR);
        assertThat(respInicio.statusCode()).isEqualTo(200);
        assertThat(estadoActualEntrega(idEntrega)).isEqualTo("EN_CURSO");
        assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("EN_VIAJE");
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_1, "EN_RUTA").containsEntry(PEDIDO_2, "EN_RUTA");
        assertThat(STUB.iniciosPedidos).hasSize(2);

        // 4. No se puede cerrar la entrega mientras queden paradas PENDIENTE
        var cierrePrematuro = patch("/entregas/" + idEntrega + "/cierre", "{}", REPARTIDOR);
        assertThat(cierrePrematuro.statusCode()).isEqualTo(409);

        // 5. Registrar entrega exitosa de ambas paradas -> ENTREGADA y pedidos ENTREGADO
        var respParada1 = patch("/paradas/" + codParada1 + "/entrega", null, REPARTIDOR);
        assertThat(respParada1.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(respParada1.body()).path("estado").asText()).isEqualTo("ENTREGADA");
        assertThat(STUB.estadosPedidos).containsEntry(nroPedidoParada1, "ENTREGADO");
        var reintentoParada1 = patch("/paradas/" + codParada1 + "/entrega", null, REPARTIDOR);
        assertThat(reintentoParada1.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(reintentoParada1.body()).path("estado").asText()).isEqualTo("ENTREGADA");
        assertThat(STUB.confirmacionesPedidos).hasSize(1);

        // Aún falta la segunda parada: el cierre debe seguir rechazándose
        assertThat(patch("/entregas/" + idEntrega + "/cierre", "{}", REPARTIDOR).statusCode()).isEqualTo(409);

        var respParada2 = patch("/paradas/" + codParada2 + "/entrega", null, REPARTIDOR);
        assertThat(respParada2.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(respParada2.body()).path("estado").asText()).isEqualTo("ENTREGADA");
        assertThat(STUB.estadosPedidos).containsEntry(nroPedidoParada2, "ENTREGADO");

        // 6. Cerrar entrega sin mantenimiento -> FINALIZADO y vehículo vuelve a DISPONIBLE
        var respCierre = patch("/entregas/" + idEntrega + "/cierre", """
                {"requiereMantenimiento":false}
                """, REPARTIDOR);
        assertThat(respCierre.statusCode()).isEqualTo(200);
        JsonNode finalizada = JSON.readTree(respCierre.body());
        assertThat(finalizada.path("estado").asText()).isEqualTo("FINALIZADO");
        assertThat(finalizada.path("fechaFin").isTextual()).isTrue();
        assertThat(estadoActualEntrega(idEntrega)).isEqualTo("FINALIZADO");
        assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("DISPONIBLE");
        var cierreDuplicado = patch("/entregas/" + idEntrega + "/cierre", """
                {"requiereMantenimiento":false}
                """, REPARTIDOR);
        assertThat(cierreDuplicado.statusCode()).isEqualTo(409);
        assertThat(JSON.readTree(cierreDuplicado.body()).path("code").asText())
                .isEqualTo("TRANSICION_ESTADO_INVALIDA");

        var historial = db.queryForList("""
                SELECT estado.nombre FROM historico_estado_entregas h
                JOIN estado USING (id_estado)
                WHERE h.id_entrega = ?
                ORDER BY h.fecha_inicio, h.id_historico_estado
                """, String.class, idEntrega);
        assertThat(historial).containsExactly("PLANIFICADO", "EN_CURSO", "FINALIZADO");
    }

    @Test
    void flujoCompletoDeIntentoFallidoCierreYReplanificacionExitosaDelPedido() throws Exception {
        // 1. Primera entrega: planificar e iniciar recorrido
        var respPlan1 = post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_REPLAN), OPERADOR);
        assertThat(respPlan1.statusCode()).isEqualTo(201);
        JsonNode entrega1 = JSON.readTree(respPlan1.body());
        assertThat(entrega1.path("paradas")).hasSize(1);
        int idEntrega1 = entrega1.path("idEntrega").asInt();
        int codParada1 = entrega1.path("paradas").get(0).path("codParada").asInt();

        assertThat(patch("/entregas/" + idEntrega1 + "/inicio", null, REPARTIDOR).statusCode()).isEqualTo(200);
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_REPLAN, "EN_RUTA");

        // 2. Registrar intento fallido en la parada -> parada FALLIDA y pedido vuelve a PENDIENTE en stub
        var respFallo = patch("/paradas/" + codParada1 + "/fallo",
                """
                        {"motivo":"Destinatario ausente en primer intento"}
                        """, REPARTIDOR);
        assertThat(respFallo.statusCode()).isEqualTo(200);
        JsonNode paradaFallida = JSON.readTree(respFallo.body());
        assertThat(paradaFallida.path("estado").asText()).isEqualTo("FALLIDA");
        assertThat(paradaFallida.path("motivoFallo").asText()).isEqualTo("Destinatario ausente en primer intento");
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_REPLAN, "PENDIENTE");
        assertThat(STUB.fallosPedidos).singleElement().satisfies(registro ->
                assertThat(registro).contains(PEDIDO_REPLAN + ":" + idEntrega1 + ":" + codParada1
                        + ":parada-" + codParada1 + "-fallo"));
        var reintentoFallo = patch("/paradas/" + codParada1 + "/fallo",
                """
                        {"motivo":"Destinatario ausente en primer intento"}
                        """, REPARTIDOR);
        assertThat(reintentoFallo.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(reintentoFallo.body()).path("estado").asText()).isEqualTo("FALLIDA");
        assertThat(STUB.fallosPedidos).hasSize(1);

        // 3. Cerrar primera entrega -> FINALIZADO y vehículo DISPONIBLE
        var cierre1 = patch("/entregas/" + idEntrega1 + "/cierre", null, OPERADOR);
        assertThat(cierre1.statusCode()).isEqualTo(200);
        assertThat(estadoActualEntrega(idEntrega1)).isEqualTo("FINALIZADO");
        assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("DISPONIBLE");

        // 4. Replanificar el mismo pedido en una segunda entrega y completarla con éxito
        var respPlan2 = post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_REPLAN), OPERADOR);
        assertThat(respPlan2.statusCode()).isEqualTo(201);
        JsonNode entrega2 = JSON.readTree(respPlan2.body());
        int idEntrega2 = entrega2.path("idEntrega").asInt();
        int codParada2 = entrega2.path("paradas").get(0).path("codParada").asInt();
        assertThat(idEntrega2).isNotEqualTo(idEntrega1);

        assertThat(patch("/entregas/" + idEntrega2 + "/inicio", null, REPARTIDOR).statusCode()).isEqualTo(200);
        assertThat(patch("/paradas/" + codParada2 + "/entrega", null, REPARTIDOR).statusCode()).isEqualTo(200);
        assertThat(patch("/entregas/" + idEntrega2 + "/cierre", null, REPARTIDOR).statusCode()).isEqualTo(200);

        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_REPLAN, "ENTREGADO");
        assertThat(estadoActualEntrega(idEntrega2)).isEqualTo("FINALIZADO");
        assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("DISPONIBLE");

        // 5. Ambas paradas históricas persisten para el mismo nro_pedido
        var estadosParadasPedido = db.queryForList("""
                SELECT estado.nombre FROM parada JOIN estado USING (id_estado)
                WHERE nro_pedido = ? ORDER BY cod_parada
                """, String.class, PEDIDO_REPLAN);
        assertThat(estadosParadasPedido).containsExactly("FALLIDA", "ENTREGADA");
    }

    @Test
    void tercerFalloCierraEntregaYBloqueaUnaNuevaPlanificacion() throws Exception {
        var entregasCerradas = new ArrayList<Integer>();

        for (int intento = 1; intento <= 3; intento++) {
            var respuestaPlanificacion = post(
                    "/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_TERCER_FALLO), OPERADOR);
            assertThat(respuestaPlanificacion.statusCode()).isEqualTo(201);
            JsonNode entrega = JSON.readTree(respuestaPlanificacion.body());
            assertThat(entrega.path("paradas")).hasSize(1);
            int idEntrega = entrega.path("idEntrega").asInt();
            int codParada = entrega.path("paradas").get(0).path("codParada").asInt();
            entregasCerradas.add(idEntrega);

            assertThat(patch("/entregas/" + idEntrega + "/inicio", null, REPARTIDOR).statusCode())
                    .isEqualTo(200);
            assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_TERCER_FALLO, "EN_RUTA");

            String cuerpoFallo = JSON.writeValueAsString(Map.of("motivo", "Fallo controlado " + intento));
            var respuestaFallo = patch("/paradas/" + codParada + "/fallo", cuerpoFallo, REPARTIDOR);
            assertThat(respuestaFallo.statusCode()).isEqualTo(200);
            assertThat(JSON.readTree(respuestaFallo.body()).path("estado").asText()).isEqualTo("FALLIDA");

            String estadoPedido = intento == 3 ? "DEVUELTO" : "PENDIENTE";
            assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_TERCER_FALLO, estadoPedido);
            assertThat(STUB.intentosPedidos).containsEntry(PEDIDO_TERCER_FALLO, intento);

            var respuestaCierre = patch("/entregas/" + idEntrega + "/cierre", null, REPARTIDOR);
            assertThat(respuestaCierre.statusCode()).isEqualTo(200);
            assertThat(estadoActualEntrega(idEntrega)).isEqualTo("FINALIZADO");
            assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("DISPONIBLE");
        }

        assertThat(STUB.fallosPedidos).hasSize(3);
        var estadosParadas = db.queryForList("""
                SELECT estado.nombre FROM parada JOIN estado USING (id_estado)
                WHERE nro_pedido = ? ORDER BY cod_parada
                """, String.class, PEDIDO_TERCER_FALLO);
        assertThat(estadosParadas).containsExactly("FALLIDA", "FALLIDA", "FALLIDA");

        var planificacionPosterior = post(
                "/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_TERCER_FALLO), OPERADOR);
        assertThat(planificacionPosterior.statusCode()).isEqualTo(409);
        assertThat(JSON.readTree(planificacionPosterior.body()).path("code").asText())
                .isEqualTo("PEDIDO_YA_COMPROMETIDO");
        assertThat(entregasCerradas).hasSize(3).doesNotHaveDuplicates();
    }

    @Test
    void cierreConMantenimientoActualizaVehiculoYRespuesta() throws Exception {
        var planificacion = post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_1), OPERADOR);
        assertThat(planificacion.statusCode()).isEqualTo(201);
        JsonNode entrega = JSON.readTree(planificacion.body());
        int idEntrega = entrega.path("idEntrega").asInt();
        int codParada = entrega.path("paradas").get(0).path("codParada").asInt();

        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, REPARTIDOR).statusCode())
                .isEqualTo(200);
        assertThat(patch("/paradas/" + codParada + "/entrega", null, REPARTIDOR).statusCode())
                .isEqualTo(200);

        var cierre = patch("/entregas/" + idEntrega + "/cierre", """
                {"requiereMantenimiento":true}
                """, REPARTIDOR);
        assertThat(cierre.statusCode()).isEqualTo(200);
        JsonNode respuesta = JSON.readTree(cierre.body());
        assertThat(respuesta.path("idEntrega").asInt()).isEqualTo(idEntrega);
        assertThat(respuesta.path("estado").asText()).isEqualTo("FINALIZADO");
        assertThat(respuesta.path("matricula").asText()).isEqualTo(MATRICULA);
        assertThat(respuesta.path("fechaFin").isTextual()).isTrue();
        assertThat(estadoActualEntrega(idEntrega)).isEqualTo("FINALIZADO");

        var consultaVehiculo = get("/vehiculos/" + MATRICULA, OPERADOR);
        assertThat(consultaVehiculo.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(consultaVehiculo.body()).path("estado").asText())
                .isEqualTo("EN_MANTENIMIENTO");
        assertThat(estadoActualVehiculo(MATRICULA)).isEqualTo("EN_MANTENIMIENTO");

        var cierreDuplicado = patch("/entregas/" + idEntrega + "/cierre", """
                {"requiereMantenimiento":true}
                """, REPARTIDOR);
        assertThat(cierreDuplicado.statusCode()).isEqualTo(409);
        assertThat(JSON.readTree(cierreDuplicado.body()).path("code").asText())
                .isEqualTo("TRANSICION_ESTADO_INVALIDA");
    }

    @Test
    void operadorNoPuedeIniciarUnaEntrega() throws Exception {
        var respuesta = patch("/entregas/1/inicio", null, OPERADOR);

        assertThat(respuesta.statusCode()).isEqualTo(403);
        assertThat(JSON.readTree(respuesta.body()).path("code").asText())
                .isEqualTo("ACCESO_DENEGADO");
    }

    @Test
    void planificacionesConcurrentesNoAsignanElMismoVehiculoDosVeces() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var inicio = new CountDownLatch(1);
        STUB.sincronizarConsultasPedidos(2);

        try {
            var primera = executor.submit(() -> {
                if (!inicio.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("No se liberó el inicio de la primera planificación.");
                }
                return post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_1), OPERADOR);
            });
            var segunda = executor.submit(() -> {
                if (!inicio.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("No se liberó el inicio de la segunda planificación.");
                }
                return post("/entregas", solicitudPlanificacion(MATRICULA, PEDIDO_2), OPERADOR);
            });
            inicio.countDown();

            var respuestaPrimera = primera.get(45, TimeUnit.SECONDS);
            var respuestaSegunda = segunda.get(45, TimeUnit.SECONDS);
            assertThat(List.of(respuestaPrimera.statusCode(), respuestaSegunda.statusCode()))
                    .containsExactlyInAnyOrder(201, 409);

            var conflicto = respuestaPrimera.statusCode() == 409 ? respuestaPrimera : respuestaSegunda;
            assertThat(JSON.readTree(conflicto.body()).path("code").asText())
                    .isEqualTo("VEHICULO_NO_DISPONIBLE");
            Long entregasActivas = db.queryForObject("""
                    SELECT COUNT(DISTINCT h.id_entrega)
                    FROM historico_estado_entregas h
                    JOIN entrega e ON e.id_entrega = h.id_entrega
                    JOIN estado s ON s.id_estado = h.id_estado
                    WHERE e.cod_matricula = ?
                      AND h.fecha_fin IS NULL
                      AND s.nombre IN ('PLANIFICADO', 'EN_CURSO')
                    """, Long.class, MATRICULA);
            assertThat(entregasActivas).isEqualTo(1L);
        } finally {
            inicio.countDown();
            STUB.limpiarSincronizacion();
            executor.shutdownNow();
        }
    }

    private String estadoActualEntrega(int idEntrega) {
        return db.queryForObject("""
                SELECT estado.nombre FROM historico_estado_entregas h
                JOIN estado USING (id_estado)
                WHERE h.id_entrega = ? AND h.fecha_fin IS NULL
                """, String.class, idEntrega);
    }

    private String estadoActualVehiculo(String matricula) {
        return db.queryForObject("""
                SELECT estado.nombre FROM vehiculo JOIN estado USING (id_estado)
                WHERE cod_matricula = ?
                """, String.class, matricula);
    }

    private int insertarYObtenerId(String sql, Object... parametros) {
        var keyHolder = new GeneratedKeyHolder();
        db.update(conexion -> {
            var statement = conexion.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < parametros.length; i++) {
                statement.setObject(i + 1, parametros[i]);
            }
            return statement;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("La inserción no devolvió clave generada.");
        }
        return key.intValue();
    }

    private String solicitudPlanificacion(String matricula, Integer... pedidos) {
        return JSON.writeValueAsString(Map.of(
                "idDeposito", deposito,
                "codMatricula", matricula,
                "pedidosIds", pedidos));
    }

    private HttpResponse<String> get(String ruta, String rol) throws Exception {
        var request = HttpRequest.newBuilder(url(puerto, ruta))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + STUB.jwt(rol))
                .GET()
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String ruta, String body, String rol) throws Exception {
        var request = HttpRequest.newBuilder(url(puerto, ruta))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + STUB.jwt(rol))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> patch(String ruta, String body, String rol) throws Exception {
        var request = HttpRequest.newBuilder(url(puerto, ruta))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + STUB.jwt(rol));
        if (body == null) {
            request.method("PATCH", HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(body));
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static URI url(int puerto, String ruta) {
        return URI.create("http://127.0.0.1:" + puerto + ruta);
    }

    private static Instant hora(String valor) {
        return LocalDateTime.parse(valor).toInstant(ZoneOffset.UTC);
    }

    private static final class Proveedores {
        final HttpServer servidor;
        final RSAKey firma;
        final ExecutorService servidorExecutor = Executors.newCachedThreadPool();
        final List<String> iniciosPedidos = new CopyOnWriteArrayList<>();
        final List<String> confirmacionesPedidos = new CopyOnWriteArrayList<>();
        final List<String> fallosPedidos = new CopyOnWriteArrayList<>();
        final Map<Integer, String> estadosPedidos = new ConcurrentHashMap<>();
        final Map<Integer, Integer> intentosPedidos = new ConcurrentHashMap<>();
        volatile int deposito;
        volatile CyclicBarrier sincronizadorConsultas;

        Proveedores() {
            try {
                firma = new RSAKeyGenerator(2048).keyID("t41").generate();
                servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                servidor.setExecutor(servidorExecutor);
                servidor.createContext("/certs", ex -> responder(ex, 200,
                        "{\"keys\":[" + firma.toPublicJWK().toJSONString() + "]}"));
                servidor.createContext("/token", ex -> responder(ex, 200,
                        """
                                {"access_token":"token-tecnico-t41","token_type":"Bearer","expires_in":120}
                                """));
                servidor.createContext("/pedidos", this::pedidos);
                servidor.createContext("/search", ex -> responder(ex, 200,
                        "[{\"lat\":\"-31.4\",\"lon\":\"-64.1\"}]"));
                servidor.createContext("/trip/v1/driving/", this::rutear);
                servidor.createContext("/v1/forecast", this::pronostico);
                servidor.start();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        String url() {
            return "http://127.0.0.1:" + servidor.getAddress().getPort();
        }

        String issuer() {
            return url() + "/realms/llegoya";
        }

        void cerrar() {
            servidor.stop(0);
            servidorExecutor.shutdownNow();
        }

        void sincronizarConsultasPedidos(int participantes) {
            sincronizadorConsultas = new CyclicBarrier(participantes);
        }

        void limpiarSincronizacion() {
            sincronizadorConsultas = null;
        }

        private void esperarConsultasSincronizadas() {
            CyclicBarrier barrera = sincronizadorConsultas;
            if (barrera == null) {
                return;
            }
            try {
                barrera.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Se interrumpió la sincronización de consultas de pedidos.",
                        exception);
            } catch (BrokenBarrierException | TimeoutException exception) {
                throw new IllegalStateException("No llegaron todas las consultas de pedidos concurrentes.",
                        exception);
            } finally {
                if (sincronizadorConsultas == barrera) {
                    sincronizadorConsultas = null;
                }
            }
        }

        String jwt(String rol) throws Exception {
            var claims = new JWTClaimsSet.Builder()
                    .issuer(issuer())
                    .subject("prueba-t41")
                    .audience("llegoya-api")
                    .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                    .claim("typ", "Bearer")
                    .claim("azp", "llegoya-web")
                    .claim("realm_access", Map.of("roles", List.of(rol)))
                    .build();
            var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(firma.getKeyID()).build(), claims);
            token.sign(new RSASSASigner(firma));
            return token.serialize();
        }

        void reiniciar(int idDeposito) {
            deposito = idDeposito;
            iniciosPedidos.clear();
            confirmacionesPedidos.clear();
            fallosPedidos.clear();
            estadosPedidos.clear();
            intentosPedidos.clear();
            estadosPedidos.put(PEDIDO_1, "PENDIENTE");
            estadosPedidos.put(PEDIDO_2, "PENDIENTE");
            estadosPedidos.put(PEDIDO_REPLAN, "PENDIENTE");
            estadosPedidos.put(PEDIDO_TERCER_FALLO, "PENDIENTE");
        }

        void pedidos(HttpExchange ex) {
            if ("PATCH".equals(ex.getRequestMethod())) {
                String path = ex.getRequestURI().getPath();
                String[] partes = path.split("/");
                int nroPedido = Integer.parseInt(partes[2]);
                JsonNode comando = JSON.readTree(ex.getRequestBody());
                int idEntrega = comando.path("idEntrega").asInt();
                int codParada = comando.path("codParada").asInt();
                String clave = ex.getRequestHeaders().getFirst("X-Idempotency-Key");
                String registro = nroPedido + ":" + idEntrega + ":" + codParada + ":" + clave;

                if (path.endsWith("/entrega")) {
                    confirmacionesPedidos.add(registro);
                    estadosPedidos.put(nroPedido, "ENTREGADO");
                    responder(ex, 200, JSON.writeValueAsString(
                            Map.of("nroPedido", nroPedido, "estado", "ENTREGADO")));
                    return;
                }
                if (path.endsWith("/intento-fallido")) {
                    fallosPedidos.add(registro);
                    int intentos = intentosPedidos.merge(nroPedido, 1, Integer::sum);
                    String nuevoEstado = intentos >= 3 ? "DEVUELTO" : "PENDIENTE";
                    estadosPedidos.put(nroPedido, nuevoEstado);
                    responder(ex, 200, JSON.writeValueAsString(Map.of(
                            "nroPedido", nroPedido,
                            "cantIntentosFallidos", intentos,
                            "estado", nuevoEstado)));
                    return;
                }
                iniciosPedidos.add(registro);
                estadosPedidos.put(nroPedido, "EN_RUTA");
                responder(ex, 200, JSON.writeValueAsString(
                        Map.of("nroPedido", nroPedido, "estado", "EN_RUTA")));
                return;
            }

            esperarConsultasSincronizadas();
            String ids = query(ex).get("ids");
            var pedidos = new ArrayList<Map<String, Object>>();
            for (String id : ids.split(",")) {
                int nro = Integer.parseInt(id);
                var direccion = new LinkedHashMap<String, Object>();
                direccion.put("idDireccion", nro - 94000);
                direccion.put("calle", "Destino T41 " + nro);
                direccion.put("altura", 4500);
                direccion.put("ciudad", "Cordoba");
                direccion.put("provincia", "Cordoba");
                direccion.put("latitud", nro == PEDIDO_1 ? -31.36 : -31.37);
                direccion.put("longitud", nro == PEDIDO_1 ? -64.23 : -64.24);
                pedidos.add(Map.of(
                        "nroPedido", nro,
                        "idDeposito", deposito,
                        "estado", estadosPedidos.getOrDefault(nro, "PENDIENTE"),
                        "peso", 10.0,
                        "volumen", 1.0,
                        "esFragil", false,
                        "direccionDestino", direccion));
            }
            responder(ex, 200, JSON.writeValueAsString(pedidos));
        }

        void rutear(HttpExchange ex) {
            String path = ex.getRequestURI().getPath();
            boolean multiples = path.chars().filter(c -> c == ';').count() == 2;
            String indices = multiples ? "0,1,2" : "0,1";
            var waypoints = List.of(indices.split(",")).stream()
                    .map(i -> Map.of("waypoint_index", Integer.parseInt(i)))
                    .toList();
            var tramo1 = Map.of("distance", 900.0, "duration", 420.0);
            var tramos = multiples
                    ? List.of(tramo1, Map.of("distance", 600.0, "duration", 300.0))
                    : List.of(tramo1);
            var viaje = Map.of(
                    "distance", multiples ? 1500.0 : 900.0,
                    "duration", multiples ? 720.0 : 420.0,
                    "legs", tramos);
            responder(ex, 200, JSON.writeValueAsString(Map.of(
                    "code", "Ok",
                    "trips", List.of(viaje),
                    "waypoints", waypoints)));
        }

        void pronostico(HttpExchange ex) {
            var q = query(ex);
            var tiempos = LongStream.iterate(hora(q.get("start_hour")).getEpochSecond(),
                    segundo -> segundo <= hora(q.get("end_hour")).getEpochSecond(), segundo -> segundo + 3600)
                    .boxed()
                    .toList();
            int muestras = tiempos.size();
            var horas = Map.of(
                    "time", tiempos,
                    "precipitation", Collections.nCopies(muestras, 0),
                    "wind_gusts_10m", Collections.nCopies(muestras, 10),
                    "visibility", Collections.nCopies(muestras, 10000),
                    "weather_code", Collections.nCopies(muestras, 0));
            var unidades = Map.of(
                    "time", "unixtime",
                    "precipitation", "mm",
                    "wind_gusts_10m", "km/h",
                    "visibility", "m",
                    "weather_code", "wmo code");
            responder(ex, 200, JSON.writeValueAsString(Map.of("hourly", horas, "hourly_units", unidades)));
        }

        private static Map<String, String> query(HttpExchange ex) {
            Map<String, String> parametros = new LinkedHashMap<>();
            for (String item : ex.getRequestURI().getRawQuery().split("&")) {
                String[] par = item.split("=", 2);
                parametros.put(par[0], URLDecoder.decode(par[1], StandardCharsets.UTF_8));
            }
            return parametros;
        }

        private static void responder(HttpExchange ex, int status, String json) {
            try (ex) {
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json");
                ex.sendResponseHeaders(status, bytes.length);
                ex.getResponseBody().write(bytes);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}

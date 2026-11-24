package backend.llegoya.entregas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;

import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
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
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.jpa.open-in-view=false"})
@EnabledIfEnvironmentVariable(named = "ENTREGAS_DB_URL", matches = "jdbc:postgresql:.+")
class PlanificacionHttpTest {
    private static final String MATRICULA = "ZZ928ZZ";
    private static final String OTRO_VEHICULO = "ZZ929ZZ";
    private static final String OPERADOR = "OPERADOR_LOGISTICO";
    private static final String NO_DISPONIBLE = "SERVICIO_REMOTO_NO_DISPONIBLE";
    private static final int PEDIDO_1 = 91001;
    private static final int PEDIDO_2 = 91002;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Proveedores STUB = new Proveedores();

    @LocalServerPort private int puerto;
    @Autowired private JdbcTemplate db;
    @Autowired private EntityManager entidades;
    @MockitoSpyBean private VehiculoRepository vehiculos;
    @MockitoSpyBean private ReservaActivaRepository reservas;
    @Value("${spring.flyway.url}") private String migratorUrl;
    @Value("${spring.flyway.user}") private String migratorUser;
    @Value("${spring.flyway.password}") private String migratorPassword;
    private int direccion;
    private int deposito;

    @DynamicPropertySource
    static void proveedores(DynamicPropertyRegistry propiedades) {
        propiedades.add("spring.datasource.url", () -> variableEntorno("ENTREGAS_DB_URL"));
        propiedades.add("spring.datasource.username", () -> variableEntorno("ENTREGAS_APP_USER"));
        propiedades.add("spring.datasource.password", () -> variableEntorno("ENTREGAS_APP_PASSWORD"));
        propiedades.add("spring.datasource.hikari.schema", () -> "entregas");
        propiedades.add("spring.flyway.enabled", () -> true);
        propiedades.add("spring.flyway.url", () -> variableEntorno("ENTREGAS_DB_URL"));
        propiedades.add("spring.flyway.user", () -> variableEntorno("ENTREGAS_MIGRATOR_USER"));
        propiedades.add("spring.flyway.password", () -> variableEntorno("ENTREGAS_MIGRATOR_PASSWORD"));
        propiedades.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        propiedades.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        propiedades.add("spring.jpa.defer-datasource-initialization", () -> false);
        propiedades.add("spring.sql.init.mode", () -> "never");
        propiedades.add("llegoya.security.jwt.issuer", STUB::issuer);
        propiedades.add("llegoya.security.jwt.jwk-set-uri", () -> STUB.url() + "/certs");
        propiedades.add("PEDIDOS_BASE_URL", STUB::url);
        propiedades.add("LLEGOYA_TOKEN_URI", () -> STUB.url() + "/token");
        propiedades.add("LLEGOYA_ENTREGAS_CLIENT_SECRET", () -> "secreto-local-de-prueba");
        propiedades.add("NOMINATIM_ENABLED", () -> true);
        propiedades.add("NOMINATIM_BASE_URL", STUB::url);
        propiedades.add("OSRM_BASE_URL", STUB::url);
        propiedades.add("OSRM_READ_TIMEOUT", () -> "12s");
        propiedades.add("OPEN_METEO_BASE_URL", STUB::url);
    }

    private static String variableEntorno(String nombre) {
        String valor = System.getenv(nombre);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("PlanificacionHttpTest requiere la variable de entorno " + nombre + ".");
        }
        return valor;
    }

    @BeforeEach
    void preparar() {
        direccion = insertarYObtenerId("""
                INSERT INTO direccion(calle, altura, ciudad, provincia, latitud, longitud)
                VALUES ('Origen T29', 123, 'Córdoba', 'Córdoba', -31.4, -64.1)
                """);
        deposito = insertarYObtenerId("INSERT INTO deposito(id_direccion, nombre, activo) VALUES (?, ?, TRUE)",
                direccion, "T29");
        altaVehiculo(MATRICULA);
        STUB.reiniciar(deposito);
    }

    @AfterEach
    void limpiar() {
        if (deposito != 0) {
            String vehiculos = "SELECT id_entrega FROM entrega WHERE cod_matricula IN (?, ?)";
            db.update("DELETE FROM reserva_pedido_activa WHERE id_entrega IN (" + vehiculos + ")", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM reserva_vehiculo_activa WHERE id_entrega IN (" + vehiculos + ")", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM parada WHERE id_entrega IN (" + vehiculos + ")", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM historico_estado_entregas WHERE id_entrega IN (" + vehiculos + ")", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM entrega WHERE cod_matricula IN (?, ?)", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM vehiculo WHERE cod_matricula IN (?, ?)", MATRICULA, OTRO_VEHICULO);
            db.update("DELETE FROM deposito WHERE id_deposito = ?", deposito);
        }
        if (direccion != 0) db.update("DELETE FROM direccion WHERE id_direccion = ?", direccion);
    }

    @AfterAll
    static void cerrar() {
        STUB.servidor.stop(0);
        STUB.ejecutor.close();
        HTTP.close();
    }

    @Test
    void creaUnaEntregaConUnPedidoYDuracionSubhoraria() throws Exception {
        String jar = System.getenv("T29_GATEWAY_JAR");
        if (jar == null) {
            comprobarAltaSubhoraria(puerto);
            return;
        }
        int puertoGateway;
        try (var socket = new ServerSocket(0)) {
            puertoGateway = socket.getLocalPort();
        }
        var log = Path.of(System.getenv("T29_GATEWAY_LOG"));
        var gateway = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", jar, "--server.address=127.0.0.1", "--server.port=" + puertoGateway,
                "--ENTREGAS_BASE_URL=http://127.0.0.1:" + puerto, "--PEDIDOS_BASE_URL=" + STUB.url(),
                "--llegoya.security.jwt.issuer=" + STUB.issuer(),
                "--llegoya.security.jwt.jwk-set-uri=" + STUB.url() + "/certs")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            esperarGateway(gateway, puertoGateway, log);
            comprobarAltaSubhoraria(puertoGateway);
            System.out.println("T29 Gateway real: POST /entregas HTTP 201 con JWT de operador");
        } finally {
            gateway.destroy();
            if (!gateway.waitFor(10, TimeUnit.SECONDS)) gateway.destroyForcibly();
        }
    }

    private void comprobarAltaSubhoraria(int puertoHttp) throws Exception {
        var respuesta = post(puertoHttp, solicitud(" zz928zz ", PEDIDO_1), OPERADOR);
        assertThat(respuesta.statusCode()).isEqualTo(201);
        var entrega = JSON.readTree(respuesta.body());
        assertThat(entrega.path("estado").asText()).isEqualTo("PLANIFICADO");
        assertThat(entrega.path("codMatricula").asText()).isEqualTo(MATRICULA);
        assertThat(entrega.path("idDeposito").asInt()).isEqualTo(deposito);
        assertThat(Instant.parse(entrega.path("fechaPlanificacion").asText())).isBeforeOrEqualTo(Instant.now());
        assertThat(entrega.path("paradas").size()).isEqualTo(1);
        verificarParada(entrega.path("paradas").get(0), PEDIDO_1, 1, 81, -31.5);
        assertThat(STUB.geocodificadas).isEmpty();
        assertThat(STUB.clima).hasSize(2).allSatisfy(consulta -> {
            long horas = Duration.between(hora(consulta.get("start_hour")), hora(consulta.get("end_hour"))).toHours();
            assertThat(horas).isBetween(1L, 2L);
        });
        assertThat(STUB.autorizacionTecnica).isEqualTo("Bearer token-tecnico-t29");
        int id = entrega.path("idEntrega").asInt();
        var consulta = HttpRequest.newBuilder(url(puertoHttp, "/entregas/" + id + "/ruta"))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + STUB.jwt(OPERADOR)).build();
        var respuestaRuta = HTTP.send(consulta, HttpResponse.BodyHandlers.ofString());
        assertThat(respuestaRuta.statusCode()).isEqualTo(200);
        var ruta = JSON.readTree(respuestaRuta.body());
        assertThat(ruta.path("distanciaMetros").asDouble()).isEqualTo(800.0);
        assertThat(ruta.path("duracionSegundos").asDouble()).isEqualTo(400.0);
    }

    @Test
    void persisteOrdenOptimizadoTramosEHistorialConCoordenadasGeocodificadas() throws Exception {
        db.update("UPDATE direccion SET latitud = NULL WHERE id_direccion = ?", direccion);
        var respuesta = post(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR);
        assertThat(respuesta.statusCode()).isEqualTo(201);
        var entrega = JSON.readTree(respuesta.body());
        var paradas = entrega.path("paradas");
        int id = entrega.path("idEntrega").asInt();
        assertThat(id).isPositive();
        verificarParada(paradas.get(0), PEDIDO_2, 1, 82, -31.6);
        verificarParada(paradas.get(1), PEDIDO_1, 2, 81, -31.5);
        assertThat(STUB.geocodificadas).hasSize(2);
        assertThat(STUB.geocodificadas.getFirst()).contains("Origen T29 123");
        assertThat(STUB.geocodificadas.getLast()).contains("Destino 91002 456");
        assertThat(STUB.osrm).endsWith("-64.1,-31.4;-64.2,-31.5;-64.3,-31.6");
        assertThat(STUB.clima).extracting(q -> q.get("latitude")).containsExactly("-31.4", "-31.6", "-31.5");

        assertThat(db.queryForMap("""
                SELECT cod_matricula, fecha_inicio, fecha_fin, distancia_metros, duracion_segundos
                FROM entrega WHERE id_entrega = ?
                """, id)).containsEntry("cod_matricula", MATRICULA).containsEntry("fecha_inicio", null)
                .containsEntry("fecha_fin", null).containsEntry("distancia_metros", 1200.5)
                .containsEntry("duracion_segundos", 720.25);
        var persistidas = db.queryForList("""
                SELECT cod_parada, nro_pedido, id_direccion, orden, distancia_tramo_metros, duracion_tramo_segundos,
                       estado.nombre
                FROM parada JOIN estado USING(id_estado) WHERE id_entrega = ? ORDER BY orden
                """, id);
        assertThat(persistidas).hasSize(2);
        assertThat(persistidas.get(0)).containsEntry("cod_parada", paradas.get(0).path("codParada").asInt())
                .containsEntry("nro_pedido", PEDIDO_2).containsEntry("id_direccion", 82).containsEntry("orden", 1)
                .containsEntry("nombre", "PENDIENTE").containsEntry("distancia_tramo_metros", 800.0)
                .containsEntry("duracion_tramo_segundos", 400.0);
        assertThat(persistidas.get(1)).containsEntry("cod_parada", paradas.get(1).path("codParada").asInt())
                .containsEntry("nro_pedido", PEDIDO_1).containsEntry("id_direccion", 81).containsEntry("orden", 2)
                .containsEntry("nombre", "PENDIENTE").containsEntry("distancia_tramo_metros", 400.5)
                .containsEntry("duracion_tramo_segundos", 320.25);
        assertThat(db.queryForList("""
                SELECT estado.nombre, h.fecha_inicio, h.fecha_fin FROM historico_estado_entregas h
                JOIN estado USING (id_estado) WHERE id_entrega = ?
                """, id)).singleElement().satisfies(historial -> assertThat(historial)
                .containsEntry("nombre", "PLANIFICADO").containsEntry("fecha_fin", null)
                .hasEntrySatisfying("fecha_inicio", fecha -> assertThat(fecha).isNotNull()));
        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM vehiculo JOIN estado USING (id_estado) WHERE cod_matricula = ?
                """, String.class, MATRICULA)).isEqualTo("DISPONIBLE");
    }

    @Test
    void conservaPedidosDistintosConCoordenadasCoincidentes() throws Exception {
        STUB.escenario = Escenario.COINCIDENTES;
        var respuesta = post(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR);
        assertThat(respuesta.statusCode()).isEqualTo(201);
        var paradas = JSON.readTree(respuesta.body()).path("paradas");
        verificarParada(paradas.get(0), PEDIDO_2, 1, 82, -31.5);
        verificarParada(paradas.get(1), PEDIDO_1, 2, 81, -31.5);
        assertThat(STUB.clima).hasSize(2);
    }

    @ParameterizedTest
    @EnumSource(value = Escenario.class, names = {"OK", "COINCIDENTES"}, mode = EnumSource.Mode.EXCLUDE)
    void rechazaSinEscrituras(Escenario escenario) throws Exception {
        STUB.escenario = escenario;
        if (escenario == Escenario.VEHICULO_INDISPONIBLE) {
            db.update("""
                    UPDATE vehiculo SET id_estado = (SELECT id_estado FROM estado
                    WHERE nombre = 'EN_MANTENIMIENTO' AND ambito = 'VEHICULO') WHERE cod_matricula = ?
                    """, MATRICULA);
        }
        rechazar(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR, escenario.http, escenario.codigo);
    }

    @Test
    void rechazaPedidoEnEntregaActivaSinAlterarLaPlanificacionExistente() throws Exception {
        assertThat(post(solicitud(MATRICULA, PEDIDO_1), OPERADOR).statusCode()).isEqualTo(201);
        altaVehiculo(OTRO_VEHICULO);
        rechazar(solicitud(OTRO_VEHICULO, PEDIDO_1), OPERADOR, 409, "PEDIDO_YA_COMPROMETIDO");
        rechazar(solicitud(MATRICULA, PEDIDO_2), OPERADOR, 409, "VEHICULO_NO_DISPONIBLE");
    }

    @Test
    void inicioActualizaEntregaVehiculoYNotificaPedidosSoloAlRepartidor() throws Exception {
        var planificada = JSON.readTree(post(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR).body());
        int idEntrega = planificada.path("idEntrega").asInt();
        int codParada = planificada.path("paradas").get(0).path("codParada").asInt();

        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, OPERADOR).statusCode()).isEqualTo(403);
        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, "REPARTIDOR").statusCode()).isEqualTo(200);

        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM historico_estado_entregas h JOIN estado USING (id_estado)
                WHERE h.id_entrega = ? AND h.fecha_fin IS NULL
                """, String.class, idEntrega)).isEqualTo("EN_CURSO");
        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM vehiculo JOIN estado USING (id_estado) WHERE cod_matricula = ?
                """, String.class, MATRICULA)).isEqualTo("EN_VIAJE");
        assertThat(STUB.iniciosPedidos).hasSize(2);
        assertThat(STUB.iniciosPedidos).allSatisfy(inicio -> assertThat(inicio).contains(":" + idEntrega + ":"));
        assertThat(STUB.iniciosPedidos).anySatisfy(inicio -> assertThat(inicio)
                .contains(":" + idEntrega + ":" + codParada + ":parada-" + codParada + "-inicio-ruta"));
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_1, "EN_RUTA").containsEntry(PEDIDO_2, "EN_RUTA");
    }

    @Test
    void entregaExitosaOrquestaPedidoYEsIdempotenteInclusoTrasFalloRemoto() throws Exception {
        var planificada = JSON.readTree(post(solicitud(MATRICULA, PEDIDO_1), OPERADOR).body());
        int idEntrega = planificada.path("idEntrega").asInt();
        int codParada = planificada.path("paradas").get(0).path("codParada").asInt();
        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, "REPARTIDOR").statusCode()).isEqualTo(200);

        STUB.fallarConfirmacionEntrega = true;
        var falloRemoto = patch("/paradas/" + codParada + "/entrega", null, OPERADOR);
        assertThat(falloRemoto.statusCode()).isEqualTo(503);
        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM parada JOIN estado USING (id_estado) WHERE cod_parada = ?
                """, String.class, codParada)).isEqualTo("PENDIENTE");
        assertThat(db.queryForObject("SELECT fecha_resolucion FROM parada WHERE cod_parada = ?",
                LocalDateTime.class, codParada)).isNull();
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_1, "EN_RUTA");

        STUB.fallarConfirmacionEntrega = false;
        var exitosa = patch("/paradas/" + codParada + "/entrega", null, OPERADOR);
        assertThat(exitosa.statusCode()).isEqualTo(200);
        var dto = JSON.readTree(exitosa.body());
        assertThat(dto.path("estado").asText()).isEqualTo("ENTREGADA");
        assertThat(dto.path("fechaResolucion").isTextual()).isTrue();
        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM parada JOIN estado USING (id_estado) WHERE cod_parada = ?
                """, String.class, codParada)).isEqualTo("ENTREGADA");
        assertThat(db.queryForObject("SELECT fecha_resolucion FROM parada WHERE cod_parada = ?",
                LocalDateTime.class, codParada)).isNotNull();
        assertThat(STUB.estadosPedidos).containsEntry(PEDIDO_1, "ENTREGADO");
        assertThat(STUB.confirmacionesPedidos).singleElement().satisfies(confirmacion ->
                assertThat(confirmacion).contains(":" + idEntrega + ":" + codParada
                        + ":parada-" + codParada + "-entrega"));

        var duplicada = patch("/paradas/" + codParada + "/entrega", null, OPERADOR);
        assertThat(duplicada.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(duplicada.body()).path("estado").asText()).isEqualTo("ENTREGADA");
        assertThat(STUB.confirmacionesPedidos).hasSize(1);
    }

    @Test
    void cierreActualizaEntregaVehiculoYRespetaRolesYMantenimiento() throws Exception {
        var planificada = JSON.readTree(post(solicitud(MATRICULA, PEDIDO_1), OPERADOR).body());
        int idEntrega = planificada.path("idEntrega").asInt();
        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, "REPARTIDOR").statusCode()).isEqualTo(200);
        db.update("""
                UPDATE parada SET id_estado = (SELECT id_estado FROM estado WHERE nombre = 'ENTREGADA'
                AND ambito = 'PARADA') WHERE id_entrega = ?
                """, idEntrega);

        assertThat(patch("/entregas/" + idEntrega + "/cierre", "{}", "ADMINISTRADOR").statusCode()).isEqualTo(403);
        var respuesta = patch("/entregas/" + idEntrega + "/cierre",
                "{\"requiereMantenimiento\":true}", OPERADOR);

        assertThat(respuesta.statusCode()).isEqualTo(200);
        var finalizada = JSON.readTree(respuesta.body());
        assertThat(finalizada.path("estado").asText()).isEqualTo("FINALIZADO");
        assertThat(finalizada.path("fechaFin").isTextual()).isTrue();
        record Intervalo(String estado, LocalDateTime inicio, LocalDateTime fin) {}
        var historial = db.query("""
                SELECT estado.nombre, h.fecha_inicio, h.fecha_fin
                FROM historico_estado_entregas h JOIN estado USING (id_estado)
                WHERE h.id_entrega = ?
                ORDER BY h.fecha_inicio, h.id_historico_estado
                """, (fila, indice) -> new Intervalo(fila.getString("nombre"),
                fila.getObject("fecha_inicio", LocalDateTime.class),
                fila.getObject("fecha_fin", LocalDateTime.class)), idEntrega);
        assertThat(historial).extracting(Intervalo::estado)
                .containsExactly("PLANIFICADO", "EN_CURSO", "FINALIZADO");
        assertThat(historial).allSatisfy(intervalo -> assertThat(intervalo.inicio()).isNotNull());
        assertThat(historial.get(0).fin()).isEqualTo(historial.get(1).inicio());
        assertThat(historial.get(1).fin()).isEqualTo(historial.get(2).inicio());
        assertThat(historial.get(0).inicio()).isBeforeOrEqualTo(historial.get(0).fin());
        assertThat(historial.get(1).inicio()).isBeforeOrEqualTo(historial.get(1).fin());
        assertThat(historial).filteredOn(intervalo -> intervalo.fin() == null)
                .containsExactly(historial.get(2));
        assertThat(db.queryForObject("""
                SELECT estado.nombre FROM vehiculo JOIN estado USING (id_estado) WHERE cod_matricula = ?
                """, String.class, MATRICULA)).isEqualTo("EN_MANTENIMIENTO");
    }

    @Test
    void protegeElPostYValidaElCuerpoAntesDePersistir() throws Exception {
        String solicitud = solicitud(MATRICULA, PEDIDO_1);
        rechazar(solicitud, null, 401, "NO_AUTENTICADO");
        rechazar(solicitud, "REPARTIDOR", 403, "ACCESO_DENEGADO");
        rechazar("{}", OPERADOR, 400, "REQUEST_PLANIFICACION_INVALIDO");
        rechazar(solicitud(MATRICULA, PEDIDO_1, PEDIDO_1), OPERADOR, 400, "REQUEST_PLANIFICACION_INVALIDO");
        rechazar("{", OPERADOR, 400, "SOLICITUD_INVALIDA");
        assertThat(STUB.consultasPedidos).isEmpty();
    }

    @Test
    void revierteEntregaHistorialYPrimeraParadaSiFallaLaSegundaEscritura() throws Exception {
        ddl("ALTER TABLE entregas.parada ADD CONSTRAINT t29_falla_parada CHECK (nro_pedido <> 91001)");
        try {
            // OSRM coloca primero 91002 y luego 91001. Solo el segundo INSERT viola el CHECK.
            rechazar(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR, 500, "ERROR_INTERNO_SERVIDOR");
        } finally {
            ddl("ALTER TABLE entregas.parada DROP CONSTRAINT t29_falla_parada");
        }
    }

    @Test
    void soloUnaPlanificacionConfirmaElMismoPedidoConVehiculosDistintos() throws Exception {
        altaVehiculo(OTRO_VEHICULO);
        var antes = conteos();
        var respuestas = planificarEnParalelo(solicitud(MATRICULA, PEDIDO_1), solicitud(OTRO_VEHICULO, PEDIDO_1));

        verificarColision(respuestas, "PEDIDO_YA_COMPROMETIDO");
        verificarFilasNuevas(antes, 1, 1);
    }

    @Test
    void soloUnaPlanificacionConfirmaLaMismaMatriculaConPedidosDistintos() throws Exception {
        var antes = conteos();
        var respuestas = planificarEnParalelo(solicitud(MATRICULA, PEDIDO_1),
                solicitud(MATRICULA.toLowerCase(java.util.Locale.ROOT), PEDIDO_2));

        verificarColision(respuestas, "VEHICULO_NO_DISPONIBLE");
        verificarFilasNuevas(antes, 1, 1);
    }

    @Test
    void filasDistintasCompitenPorLaReservaCanonicaYLaPerdedoraRecibe409() throws Exception {
        String variante = "\tzz928zz\t";
        var antes = conteos();
        // V7 impide crear este duplicado. Se exceptúa solo la matrícula de la prueba.
        ddl("CREATE UNIQUE INDEX uk_vehiculo_resto_test ON vehiculo (matricula_canonica(cod_matricula)) "
                + "WHERE matricula_canonica(cod_matricula) <> 'ZZ928ZZ'");
        ddl("DROP INDEX uk_vehiculo_matricula_canonica");
        try {
            altaVehiculo(variante);
            // HTTP normal resuelve ambas matrículas a la misma fila. Solo se redirigen las
            // dos lecturas del vehículo de la solicitud marcada, con el bloqueo real de JPA.
            doAnswer(inv -> Optional.ofNullable(entidades.find(Vehiculo.class, variante)))
                    .when(vehiculos).findById(argThat(this::seleccionarVarianteLegacy));
            doAnswer(inv -> Optional.ofNullable(entidades.find(Vehiculo.class, variante, LockModeType.PESSIMISTIC_WRITE)))
                    .when(vehiculos).findWithLockByCodMatricula(argThat(this::seleccionarVarianteLegacy));

            var listas = new CyclicBarrier(2);
            ReservaActivaRepository repositorio = AopTestUtils.getUltimateTargetObject(reservas);
            doAnswer(inv -> {
                listas.await(10, TimeUnit.SECONDS);
                return inv.callRealMethod();
            }).when(repositorio).reservarVehiculo(argThat(m -> MATRICULA.equals(m) || variante.equals(m)), anyInt());
            try (var tareas = Executors.newVirtualThreadPerTaskExecutor()) {
                var primera = tareas.submit(() -> post(solicitud(MATRICULA, PEDIDO_1), OPERADOR));
                var segunda = tareas.submit(() -> post(puerto, solicitud(variante, PEDIDO_2), OPERADOR, true));
                verificarColision(List.of(primera.get(15, TimeUnit.SECONDS), segunda.get(15, TimeUnit.SECONDS)),
                        "VEHICULO_NO_DISPONIBLE");
            }
            verify(repositorio).reservarVehiculo(eq(MATRICULA), anyInt());
            verify(repositorio).reservarVehiculo(eq(variante), anyInt());
            verificarFilasNuevas(antes, 1, 1);
        } finally {
            for (String tabla : List.of("reserva_pedido_activa", "reserva_vehiculo_activa", "parada",
                    "historico_estado_entregas")) {
                db.update("DELETE FROM " + tabla + " WHERE id_entrega IN "
                        + "(SELECT id_entrega FROM entrega WHERE cod_matricula = ?)", variante);
            }
            db.update("DELETE FROM entrega WHERE cod_matricula = ?", variante);
            db.update("DELETE FROM vehiculo WHERE cod_matricula = ?", variante);
            ddl("CREATE UNIQUE INDEX uk_vehiculo_matricula_canonica ON vehiculo (matricula_canonica(cod_matricula))");
            ddl("DROP INDEX uk_vehiculo_resto_test");
        }
    }

    private boolean seleccionarVarianteLegacy(String matricula) {
        return MATRICULA.equals(matricula)
                && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes atributos
                && "true".equals(atributos.getRequest().getHeader("X-Test-Vehiculo-Legacy"));
    }

    @Test
    void ambasPlanificacionesConRecursosIndependientesConfirman() throws Exception {
        altaVehiculo(OTRO_VEHICULO);
        var antes = conteos();
        var respuestas = planificarEnParalelo(solicitud(MATRICULA, PEDIDO_1), solicitud(OTRO_VEHICULO, PEDIDO_2));

        assertThat(respuestas).allSatisfy(this::verificarReservasConfirmadas);
        verificarFilasNuevas(antes, 2, 2);
    }

    @Test
    void lotesEnOrdenInversoCompitenSinInterbloqueo() throws Exception {
        altaVehiculo(OTRO_VEHICULO);
        var antes = conteos();
        var respuestas = planificarEnParalelo(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2),
                solicitud(OTRO_VEHICULO, PEDIDO_2, PEDIDO_1));

        verificarColision(respuestas, "PEDIDO_YA_COMPROMETIDO");
        verificarFilasNuevas(antes, 1, 2);
    }

    @Test
    void revalidaDisponibilidadSiElVehiculoCambiaDuranteElRuteo() throws Exception {
        var antes = conteos();
        var pausa = new PausaSolicitudes(1);
        STUB.pausaRuteo = pausa;
        try (var ejecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            var planificacion = ejecutor.submit(() -> post(solicitud(MATRICULA, PEDIDO_1), OPERADOR));
            try {
                assertThat(pausa.llegadas.await(8, TimeUnit.SECONDS)).isTrue();
                var cambio = patch("/vehiculos/" + MATRICULA + "/disponibilidad",
                        "{\"estado\":\"EN_MANTENIMIENTO\"}", OPERADOR);
                assertThat(cambio.statusCode()).as(cambio.body()).isEqualTo(200);
            } finally {
                pausa.continuar.countDown();
            }
            var respuesta = planificacion.get(15, TimeUnit.SECONDS);
            assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(409);
            assertThat(JSON.readTree(respuesta.body()).path("code").asText()).isEqualTo("VEHICULO_NO_DISPONIBLE");
        }
        assertThat(conteos()).isEqualTo(antes);
    }

    @Test
    void revierteTodasLasEscriturasSiFallaLaUltimaReservaPorOtraRestriccion() throws Exception {
        ddl("ALTER TABLE reserva_pedido_activa ADD CONSTRAINT t34_falla_reserva CHECK (nro_pedido <> 91002) NOT VALID");
        try {
            rechazar(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR, 500, "ERROR_INTERNO_SERVIDOR");
        } finally {
            ddl("ALTER TABLE reserva_pedido_activa DROP CONSTRAINT t34_falla_reserva");
        }
        assertThat(post(solicitud(MATRICULA, PEDIDO_1, PEDIDO_2), OPERADOR).statusCode()).isEqualTo(201);
    }

    @Test
    void cierreFallidoConservaAmbasReservasYElCierreExitosoPermiteReplanificar() throws Exception {
        var respuesta = post(solicitud(MATRICULA, PEDIDO_1), OPERADOR);
        assertThat(respuesta.statusCode()).isEqualTo(201);
        int idEntrega = JSON.readTree(respuesta.body()).path("idEntrega").asInt();
        assertThat(patch("/entregas/" + idEntrega + "/inicio", null, "REPARTIDOR").statusCode()).isEqualTo(200);
        var antes = conteos();
        var cierre = "/entregas/" + idEntrega + "/cierre";
        assertThat(patch(cierre, "{}", OPERADOR).statusCode()).isEqualTo(409);
        assertThat(conteos()).isEqualTo(antes);

        db.update("""
                UPDATE parada SET id_estado = (SELECT id_estado FROM estado WHERE nombre = 'FALLIDA'
                AND ambito = 'PARADA') WHERE id_entrega = ?
                """, idEntrega);
        ddl("""
                CREATE TABLE t34_bloqueo_borrado (
                    cod_matricula VARCHAR(20) REFERENCES reserva_vehiculo_activa(matricula_canonica)
                );
                INSERT INTO t34_bloqueo_borrado VALUES ('ZZ928ZZ');
                """);
        try {
            assertThat(patch(cierre, "{}", OPERADOR).statusCode()).isEqualTo(500);
            assertThat(conteos()).isEqualTo(antes);
            assertThat(db.queryForObject("SELECT fecha_fin IS NULL FROM entrega WHERE id_entrega = ?",
                    Boolean.class, idEntrega)).isTrue();
            assertThat(estadoVehiculo()).isEqualTo("EN_VIAJE");
        } finally {
            ddl("DROP TABLE t34_bloqueo_borrado");
        }

        assertThat(patch(cierre, "{}", OPERADOR).statusCode()).isEqualTo(200);
        assertThat(estadoVehiculo()).isEqualTo("DISPONIBLE");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reserva_pedido_activa WHERE id_entrega = ?",
                Long.class, idEntrega)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM reserva_vehiculo_activa WHERE id_entrega = ?",
                Long.class, idEntrega)).isZero();
        assertThat(post(solicitud(MATRICULA, PEDIDO_1), OPERADOR).statusCode()).isEqualTo(201);
    }

    @Test
    void inicioTardioNoReactivaUnaEntregaCerradaConRecursosReasignados() throws Exception {
        var original = post(solicitud(MATRICULA, PEDIDO_1), OPERADOR);
        verificarReservasConfirmadas(original);
        int idEntrega = JSON.readTree(original.body()).path("idEntrega").asInt();
        String rutaEntrega = "/entregas/" + idEntrega;
        var pausa = new PausaSolicitudes(1);
        STUB.pausaPrimerInicio.set(pausa);

        try (var ejecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            var inicioTardio = ejecutor.submit(() -> patch(rutaEntrega + "/inicio", null, "REPARTIDOR"));
            try {
                assertThat(pausa.llegadas.await(8, TimeUnit.SECONDS)).isTrue();
                assertThat(patch(rutaEntrega + "/inicio", null, "REPARTIDOR").statusCode()).isEqualTo(200);
                db.update("""
                        UPDATE parada SET id_estado = (SELECT id_estado FROM estado WHERE nombre = 'FALLIDA'
                        AND ambito = 'PARADA') WHERE id_entrega = ?
                        """, idEntrega);
                assertThat(patch(rutaEntrega + "/cierre", "{}", OPERADOR).statusCode()).isEqualTo(200);
                verificarReservasConfirmadas(post(solicitud(MATRICULA, PEDIDO_1), OPERADOR));
            } finally {
                pausa.continuar.countDown();
            }
            var respuesta = inicioTardio.get(15, TimeUnit.SECONDS);
            assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(409);
            assertThat(JSON.readTree(respuesta.body()).path("code").asText()).isEqualTo("TRANSICION_ESTADO_INVALIDA");
        }

        assertThat(db.queryForList("""
                SELECT e.nombre FROM historico_estado_entregas h JOIN estado e USING (id_estado)
                WHERE h.id_entrega = ? AND h.fecha_fin IS NULL
                """, String.class, idEntrega)).containsExactly("FINALIZADO");
        assertThat(estadoVehiculo()).isEqualTo("DISPONIBLE");
    }

    @Test
    void migracionCargaLasReservasVigentesYRechazaDuplicadosPrevios() throws Exception {
        altaVehiculo(OTRO_VEHICULO);
        int planificada = insertarEntregaPrevia(MATRICULA, PEDIDO_1, "PLANIFICADO");
        int enCurso = insertarEntregaPrevia(OTRO_VEHICULO, PEDIDO_2, "EN_CURSO");
        int finalizada = insertarEntregaPrevia(MATRICULA, PEDIDO_1, "FINALIZADO");

        try (var conexion = DriverManager.getConnection(migratorUrl, migratorUser, migratorPassword)) {
            conexion.setAutoCommit(false);
            try {
                var datos = new JdbcTemplate(new SingleConnectionDataSource(conexion, true));
                datos.execute("DROP TABLE reserva_pedido_activa, reserva_vehiculo_activa");
                datos.execute("DROP INDEX uk_vehiculo_matricula_canonica");
                datos.execute("DROP FUNCTION matricula_canonica(text)");
                var previa = conexion.setSavepoint();
                datos.update("UPDATE estado SET nombre = 'en_curso' WHERE ambito = 'ENTREGA' AND nombre = 'EN_CURSO'");
                ejecutarMigracionV7(conexion);

                for (String tabla : List.of("reserva_pedido_activa", "reserva_vehiculo_activa")) {
                    assertThat(datos.queryForList(
                            "SELECT id_entrega FROM " + tabla + " WHERE id_entrega IN (?, ?, ?)",
                            Integer.class, planificada, enCurso, finalizada))
                            .containsExactlyInAnyOrder(planificada, enCurso);
                }

                conexion.rollback(previa);
                datos.update("UPDATE parada SET nro_pedido = ? WHERE id_entrega = ?", PEDIDO_1, enCurso);
                assertThatThrownBy(() -> ejecutarMigracionV7(conexion))
                        .isInstanceOfSatisfying(SQLException.class, error -> {
                            assertThat(error.getSQLState()).isEqualTo("23505");
                            assertThat(error.getMessage()).contains("pk_reserva_pedido_activa");
                        });
            } finally {
                conexion.rollback();
            }
        }
    }

    @Test
    void migracionRevierteSiUnaEntregaIniciadaNoTieneHistorial() throws Exception {
        altaVehiculo(OTRO_VEHICULO);
        insertarEntregaPrevia(OTRO_VEHICULO, PEDIDO_2, "PLANIFICADO");
        int entregaSinHistorial = db.queryForObject("""
                INSERT INTO entrega(cod_matricula, fecha_inicio)
                VALUES (?, CURRENT_TIMESTAMP) RETURNING id_entrega
                """, Integer.class, MATRICULA);
        insertarParadaPrevia(entregaSinHistorial, PEDIDO_1);

        try (var conexion = DriverManager.getConnection(migratorUrl, migratorUser, migratorPassword)) {
            conexion.setAutoCommit(false);
            try {
                var datos = new JdbcTemplate(new SingleConnectionDataSource(conexion, true));
                datos.execute("DROP TABLE reserva_pedido_activa, reserva_vehiculo_activa");
                datos.execute("DROP INDEX uk_vehiculo_matricula_canonica");
                datos.execute("DROP FUNCTION matricula_canonica(text)");
                var antesDeV7 = conexion.setSavepoint();

                assertThatThrownBy(() -> ejecutarMigracionV7(conexion))
                        .isInstanceOfSatisfying(SQLException.class, error -> {
                            assertThat(error.getSQLState()).isEqualTo("P0001");
                            assertThat(error.getMessage()).contains("entregas iniciadas sin fecha de fin y sin historial",
                                    "Cantidad: 1.", "id_entrega afectado: " + entregaSinHistorial + ".");
                        });

                conexion.rollback(antesDeV7);
                assertThat(datos.queryForObject("""
                        SELECT to_regclass('reserva_vehiculo_activa') IS NULL
                           AND to_regclass('reserva_pedido_activa') IS NULL
                        """, Boolean.class)).isTrue();
                assertThat(datos.queryForList("SELECT nro_pedido FROM parada WHERE id_entrega = ?",
                        Integer.class, entregaSinHistorial)).containsExactly(PEDIDO_1);
                assertThat(datos.queryForList("SELECT id_estado FROM historico_estado_entregas WHERE id_entrega = ?",
                        Integer.class, entregaSinHistorial)).isEmpty();
            } finally {
                conexion.rollback();
            }
        }
    }

    @Test
    void migracionRevierteYReintentaTrasSanearMatriculasCanonicasDuplicadas() throws Exception {
        insertarEntregaPrevia(MATRICULA, PEDIDO_1, "EN_CURSO");
        String varianteLegacy = "\t" + MATRICULA.toLowerCase(java.util.Locale.ROOT) + "\t";

        try (var conexion = DriverManager.getConnection(migratorUrl, migratorUser, migratorPassword)) {
            conexion.setAutoCommit(false);
            try {
                var datos = new JdbcTemplate(new SingleConnectionDataSource(conexion, true));
                datos.execute("DROP TABLE reserva_pedido_activa, reserva_vehiculo_activa");
                datos.execute("DROP INDEX uk_vehiculo_matricula_canonica");
                datos.execute("DROP FUNCTION matricula_canonica(text)");
                datos.update("""
                        INSERT INTO vehiculo (cod_matricula, id_deposito, id_estado, capacidad_peso, capacidad_volumen)
                        VALUES (?, ?, (SELECT id_estado FROM estado WHERE nombre = 'DISPONIBLE' AND ambito = 'VEHICULO'), 1000, 10)
                        """, varianteLegacy, deposito);
                var antesDeV7 = conexion.setSavepoint();

                assertThatThrownBy(() -> ejecutarMigracionV7(conexion))
                        .isInstanceOfSatisfying(SQLException.class, error -> {
                            assertThat(error.getSQLState()).isEqualTo("P0001");
                            assertThat(error.getMessage()).contains("vehículos con la misma matrícula canónica",
                                    "Cantidad: 1.", "Primera matrícula canónica afectada: " + MATRICULA + ".");
                        });

                conexion.rollback(antesDeV7);
                assertThat(datos.queryForObject("""
                        SELECT to_regclass('reserva_vehiculo_activa') IS NULL
                           AND to_regclass('reserva_pedido_activa') IS NULL
                           AND to_regclass('uk_vehiculo_matricula_canonica') IS NULL
                        """, Boolean.class)).isTrue();
                assertThat(datos.queryForObject("SELECT COUNT(*) FROM vehiculo WHERE cod_matricula = ?", Long.class,
                        varianteLegacy)).isEqualTo(1L);

                datos.update("DELETE FROM vehiculo WHERE cod_matricula = ?", varianteLegacy);
                ejecutarMigracionV7(conexion);
                assertThat(datos.queryForObject("SELECT to_regclass('uk_vehiculo_matricula_canonica') IS NOT NULL",
                        Boolean.class)).isTrue();
                assertThatThrownBy(() -> datos.update("""
                        INSERT INTO vehiculo (cod_matricula, id_deposito, id_estado, capacidad_peso, capacidad_volumen)
                        VALUES (?, ?, (SELECT id_estado FROM estado WHERE nombre = 'DISPONIBLE' AND ambito = 'VEHICULO'), 1000, 10)
                        """, varianteLegacy, deposito))
                        .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
            } finally {
                conexion.rollback();
            }
        }
    }

    private static void ejecutarMigracionV7(Connection conexion) throws IOException, SQLException {
        var migracion = new ClassPathResource("db/migration/V7__reservas_activas_entrega.sql");
        try (var sentencia = conexion.createStatement()) {
            sentencia.execute(migracion.getContentAsString(StandardCharsets.UTF_8));
        }
    }

    private int insertarEntregaPrevia(String matricula, int pedido, String estado) {
        int id = db.queryForObject("INSERT INTO entrega(cod_matricula) VALUES (?) RETURNING id_entrega",
                Integer.class, matricula);
        db.update("""
                INSERT INTO historico_estado_entregas(id_entrega, id_estado, fecha_inicio)
                SELECT ?, id_estado, CURRENT_TIMESTAMP FROM estado WHERE ambito = 'ENTREGA' AND nombre = ?
                """, id, estado);
        insertarParadaPrevia(id, pedido);
        return id;
    }

    private void insertarParadaPrevia(int idEntrega, int pedido) {
        db.update("""
                INSERT INTO parada(id_entrega, nro_pedido, id_direccion, id_estado, orden)
                SELECT ?, ?, 81, id_estado, 1 FROM estado WHERE ambito = 'PARADA' AND nombre = 'PENDIENTE'
                """, idEntrega, pedido);
    }

    private List<HttpResponse<String>> planificarEnParalelo(String primera, String segunda) throws Exception {
        var pausa = new PausaSolicitudes(2);
        STUB.pausaRuteo = pausa;
        try (var ejecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            var a = ejecutor.submit(() -> post(primera, OPERADOR));
            var b = ejecutor.submit(() -> post(segunda, OPERADOR));
            try {
                assertThat(pausa.llegadas.await(8, TimeUnit.SECONDS))
                        .as("ambas planificaciones superan la validación inicial").isTrue();
            } finally {
                pausa.continuar.countDown();
            }
            return List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        }
    }

    private void verificarColision(List<HttpResponse<String>> respuestas, String codigo) {
        assertThat(respuestas).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 409);
        respuestas.stream().filter(respuesta -> respuesta.statusCode() == 201)
                .forEach(this::verificarReservasConfirmadas);
        var conflicto = respuestas.stream().filter(respuesta -> respuesta.statusCode() == 409).findFirst().orElseThrow();
        assertThat(JSON.readTree(conflicto.body()).path("code").asText()).isEqualTo(codigo);
    }

    private void verificarReservasConfirmadas(HttpResponse<String> respuesta) {
        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(201);
        var entrega = JSON.readTree(respuesta.body());
        int idEntrega = entrega.path("idEntrega").asInt();
        assertThat(db.queryForList("SELECT cod_matricula FROM reserva_vehiculo_activa WHERE id_entrega = ?",
                String.class, idEntrega)).containsExactly(entrega.path("codMatricula").asText());
        var pedidos = new ArrayList<Integer>();
        entrega.path("paradas").forEach(parada -> pedidos.add(parada.path("nroPedido").asInt()));
        assertThat(db.queryForList("SELECT nro_pedido FROM reserva_pedido_activa WHERE id_entrega = ?",
                Integer.class, idEntrega)).containsExactlyInAnyOrderElementsOf(pedidos);
    }

    private void verificarFilasNuevas(Map<String, Object> antes, long entregas, long paradas) {
        assertThat(conteos()).isEqualTo(Map.of(
                "entregas", (long) antes.get("entregas") + entregas,
                "paradas", (long) antes.get("paradas") + paradas,
                "historico", (long) antes.get("historico") + entregas,
                "reservas_vehiculos", (long) antes.get("reservas_vehiculos") + entregas,
                "reservas_pedidos", (long) antes.get("reservas_pedidos") + paradas));
    }

    private String estadoVehiculo() {
        return db.queryForObject("""
                SELECT estado.nombre FROM vehiculo JOIN estado USING (id_estado) WHERE cod_matricula = ?
                """, String.class, MATRICULA);
    }

    private void rechazar(String solicitud, String rol, int estado, String codigo) throws Exception {
        var antes = conteos();
        var respuesta = post(solicitud, rol);
        assertThat(respuesta.statusCode()).as(respuesta.body()).isEqualTo(estado);
        assertThat(JSON.readTree(respuesta.body()).path("code").asText()).isEqualTo(codigo);
        assertThat(conteos()).isEqualTo(antes);
    }

    private Map<String, Object> conteos() {
        return db.queryForMap("""
                SELECT (SELECT count(*) FROM entrega) AS entregas,
                       (SELECT count(*) FROM parada) AS paradas,
                       (SELECT count(*) FROM historico_estado_entregas) AS historico,
                       (SELECT count(*) FROM reserva_vehiculo_activa) AS reservas_vehiculos,
                       (SELECT count(*) FROM reserva_pedido_activa) AS reservas_pedidos
                """);
    }

    private void altaVehiculo(String matricula) {
        db.update("""
                INSERT INTO vehiculo (cod_matricula, id_deposito, id_estado, capacidad_peso, capacidad_volumen)
                SELECT ?, ?, id_estado, 10, 4 FROM estado WHERE nombre = 'DISPONIBLE' AND ambito = 'VEHICULO'
                """, matricula, deposito);
    }

    private void ddl(String sql) throws Exception {
        try (var conexion = DriverManager.getConnection(migratorUrl, migratorUser, migratorPassword);
             var sentencia = conexion.createStatement()) {
            sentencia.execute(sql);
        }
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
        Number key = keyHolder.getKeyList().stream()
                .flatMap(keys -> keys.entrySet().stream())
                .filter(entry -> entry.getKey().startsWith("id_"))
                .map(Map.Entry::getValue)
                .filter(Number.class::isInstance)
                .map(Number.class::cast)
                .findFirst()
                .orElse(null);
        if (key == null) {
            throw new IllegalStateException("La inserción no devolvió una clave generada.");
        }
        return key.intValue();
    }

    private String solicitud(String matricula, Integer... pedidos) {
        return JSON.writeValueAsString(Map.of("idDeposito", deposito, "codMatricula", matricula, "pedidosIds", pedidos));
    }

    private HttpResponse<String> post(String solicitud, String rol) throws Exception {
        return post(puerto, solicitud, rol);
    }

    private HttpResponse<String> post(int puertoHttp, String solicitud, String rol) throws Exception {
        return post(puertoHttp, solicitud, rol, false);
    }

    private HttpResponse<String> post(int puertoHttp, String solicitud, String rol, boolean varianteLegacy)
            throws Exception {
        var request = HttpRequest.newBuilder(url(puertoHttp, "/entregas"))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(solicitud));
        if (varianteLegacy) request.header("X-Test-Vehiculo-Legacy", "true");
        if (rol != null) request.header("Authorization", "Bearer " + STUB.jwt(rol));
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> patch(String ruta, String body, String rol) throws Exception {
        var request = HttpRequest.newBuilder(url(puerto, ruta)).timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + STUB.jwt(rol));
        if (body == null) {
            request.method("PATCH", HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString(body));
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static void esperarGateway(Process gateway, int puertoGateway, Path log) throws Exception {
        Instant limite = Instant.now().plusSeconds(50);
        while (gateway.isAlive() && Instant.now().isBefore(limite)) {
            try {
                var respuesta = HTTP.send(HttpRequest.newBuilder(url(puertoGateway, "/entregas"))
                        .timeout(Duration.ofSeconds(2)).build(), HttpResponse.BodyHandlers.discarding());
                if (respuesta.statusCode() == 401) return;
            } catch (IOException e) {
                // El puerto todavía no está listo.
            }
            Thread.sleep(250);
        }
        throw new IllegalStateException("El Gateway de prueba no estuvo listo. Log: " + log);
    }

    private static URI url(int puerto, String ruta) {
        return URI.create("http://127.0.0.1:" + puerto + ruta);
    }

    private static void verificarParada(JsonNode parada, int pedido, int orden, int idDireccion, double latitud) {
        assertThat(parada.path("codParada").asInt()).isPositive();
        assertThat(parada.path("nroPedido").asInt()).isEqualTo(pedido);
        assertThat(parada.path("orden").asInt()).isEqualTo(orden);
        assertThat(parada.path("estado").asText()).isEqualTo("PENDIENTE");
        var destino = parada.path("direccionDestino");
        assertThat(destino.path("idDireccion").asInt()).isEqualTo(idDireccion);
        assertThat(destino.path("latitud").asDouble()).isEqualTo(latitud);
    }

    private static Instant hora(String valor) {
        return LocalDateTime.parse(valor).toInstant(ZoneOffset.UTC);
    }

    private enum Escenario {
        OK(201, ""), COINCIDENTES(201, ""),
        VEHICULO_INDISPONIBLE(409, "VEHICULO_NO_DISPONIBLE"),
        DEPOSITO_INCOMPATIBLE(422, "DEPOSITO_INCOMPATIBLE"),
        CAPACIDAD_EXCEDIDA(422, "CAPACIDAD_EXCEDIDA"),
        PEDIDO_NO_PENDIENTE(409, "PEDIDO_YA_COMPROMETIDO"),
        PEDIDOS_INVALIDO(503, NO_DISPONIBLE),
        DIRECCION_INVALIDA(422, "GEOCODIFICACION_FALLIDA"),
        NOMINATIM_CAIDO(503, NO_DISPONIBLE),
        OSRM_INVALIDO(503, NO_DISPONIBLE),
        TRAMOS_INVALIDOS(503, NO_DISPONIBLE),
        OSRM_CAIDO(503, NO_DISPONIBLE),
        CLIMA_ADVERSO(422, "CLIMA_ADVERSO"),
        CLIMA_LLUVIA_EXTREMA(422, "CLIMA_ADVERSO"),
        CLIMA_VISIBILIDAD_REDUCIDA(422, "CLIMA_ADVERSO"),
        CLIMA_GRANIZO_96(422, "CLIMA_ADVERSO"),
        CLIMA_GRANIZO_99(422, "CLIMA_ADVERSO"),
        CLIMA_ORIGEN_ADVERSO(422, "CLIMA_ADVERSO"),
        CLIMA_INSUFICIENTE(503, NO_DISPONIBLE),
        CLIMA_CAIDO(503, NO_DISPONIBLE);

        final int http;
        final String codigo;

        Escenario(int http, String codigo) {
            this.http = http;
            this.codigo = codigo;
        }
    }

    private static final class Proveedores {
        final HttpServer servidor;
        final ExecutorService ejecutor = Executors.newVirtualThreadPerTaskExecutor();
        final RSAKey firma;
        final List<String> geocodificadas = new CopyOnWriteArrayList<>();
        final List<Map<String, String>> clima = new CopyOnWriteArrayList<>();
        final List<String> consultasPedidos = new CopyOnWriteArrayList<>();
        final List<String> iniciosPedidos = new CopyOnWriteArrayList<>();
        final List<String> confirmacionesPedidos = new CopyOnWriteArrayList<>();
        final Map<Integer, String> estadosPedidos = new ConcurrentHashMap<>();
        volatile String autorizacionTecnica;
        volatile String osrm;
        volatile Escenario escenario;
        volatile boolean fallarConfirmacionEntrega;
        volatile int deposito;
        volatile PausaSolicitudes pausaRuteo;
        final AtomicReference<PausaSolicitudes> pausaPrimerInicio = new AtomicReference<>();

        Proveedores() {
            try {
                firma = new RSAKeyGenerator(2048).keyID("t29").generate();
                servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                servidor.createContext("/certs", ex -> responder(ex, 200,
                        "{\"keys\":[" + firma.toPublicJWK().toJSONString() + "]}"));
                servidor.createContext("/token", ex -> responder(ex, 200,
                        "{\"access_token\":\"token-tecnico-t29\",\"token_type\":\"Bearer\",\"expires_in\":120}"));
                servidor.createContext("/pedidos", this::pedidos);
                servidor.createContext("/search", this::geocodificar);
                servidor.createContext("/trip/v1/driving/", this::rutear);
                servidor.createContext("/v1/forecast", this::pronostico);
                servidor.setExecutor(ejecutor);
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

        String jwt(String rol) throws Exception {
            var claims = new JWTClaimsSet.Builder().issuer(issuer()).subject("prueba-t29")
                    .audience("llegoya-api").expirationTime(Date.from(Instant.now().plusSeconds(60)))
                    .claim("typ", "Bearer").claim("azp", "llegoya-web")
                    .claim("realm_access", Map.of("roles", List.of(rol))).build();
            var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(firma.getKeyID()).build(), claims);
            token.sign(new RSASSASigner(firma));
            return token.serialize();
        }

        void reiniciar(int idDeposito) {
            deposito = idDeposito;
            escenario = Escenario.OK;
            geocodificadas.clear();
            clima.clear();
            consultasPedidos.clear();
            iniciosPedidos.clear();
            confirmacionesPedidos.clear();
            estadosPedidos.clear();
            fallarConfirmacionEntrega = false;
            autorizacionTecnica = null;
            osrm = null;
            pausaRuteo = null;
            pausaPrimerInicio.set(null);
        }

        void pedidos(HttpExchange ex) {
            if ("PATCH".equals(ex.getRequestMethod())) {
                String[] partes = ex.getRequestURI().getPath().split("/");
                int nroPedido = Integer.parseInt(partes[2]);
                JsonNode comando = JSON.readTree(ex.getRequestBody());
                int idEntrega = comando.path("idEntrega").asInt();
                int codParada = comando.path("codParada").asInt();
                String clave = ex.getRequestHeaders().getFirst("X-Idempotency-Key");
                if (ex.getRequestURI().getPath().endsWith("/entrega")) {
                    if (fallarConfirmacionEntrega) {
                        responder(ex, 503, "{}");
                        return;
                    }
                    confirmacionesPedidos.add(nroPedido + ":" + idEntrega + ":" + codParada + ":" + clave);
                    estadosPedidos.put(nroPedido, "ENTREGADO");
                    responder(ex, 200, "{\"nroPedido\":" + nroPedido + ",\"estado\":\"ENTREGADO\"}");
                    return;
                }
                var pausa = pausaPrimerInicio.getAndSet(null);
                if (pausa != null && !pausa.esperar()) {
                    responder(ex, 503, "{}");
                    return;
                }
                iniciosPedidos.add(nroPedido + ":" + idEntrega + ":" + codParada + ":" + clave);
                estadosPedidos.put(nroPedido, "EN_RUTA");
                responder(ex, 200, "{\"nroPedido\":" + nroPedido + ",\"estado\":\"EN_RUTA\"}");
                return;
            }
            String ids = query(ex).get("ids");
            consultasPedidos.add(ids);
            autorizacionTecnica = ex.getRequestHeaders().getFirst("Authorization");
            if (escenario == Escenario.PEDIDOS_INVALIDO) {
                responder(ex, 200, "[]");
                return;
            }
            var pedidos = new ArrayList<Map<String, Object>>();
            for (String id : ids.split(",")) {
                int nro = Integer.parseInt(id);
                var direccion = new LinkedHashMap<String, Object>();
                direccion.put("idDireccion", nro == PEDIDO_1 ? 81 : 82);
                direccion.put("calle", "Destino " + nro);
                direccion.put("altura", 456);
                direccion.put("ciudad", "Córdoba");
                direccion.put("provincia", "Córdoba");
                if (nro == PEDIDO_1 || escenario == Escenario.COINCIDENTES) {
                    direccion.put("latitud", -31.5);
                    direccion.put("longitud", -64.2);
                }
                pedidos.add(Map.of("nroPedido", nro,
                        "idDeposito", escenario == Escenario.DEPOSITO_INCOMPATIBLE ? deposito + 1 : deposito,
                        "estado", escenario == Escenario.PEDIDO_NO_PENDIENTE ? "EN_RUTA" : "PENDIENTE",
                        "peso", escenario == Escenario.CAPACIDAD_EXCEDIDA ? 11 : 2,
                        "volumen", 1, "esFragil", false, "direccionDestino", direccion));
            }
            Collections.reverse(pedidos);
            responder(ex, 200, JSON.writeValueAsString(pedidos));
        }

        void geocodificar(HttpExchange ex) {
            String direccion = query(ex).get("q");
            geocodificadas.add(direccion);
            if (escenario == Escenario.NOMINATIM_CAIDO) {
                responder(ex, 503, "{}");
            } else if (escenario == Escenario.DIRECCION_INVALIDA) {
                responder(ex, 200, "[]");
            } else if (direccion.startsWith("Origen")) {
                responder(ex, 200, "[{\"lat\":\"-31.4\",\"lon\":\"-64.1\"}]");
            } else {
                responder(ex, 200, "[{\"lat\":\"-31.6\",\"lon\":\"-64.3\"}]");
            }
        }

        void rutear(HttpExchange ex) {
            String ruta = ex.getRequestURI().getPath();
            osrm = ruta;
            var pausa = pausaRuteo;
            if (pausa != null && !pausa.esperar()) {
                responder(ex, 503, "{}");
                return;
            }
            if (escenario == Escenario.OSRM_CAIDO) {
                responder(ex, 503, "{}");
                return;
            }
            boolean multiples = ruta.chars().filter(c -> c == ';').count() == 2;
            String indices = multiples ? "0,2,1" : "0,1";
            if (escenario == Escenario.OSRM_INVALIDO) indices = "0,1,1";
            var waypoints = List.of(indices.split(",")).stream()
                    .map(i -> Map.of("waypoint_index", Integer.parseInt(i))).toList();
            var principal = Map.of("distance", 800.0, "duration", 400.0);
            var tramos = multiples && escenario != Escenario.TRAMOS_INVALIDOS
                    ? List.of(principal, Map.of("distance", 400.5, "duration", 320.25)) : List.of(principal);
            var viaje = Map.of("distance", multiples ? 1200.5 : 800.0,
                    "duration", multiples ? 720.25 : 400.0, "legs", tramos);
            responder(ex, 200, JSON.writeValueAsString(Map.of("code", "Ok", "trips", List.of(viaje), "waypoints", waypoints)));
        }

        void pronostico(HttpExchange ex) {
            var q = query(ex);
            clima.add(q);
            if (escenario == Escenario.CLIMA_CAIDO) {
                responder(ex, 503, "{}");
                return;
            }
            if (escenario == Escenario.CLIMA_INSUFICIENTE) {
                responder(ex, 200, "{\"hourly\":{}}");
                return;
            }
            var tiempos = LongStream.iterate(hora(q.get("start_hour")).getEpochSecond(),
                    segundo -> segundo <= hora(q.get("end_hour")).getEpochSecond(), segundo -> segundo + 3600)
                    .boxed().toList();
            int muestras = tiempos.size();
            boolean esDestino = q.get("latitude").equals("-31.6");
            boolean esOrigen = q.get("latitude").equals("-31.4");
            boolean vientoAdverso = (escenario == Escenario.CLIMA_ADVERSO && esDestino)
                    || (escenario == Escenario.CLIMA_ORIGEN_ADVERSO && esOrigen);
            boolean lluviaAdversa = escenario == Escenario.CLIMA_LLUVIA_EXTREMA && esDestino;
            boolean visibilidadAdversa = escenario == Escenario.CLIMA_VISIBILIDAD_REDUCIDA && esDestino;
            int codigoClima = (escenario == Escenario.CLIMA_GRANIZO_96 && esDestino) ? 96
                    : (escenario == Escenario.CLIMA_GRANIZO_99 && esDestino) ? 99 : 0;
            var horas = Map.of("time", tiempos,
                    "precipitation", Collections.nCopies(muestras, lluviaAdversa ? 25 : 0),
                    "wind_gusts_10m", Collections.nCopies(muestras, vientoAdverso ? 180 : 0),
                    "visibility", Collections.nCopies(muestras, visibilidadAdversa ? 100 : 10000),
                    "weather_code", Collections.nCopies(muestras, codigoClima));
            var unidades = Map.of("time", "unixtime", "precipitation", "mm", "wind_gusts_10m", "km/h",
                    "visibility", "m", "weather_code", "wmo code");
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

    private static final class PausaSolicitudes {
        final CountDownLatch llegadas;
        final CountDownLatch continuar = new CountDownLatch(1);

        PausaSolicitudes(int solicitudes) {
            llegadas = new CountDownLatch(solicitudes);
        }

        boolean esperar() {
            llegadas.countDown();
            try {
                return continuar.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}

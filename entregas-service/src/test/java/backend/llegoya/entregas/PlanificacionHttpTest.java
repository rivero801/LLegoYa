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
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.DriverManager;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.jpa.open-in-view=false", "server.address=127.0.0.1"})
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
    @Value("${spring.flyway.url}") private String migratorUrl;
    @Value("${spring.flyway.user}") private String migratorUser;
    @Value("${spring.flyway.password}") private String migratorPassword;
    private int direccion;
    private int deposito;

    @DynamicPropertySource
    static void proveedores(DynamicPropertyRegistry propiedades) {
        propiedades.add("llegoya.security.jwt.issuer", STUB::issuer);
        propiedades.add("llegoya.security.jwt.jwk-set-uri", () -> STUB.url() + "/certs");
        propiedades.add("PEDIDOS_BASE_URL", STUB::url);
        propiedades.add("LLEGOYA_TOKEN_URI", () -> STUB.url() + "/token");
        propiedades.add("LLEGOYA_ENTREGAS_CLIENT_SECRET", () -> "secreto-local-de-prueba");
        propiedades.add("NOMINATIM_ENABLED", () -> true);
        propiedades.add("NOMINATIM_BASE_URL", STUB::url);
        propiedades.add("OSRM_BASE_URL", STUB::url);
        propiedades.add("OPEN_METEO_BASE_URL", STUB::url);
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
                       (SELECT count(*) FROM historico_estado_entregas) AS historico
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
        Number key = keyHolder.getKey();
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
        var request = HttpRequest.newBuilder(url(puertoHttp, "/entregas"))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(solicitud));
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
            osrm = ex.getRequestURI().getPath();
            if (escenario == Escenario.OSRM_CAIDO) {
                responder(ex, 503, "{}");
                return;
            }
            boolean multiples = osrm.chars().filter(c -> c == ';').count() == 2;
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
}

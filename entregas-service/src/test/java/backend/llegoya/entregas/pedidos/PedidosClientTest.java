package backend.llegoya.entregas.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;

class PedidosClientTest {

    private static final String PEDIDO = """
            {"nroPedido":101,"idDeposito":4,"estado":"PENDIENTE","peso":0.2,"volumen":0.1,"esFragil":false,
             "direccionDestino":{"idDireccion":88,"calle":"Falsa","altura":10,"ciudad":"Córdoba","provincia":"Córdoba",
             "piso":null,"departamento":null,"barrio":null,"codigoPostal":null,"latitud":null,"longitud":null}}
            """;
    private static final String AUSENCIA_CONFIRMADA = """
            {"timestamp":"2026-11-23T12:00:00Z","status":404,"error":"Not Found","code":"PEDIDOS_NO_ENCONTRADOS",
             "message":"marcador-remoto [999]","path":"/pedidos?ids=999","correlationId":"correlacion-prueba"}
            """;

    private MockRestServiceServer server;
    private RestClient restClient;
    private PedidosClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://pedidos-service.test");
        server = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
        client = new PedidosClient(restClient);
    }

    @Test
    @DisplayName("Consulta exitosa de pedidos por lote con respuesta 200 OK")
    void consultaLoteExitosa() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("ids", "101,102"))
                .andRespond(withSuccess("""
                        [
                          {
                            "nroPedido": 101,
                            "idDeposito": 4,
                            "estado": "PENDIENTE",
                            "peso": 12.5,
                            "volumen": 0.08,
                            "esFragil": true,
                            "direccionDestino": {
                              "idDireccion": 88,
                              "calle": "Av. Rafael Núñez",
                              "altura": 4320,
                              "ciudad": "Córdoba",
                              "provincia": "Córdoba",
                              "codigoPostal": "X5009"
                            }
                          },
                          {
                            "nroPedido": 102,
                            "idDeposito": 4,
                            "estado": "PENDIENTE",
                            "peso": 8.0,
                            "volumen": 0.05,
                            "esFragil": false,
                            "direccionDestino": {
                              "idDireccion": 89,
                              "calle": "Bv. San Juan",
                              "altura": 650,
                              "ciudad": "Córdoba",
                              "provincia": "Córdoba",
                              "codigoPostal": "X5000"
                            }
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        List<PedidoResumenDTO> pedidos = client.consultarPorLote(List.of(101, 102));

        assertThat(pedidos).hasSize(2);
        assertThat(pedidos.get(0).nroPedido()).isEqualTo(101);
        assertThat(pedidos.get(0).peso()).isEqualTo(12.5);
        assertThat(pedidos.get(0).volumen()).isEqualTo(0.08);
        assertThat(pedidos.get(0).estado()).isEqualTo("PENDIENTE");
        assertThat(pedidos.get(1).nroPedido()).isEqualTo(102);
        assertThat(pedidos.get(1).peso()).isEqualTo(8.0);
        server.verify();
    }

    @Test
    void notificaInicioDeRutaConPayloadYClaveIdempotente() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/inicio-ruta"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header("X-Idempotency-Key", "parada-501-inicio-ruta"))
                .andExpect(content().json("{\"idEntrega\":70,\"codParada\":501}"))
                .andRespond(withSuccess());

        client.iniciarRuta(101, 70, 501);

        server.verify();
    }

    @Test
    void mapeaConflictoDePedidoComoTransicionInvalida() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/inicio-ruta"))
                .andExpect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.iniciarRuta(101, 70, 501))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
        server.verify();
    }

    @Test
    void confirmaEntregaConPayloadYClaveIdempotente() {
        Instant fecha = Instant.parse("2026-11-23T13:45:00Z");
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/entrega"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header("X-Idempotency-Key", "parada-501-entrega"))
                .andExpect(content().json("""
                        {"idEntrega":70,"codParada":501,"fechaEntrega":"2026-11-23T13:45:00Z"}
                        """))
                .andRespond(withSuccess());

        client.confirmarEntrega(101, 70, 501, fecha);

        server.verify();
    }

    @Test
    void mapeaConflictoDeEntregaComoTransicionInvalida() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/entrega"))
                .andExpect(method(HttpMethod.PATCH))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.confirmarEntrega(101, 70, 501, Instant.now()))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
        server.verify();
    }

    @Test
    void mapeaPedidoRemotoInexistenteComo404() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/entrega"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.confirmarEntrega(101, 70, 501, Instant.now()))
                .isInstanceOf(ResourceNotFoundException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
        server.verify();
    }

    @Test
    void mapeaFalloRemotoAlConfirmarComo503() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/entrega"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.confirmarEntrega(101, 70, 501, Instant.now()))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        server.verify();
    }

    @Test
    void notificaIntentoFallidoConMotivoFechaYClaveIdempotente() {
        Instant fecha = Instant.parse("2026-11-23T13:45:00Z");
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header("X-Idempotency-Key", "parada-501-fallo"))
                .andExpect(content().json("""
                        {"idEntrega":70,"codParada":501,"motivo":"domicilio cerrado","fechaIntento":"2026-11-23T13:45:00Z"}
                        """))
                .andRespond(withSuccess("""
                        {"nroPedido":101,"estado":"PENDIENTE","cantIntentosFallidos":1}
                        """, MediaType.APPLICATION_JSON));

        client.registrarIntentoFallido(101, 70, 501, "domicilio cerrado", fecha, "parada-501-fallo");

        server.verify();
    }

    @Test
    void reintentaTimeoutDeLecturaYAlAgotarlosDevuelve503() {
        server.expect(ExpectedCount.times(3),
                        requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header("X-Idempotency-Key", "parada-501-fallo"))
                .andRespond(withException(new IOException("Read timed out")));

        assertThatThrownBy(() -> client.registrarIntentoFallido(101, 70, 501, "domicilio cerrado",
                Instant.parse("2026-11-23T13:45:00Z"), "parada-501-fallo"))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> assertThat(error.getCause()).isInstanceOf(ResourceAccessException.class));

        server.verify();
    }

    @Test
    void mapeaConflictoDeIntentoFallidoComo409() {
        server.expect(requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andRespond(withStatus(HttpStatus.CONFLICT));

        assertThatThrownBy(() -> client.registrarIntentoFallido(101, 70, 501,
                "domicilio cerrado", Instant.now(), "parada-501-fallo"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.CONFLICT);
        server.verify();
    }

    @Test
    void retryTransitorioReutilizaLaMismaClaveYPayloadHastaTercerIntento() {
        server.expect(ExpectedCount.times(3), requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andExpect(method(HttpMethod.PATCH))
                .andExpect(header("X-Idempotency-Key", "parada-501-fallo"))
                .andExpect(content().json("""
                        {"idEntrega":70,"codParada":501,"motivo":"domicilio cerrado","fechaIntento":"2026-11-23T13:45:00Z"}
                        """))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.registrarIntentoFallido(101, 70, 501,
                "domicilio cerrado", Instant.parse("2026-11-23T13:45:00Z"), "parada-501-fallo"))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .extracting(error -> ((BusinessException) error).getStatus())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        server.verify();
    }

    @Test
    void error500NoSeReintenta() {
        server.expect(ExpectedCount.once(), requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.registrarIntentoFallido(101, 70, 501,
                "domicilio cerrado", Instant.parse("2026-11-23T13:45:00Z"), "parada-501-fallo"))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        server.verify();
    }

    @Test
    void abreCircuitoTrasFallasYRechazaSolicitudesSinLlamarAlServicio() {
        var circuitBreaker = CircuitBreaker.of("pedidos-service-test",
                CircuitBreakerConfig.custom()
                        .slidingWindowSize(2)
                        .minimumNumberOfCalls(2)
                        .failureRateThreshold(50)
                        .waitDurationInOpenState(Duration.ofMinutes(1))
                        .build());
        client = new PedidosClient(restClient, circuitBreaker);
        server.expect(ExpectedCount.times(2), requestTo("http://pedidos-service.test/pedidos/101/intento-fallido"))
                .andRespond(withServerError());

        for (int llamada = 0; llamada < 3; llamada++) {
            assertThatThrownBy(() -> client.registrarIntentoFallido(101, 70, 501,
                    "domicilio cerrado", Instant.parse("2026-11-23T13:45:00Z"), "parada-501-fallo"))
                    .isInstanceOf(ExternalServiceUnavailableException.class);
        }

        assertThat(circuitBreaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        server.verify();
    }

    @Test
    @DisplayName("Rechaza lista de IDs nula o vacía con BadRequestException")
    void rechazaIdsVaciosONulos() {
        assertThatThrownBy(() -> client.consultarPorLote(null))
                .isInstanceOf(BadRequestException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO);
                });

        assertThatThrownBy(() -> client.consultarPorLote(List.of()))
                .isInstanceOf(BadRequestException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO);
                });
    }

    @Test
    @DisplayName("Mapea 404 de pedidos-service a ResourceNotFoundException")
    void mapea404ANotFound() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("ids", "999"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(AUSENCIA_CONFIRMADA));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(999)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageNotContaining("marcador-remoto").hasNoCause()
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.RECURSO_NO_ENCONTRADO);
                });
        server.verify();
    }

    @ParameterizedTest
    @MethodSource("respuestas404Invalidas")
    void rechaza404SinConfirmacionContractual(String body) {
        server.expect(requestTo(containsString("/pedidos")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body(body));
        assertRespuestaIncompatible(List.of(101));
    }

    static Stream<String> respuestas404Invalidas() {
        return Stream.of("", "{}", "<html>marcador-remoto</html>", "{",
                AUSENCIA_CONFIRMADA.replace("PEDIDOS_NO_ENCONTRADOS", "OTRO_CODIGO"),
                AUSENCIA_CONFIRMADA.replace("\"code\":\"PEDIDOS_NO_ENCONTRADOS\",", ""),
                AUSENCIA_CONFIRMADA.replace("\"PEDIDOS_NO_ENCONTRADOS\"", "123"),
                AUSENCIA_CONFIRMADA.replace("404", "\"404\""),
                AUSENCIA_CONFIRMADA.replace("404", "503"),
                AUSENCIA_CONFIRMADA.replace("2026-11-23T12:00:00Z", "fecha-invalida"),
                AUSENCIA_CONFIRMADA.replace("\"correlacion-prueba\"", "null"),
                AUSENCIA_CONFIRMADA.replace("\"message\":\"marcador-remoto [999]\",", ""));
    }

    @ParameterizedTest
    @MethodSource("pedidosInvalidos")
    void rechazaCamposIncompatiblesSinCoercion(String pedido) {
        assertRespuestaIncompatible("[" + pedido + "]");
    }

    static Stream<String> pedidosInvalidos() {
        return Stream.of(
                campoInvalido("nroPedido", "101", "101.9", "\"101\"", "null", "2147483648", "0"),
                campoInvalido("idDeposito", "4", "4.9", "\"4\"", "null", "2147483648", "0"),
                campoInvalido("peso", "0.2", "\"0.2\"", "0", "-1", "null", "NaN", "Infinity", "1e400", "1e-400"),
                campoInvalido("volumen", "0.1", "\"0.1\"", "0", "-1", "null", "NaN", "Infinity", "1e400"),
                campoInvalido("esFragil", "false", "\"false\"", "0", "null"),
                campoInvalido("estado", "\"PENDIENTE\"", "null", "7", "\"DESCONOCIDO\""),
                campoInvalido("idDireccion", "88", "0", "\"88\"", "2147483648"),
                campoInvalido("altura", "10", "0", "10.5", "\"10\""),
                campoInvalido("calle", "\"Falsa\"", "\"\"", "12", "null"),
                campoInvalido("ciudad", "\"Córdoba\"", "\" \"", "null"),
                campoInvalido("provincia", "\"Córdoba\"", "false"),
                campoInvalido("piso", "null", "3"),
                campoInvalido("departamento", "null", "[]"),
                campoInvalido("barrio", "null", "false"),
                campoInvalido("codigoPostal", "null", "5000"),
                campoInvalido("latitud", "null", "\"-31\"", "90.0000000000001"),
                campoInvalido("longitud", "null", "1e400", "-181"),
                Stream.of(PEDIDO.replaceFirst("\"direccionDestino\":\\{[^}]*}", "\"direccionDestino\":null"),
                        PEDIDO.replace("\"peso\":0.2,", ""), PEDIDO.replace("\"idDireccion\":88,", "")))
                .flatMap(pedidos -> pedidos);
    }

    private static Stream<String> campoInvalido(String campo, String original, String... reemplazos) {
        String prefijo = "\"" + campo + "\":";
        return Stream.of(reemplazos).map(valor -> PEDIDO.replace(prefijo + original, prefijo + valor));
    }

    @ParameterizedTest
    @ValueSource(strings = {"EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO"})
    void aceptaEstadosReconocidosYDireccionConOpcionalesNulos(String estado) {
        server.expect(requestTo(containsString("/pedidos")))
                .andRespond(withSuccess("[" + PEDIDO.replace("PENDIENTE", estado) + "]", MediaType.APPLICATION_JSON));
        assertThat(client.consultarPorLote(List.of(101))).singleElement().satisfies(pedido -> {
            assertThat(pedido.estado()).isEqualTo(estado);
            assertThat(pedido.direccionDestino()).isEqualTo(
                    new DireccionDTO(88, "Falsa", 10, null, null, null, "Córdoba", "Córdoba", null, null, null));
        });
        server.verify();
    }

    @Test
    void rechazaDuplicadosYElementoNuloConCardinalidadCorrecta() {
        for (String segundo : List.of(PEDIDO, "null")) {
            setUp();
            server.expect(requestTo(containsString("/pedidos")))
                    .andRespond(withSuccess("[" + PEDIDO + "," + segundo + "]", MediaType.APPLICATION_JSON));
            assertRespuestaIncompatible(List.of(101, 102));
        }
    }

    @Test
    @DisplayName("Traduce 404 a no encontrado solo ante PEDIDOS_NO_ENCONTRADOS confirmado")
    void rechaza404SinAusenciaConfirmada() {
        server.expect(requestTo(containsString("/pedidos")))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON).body("{}"));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(999)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE));
        server.verify();
    }

    @Test
    @DisplayName("Mapea 400 de pedidos-service a indisponibilidad por incumplimiento de contrato")
    void mapea400AServiceUnavailable() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withBadRequest()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("""
                                {
                                  "status": 400,
                                  "code": "PARAMETRO_IDS_INVALIDO",
                                  "message": "Parámetro inválido."
                                }
                                """));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(101)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });
        server.verify();
    }

    @Test
    @DisplayName("Mapea 500 de pedidos-service a ExternalServiceUnavailableException")
    void mapea500AServiceUnavailable() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.consultarPorLote(List.of(101)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });
        server.verify();
    }

    @Test
    @DisplayName("Mapea falla de red a ExternalServiceUnavailableException")
    void mapeaFallaDeRedAServiceUnavailable() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withException(new IOException("Connection refused")));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(101)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });
        server.verify();
    }

    @Test
    @DisplayName("Rechaza respuesta parcial que omite alguno de los pedidos solicitados")
    void rechazaRespuestaIncompleta() {
        server.expect(requestTo(containsString("/pedidos")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(queryParam("ids", "101,102"))
                .andRespond(withSuccess("""
                        [
                          {
                            "nroPedido": 101,
                            "idDeposito": 4,
                            "estado": "PENDIENTE",
                            "peso": 5.0,
                            "volumen": 0.02
                          }
                        ]
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(101, 102)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });
        server.verify();
    }

    @Test
    @DisplayName("Rechaza IDs sobrantes, nulos, duplicados o fraccionarios del proveedor")
    void rechazaLotesIncompatibles() {
        assertRespuestaIncompatible("[" + pedidoValido() + "," + pedidoValido().replace("\"nroPedido\":101", "\"nroPedido\":102") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"nroPedido\":101", "\"nroPedido\":null") + "]");
        assertRespuestaIncompatible("[" + pedidoValido() + "," + pedidoValido() + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"nroPedido\":101", "\"nroPedido\":101.9") + "]");
    }

    @Test
    @DisplayName("Rechaza coerciones y campos obligatorios incompatibles del resumen remoto")
    void rechazaCoercionesYCamposObligatorios() {
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"idDeposito\":4", "\"idDeposito\":1.9") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"idDeposito\":4", "\"idDeposito\":\"1\"") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"peso\":12.5", "\"peso\":\"0.2\"") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"esFragil\":true", "\"esFragil\":\"false\"") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replaceAll("\\\"direccionDestino\\\":\\{[^}]+}", "\"direccionDestino\":null") + "]");
        assertRespuestaIncompatible("[" + pedidoValido().replace("\"calle\":\"Av.RafaelNúñez\"", "\"calle\":1") + "]");
    }

    @Test
    @DisplayName("Rechaza redirecciones aunque tengan un cuerpo aparentemente válido")
    void rechazaRedireccion() {
        server.expect(requestTo(containsString("/pedidos")))
                .andRespond(withStatus(HttpStatus.FOUND).contentType(MediaType.APPLICATION_JSON)
                        .body("[{\"nroPedido\":101}]"));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(101)))
                .isInstanceOf(ExternalServiceUnavailableException.class);
        server.verify();
    }

    private void assertRespuestaIncompatible(String body) {
        setUp();
        server.expect(requestTo(containsString("/pedidos")))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertRespuestaIncompatible(List.of(101));
    }

    private void assertRespuestaIncompatible(List<Integer> ids) {
        assertThatThrownBy(() -> client.consultarPorLote(ids))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .hasMessageNotContaining("marcador-remoto").hasNoCause()
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE));
        server.verify();
    }

    private static String pedidoValido() {
        return """
                {"nroPedido":101,"idDeposito":4,"estado":"PENDIENTE","peso":12.5,"volumen":0.08,
                 "esFragil":true,"direccionDestino":{"idDireccion":88,"calle":"Av. Rafael Núñez",
                 "altura":4320,"ciudad":"Córdoba","provincia":"Córdoba"}}
                """.replaceAll("\\s+", "");
    }
}

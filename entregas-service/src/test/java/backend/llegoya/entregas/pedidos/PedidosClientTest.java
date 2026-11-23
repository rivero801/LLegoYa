package backend.llegoya.entregas.pedidos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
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
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PedidosClientTest {

    private MockRestServiceServer server;
    private PedidosClient client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder().baseUrl("http://pedidos-service.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PedidosClient(builder.build());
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
                        .body("""
                                {
                                  "status": 404,
                                  "code": "PEDIDOS_NO_ENCONTRADOS",
                                  "message": "No existen pedidos registrados para los siguientes IDs: [999]."
                                }
                                """));

        assertThatThrownBy(() -> client.consultarPorLote(List.of(999)))
                .isInstanceOf(ResourceNotFoundException.class)
                .satisfies(error -> {
                    var b = (BusinessException) error;
                    assertThat(b.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(b.getCode()).isEqualTo(ErrorCodes.RECURSO_NO_ENCONTRADO);
                });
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
        assertRespuestaIncompatible("[{\"nroPedido\":101,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1},"
                + "{\"nroPedido\":102,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1}]");
        assertRespuestaIncompatible("[{\"nroPedido\":null,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1}]");
        assertRespuestaIncompatible("[{\"nroPedido\":101,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1},"
                + "{\"nroPedido\":101,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1}]");
        assertRespuestaIncompatible("[{\"nroPedido\":101.9,\"idDeposito\":4,\"estado\":\"PENDIENTE\",\"peso\":1,\"volumen\":1}]");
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
        assertThatThrownBy(() -> client.consultarPorLote(List.of(101)))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getCode())
                        .isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE));
        server.verify();
    }
}

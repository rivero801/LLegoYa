package backend.llegoya.pedidos;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
                + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
                + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration"
})
@AutoConfigureMockMvc(addFilters = false)
class PedidoApiT16HttpTest {

    private static final String REQUEST_VALIDO = """
            {
              "idDeposito": 8,
              "destinatario": "Lucia Gomez",
              "peso": 3.5,
              "volumen": 0.12,
              "valorDeclarado": 25000.0,
              "esFragil": true,
              "direccionDestino": {
                "calle": "Av. Siempre Viva",
                "altura": 742,
                "piso": "2",
                "departamento": "B",
                "barrio": "Centro",
                "ciudad": "Cordoba",
                "provincia": "Cordoba",
                "codigoPostal": "5000",
                "latitud": -31.41,
                "longitud": -64.18
              }
            }
            """;

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PedidoRepository pedidos;

    @MockitoBean
    private HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;

    @MockitoBean
    private DepositoClient depositos;

    @MockitoBean
    private PedidoWriter writer;

    @Test
    void putPedidoPendienteDevuelvePedidoActualizado() throws Exception {
        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("PENDIENTE"));
        when(writer.actualizar(org.mockito.ArgumentMatchers.eq(42), any(ActualizarPedidoRequest.class)))
                .thenReturn(response("PENDIENTE"));

        mvc.perform(put("/pedidos/42").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nroPedido").value(42))
                .andExpect(jsonPath("$.destinatario").value("Lucia Gomez"))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));

        verify(depositos).validarActivo(8);
        verify(writer).actualizar(org.mockito.ArgumentMatchers.eq(42), any(ActualizarPedidoRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"idDeposito\": 8|\"idDeposito\": 0",
            "\"destinatario\": \"Lucia Gomez\"|\"destinatario\": \" \"",
            "\"peso\": 3.5|\"peso\": 0",
            "\"volumen\": 0.12|\"volumen\": -1",
            "\"valorDeclarado\": 25000.0|\"valorDeclarado\": -1",
            "\"esFragil\": true|\"esFragil\": null",
            "\"calle\": \"Av. Siempre Viva\"|\"calle\": \"\"",
            "\"altura\": 742|\"altura\": 0",
            "\"latitud\": -31.41|\"latitud\": -91"
    })
    void putPedidoConDatosInvalidosDevuelve400SinConsultarServiciosNiPersistir(String reemplazo) throws Exception {
        String[] partes = reemplazo.split("\\|", 2);
        String invalido = REQUEST_VALIDO.replace(partes[0], partes[1]);

        mvc.perform(put("/pedidos/42").contentType("application/json").content(invalido))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDACION_INVALIDA"));

        verify(pedidos, never()).existsById(42);
        verify(depositos, never()).validarActivo(8);
        verify(writer, never()).actualizar(org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    void putPedidoRechazaPedidoInexistenteYEstadoNoPermitido() throws Exception {
        when(pedidos.existsById(404)).thenReturn(false);
        mvc.perform(put("/pedidos/404").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isNotFound());

        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("EN_RUTA"));
        mvc.perform(put("/pedidos/42").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));

        verify(depositos, never()).validarActivo(8);
        verify(writer, never()).actualizar(org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    void putPedidoPropagaErroresDeDepositoYDeEntregas() throws Exception {
        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("PENDIENTE"));
        doThrow(new BusinessException(HttpStatus.NOT_FOUND, "RECURSO_NO_ENCONTRADO", "No existe el depósito."))
                .when(depositos).validarActivo(8);

        mvc.perform(put("/pedidos/42").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isNotFound());

        doThrow(new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "DEPOSITO_INCOMPATIBLE", "Está inactivo."))
                .when(depositos).validarActivo(8);
        mvc.perform(put("/pedidos/42").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isUnprocessableEntity());

        doThrow(new BusinessException(HttpStatus.SERVICE_UNAVAILABLE,
                "SERVICIO_REMOTO_NO_DISPONIBLE", "Entregas no disponible.")).when(depositos).validarActivo(8);
        mvc.perform(put("/pedidos/42").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isServiceUnavailable());

        verify(writer, never()).actualizar(org.mockito.ArgumentMatchers.anyInt(), any());
    }

    @Test
    void patchCancelacionDevuelveCanceladoYMapeaConflictoEnRuta() throws Exception {
        when(pedidos.existsById(42)).thenReturn(true);
        when(pedidos.findEstadoActualByNroPedido(42)).thenReturn(Optional.of("PENDIENTE"));
        when(writer.cancelar(42)).thenReturn(response("CANCELADO"));
        mvc.perform(patch("/pedidos/42/cancelacion"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADO"));
        verify(writer).cancelar(42);

        doThrow(new BusinessException(HttpStatus.CONFLICT, "TRANSICION_ESTADO_INVALIDA",
                "No se puede cancelar el pedido porque está EN_RUTA.")).when(writer).cancelar(43);
        mvc.perform(patch("/pedidos/43/cancelacion"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));

    }

    @Test
    void putYPatchRechazanIdsNoPositivos() throws Exception {
        mvc.perform(put("/pedidos/0").contentType("application/json").content(REQUEST_VALIDO))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/pedidos/-1/cancelacion"))
                .andExpect(status().isBadRequest());

        verify(writer, never()).cancelar(any());
    }

    private PedidoResponse response(String estado) {
        return new PedidoResponse(42, 8, "Lucia Gomez", 3.5, 0.12, 25000.0,
                true, estado, null, null, 0);
    }
}

package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.dto.EntregaResumenDTO;
import backend.llegoya.entregas.dto.EntregaRutaDTO;
import backend.llegoya.entregas.dto.ParadaRutaDTO;
import backend.llegoya.entregas.service.EntregaConsultaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class EntregaConsultaControllerTest {
    private final EntregaConsultaService service = mock(EntregaConsultaService.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new EntregaConsultaController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void listadoConFiltros() throws Exception {
        when(service.listar("EN_CURSO", 7, "AA111BB"))
                .thenReturn(List.of(new EntregaResumenDTO(4, "EN_CURSO", "AA111BB", 7,
                        "Central", 1, null, null)));
        mvc.perform(get("/entregas").param("estado", "EN_CURSO").param("depositoId", "7")
                        .param("matricula", "AA111BB"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].cantidadParadas").value(1));
    }

    @Test void detalleRutaYParadasDevuelvenItinerarioOrdenado() throws Exception {
        var paradas = List.of(new ParadaRutaDTO(5, 1, 101, 201, "PENDIENTE"));
        when(service.obtener(4)).thenReturn(new EntregaDetalleDTO(4, "EN_CURSO", "AA111BB", 7,
                "Central", null, null, paradas));
        when(service.ruta(4)).thenReturn(new EntregaRutaDTO(4, "EN_CURSO", "AA111BB", paradas));
        when(service.paradas(4)).thenReturn(paradas);
        mvc.perform(get("/entregas/4")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paradas[0].nroPedido").value(101));
        mvc.perform(get("/entregas/4/ruta")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paradas[0].orden").value(1));
        mvc.perform(get("/entregas/4/paradas")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].idDireccion").value(201));
    }

    @Test void entregaInexistenteDevuelve404() throws Exception {
        when(service.obtener(99)).thenThrow(new ResourceNotFoundException("No existe"));
        mvc.perform(get("/entregas/99")).andExpect(status().isNotFound());
    }
}

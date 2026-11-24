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
import static org.hamcrest.Matchers.nullValue;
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
        var paradas = List.of(new ParadaRutaDTO(5, 1, 101, 201, "FALLIDA", 1200.5, 240.0,
                java.time.LocalDateTime.of(2026, 11, 23, 10, 30), "domicilio cerrado"));
        when(service.obtener(4)).thenReturn(new EntregaDetalleDTO(4, "EN_CURSO", "AA111BB", 7,
                "Central", null, null, 3000.0, 600.0, paradas));
        when(service.ruta(4)).thenReturn(new EntregaRutaDTO(4, "EN_CURSO", "AA111BB", 3000.0, 600.0, paradas));
        var paradasSinMetricas = List.of(new ParadaRutaDTO(6, 1, 102, 202, "PENDIENTE", null, null, null, null));
        when(service.obtener(5)).thenReturn(new EntregaDetalleDTO(5, "PLANIFICADO", "AA111BB", 7,
                "Central", null, null, null, null, paradasSinMetricas));
        when(service.ruta(5)).thenReturn(new EntregaRutaDTO(5, "PLANIFICADO", "AA111BB", null, null,
                paradasSinMetricas));
        when(service.paradas(4)).thenReturn(paradas);
        mvc.perform(get("/entregas/4")).andExpect(status().isOk())
                .andExpect(jsonPath("$.distanciaMetros").value(3000.0))
                .andExpect(jsonPath("$.duracionSegundos").value(600.0))
                .andExpect(jsonPath("$.paradas[0].nroPedido").value(101));
        mvc.perform(get("/entregas/4/ruta")).andExpect(status().isOk())
                .andExpect(jsonPath("$.distanciaMetros").value(3000.0))
                .andExpect(jsonPath("$.duracionSegundos").value(600.0))
                .andExpect(jsonPath("$.paradas[0].orden").value(1))
                .andExpect(jsonPath("$.paradas[0].distanciaTramoMetros").value(1200.5))
                .andExpect(jsonPath("$.paradas[0].duracionTramoSegundos").value(240.0))
                .andExpect(jsonPath("$.paradas[0].fechaResolucion").exists())
                .andExpect(jsonPath("$.paradas[0].motivoFallo").value("domicilio cerrado"));
        mvc.perform(get("/entregas/5")).andExpect(status().isOk())
                .andExpect(jsonPath("$.distanciaMetros").value(nullValue()))
                .andExpect(jsonPath("$.duracionSegundos").value(nullValue()));
        mvc.perform(get("/entregas/5/ruta")).andExpect(status().isOk())
                .andExpect(jsonPath("$.distanciaMetros").value(nullValue()))
                .andExpect(jsonPath("$.duracionSegundos").value(nullValue()))
                .andExpect(jsonPath("$.paradas[0].distanciaTramoMetros").value(nullValue()))
                .andExpect(jsonPath("$.paradas[0].duracionTramoSegundos").value(nullValue()));
        mvc.perform(get("/entregas/4/paradas")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].idDireccion").value(201));
    }

    @Test void entregaInexistenteDevuelve404() throws Exception {
        when(service.obtener(99)).thenThrow(new ResourceNotFoundException("No existe"));
        mvc.perform(get("/entregas/99")).andExpect(status().isNotFound());
    }
}

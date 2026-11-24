package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.service.ParadaEstadoService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ParadaEstadoControllerTest {
    private final ParadaEstadoService service = org.mockito.Mockito.mock(ParadaEstadoService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ParadaEstadoController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void endpointDevuelveLaParadaActualizada() throws Exception {
        when(service.registrarEntrega(501)).thenReturn(new ParadaConsultaDTO(501, 1, 42, 88,
                "ENTREGADA", LocalDateTime.of(2026, 11, 23, 10, 30), null, null));

        mvc.perform(patch("/paradas/501/entrega"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codParada").value(501))
                .andExpect(jsonPath("$.estado").value("ENTREGADA"))
                .andExpect(jsonPath("$.fechaResolucion").value("2026-11-23T10:30:00"));

        verify(service).registrarEntrega(501);
    }

    @Test
    void endpointDeFalloDevuelveLaParadaActualizada() throws Exception {
        when(service.registrarFallo(501, "domicilio cerrado")).thenReturn(new ParadaConsultaDTO(501, 1, 42, 88,
                "FALLIDA", LocalDateTime.of(2026, 11, 23, 10, 30), "domicilio cerrado", null));

        mvc.perform(patch("/paradas/501/fallo").contentType("application/json")
                        .content("{\"motivo\":\"domicilio cerrado\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codParada").value(501))
                .andExpect(jsonPath("$.estado").value("FALLIDA"))
                .andExpect(jsonPath("$.motivoFallo").value("domicilio cerrado"));

        verify(service).registrarFallo(501, "domicilio cerrado");
    }

    @Test
    void endpointDeFalloRechazaMotivoVacio() throws Exception {
        mvc.perform(patch("/paradas/501/fallo").contentType("application/json")
                        .content("{\"motivo\":\" \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void endpointDeFalloRechazaMotivoDeMasDeMilCaracteres() throws Exception {
        String motivo = "x".repeat(1001);

        mvc.perform(patch("/paradas/501/fallo").contentType("application/json")
                        .content("{\"motivo\":\"" + motivo + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }
}

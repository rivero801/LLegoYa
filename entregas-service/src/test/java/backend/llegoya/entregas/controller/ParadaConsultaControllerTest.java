package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.EntregaAsociadaDTO;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.service.ParadaConsultaService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ParadaConsultaControllerTest {
    private final ParadaConsultaService service = mock(ParadaConsultaService.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ParadaConsultaController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void listadoFiltradoIncluyeDatosDeEntrega() throws Exception {
        when(service.listar(4, "PENDIENTE", 101)).thenReturn(List.of(dto()));
        mvc.perform(get("/paradas").param("entregaId", "4").param("estado", "PENDIENTE")
                        .param("nroPedido", "101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].entrega.idEntrega").value(4))
                .andExpect(jsonPath("$[0].entrega.matricula").value("AA111BB"));
    }

    @Test void detalleInexistenteDevuelve404() throws Exception {
        when(service.obtener(99)).thenThrow(new ResourceNotFoundException("No existe"));
        mvc.perform(get("/paradas/99")).andExpect(status().isNotFound());
    }

    private static ParadaConsultaDTO dto() {
        return new ParadaConsultaDTO(5, 1, 101, 201, "PENDIENTE",
                null, null, new EntregaAsociadaDTO(4, "EN_CURSO", "AA111BB", 7, "Central"));
    }
}

package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.service.EntregaEstadoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.time.LocalDateTime;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EntregaEstadoControllerTest {
    private final EntregaEstadoService service = mock(EntregaEstadoService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new EntregaEstadoController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void iniciarDevuelve200YDelegaAlServicio() throws Exception {
        mvc.perform(patch("/entregas/70/inicio"))
                .andExpect(status().isOk());

        verify(service).iniciar(70);
    }

    @Test
    void cierreAceptaBodyOpcionalYDevuelveDetalle() throws Exception {
        when(service.cerrar(70, null)).thenReturn(detalle());
        when(service.cerrar(70, false)).thenReturn(detalle());
        when(service.cerrar(70, true)).thenReturn(detalle());

        mvc.perform(patch("/entregas/70/cierre"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("FINALIZADO"));
        mvc.perform(patch("/entregas/70/cierre").contentType("application/json")
                        .content("{\"requiereMantenimiento\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("FINALIZADO"));
        mvc.perform(patch("/entregas/70/cierre").contentType("application/json")
                        .content("{\"requiereMantenimiento\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fechaFin").exists());

        verify(service).cerrar(70, null);
        verify(service).cerrar(70, false);
        verify(service).cerrar(70, true);
    }

    @Test
    void devuelveConflictoCuandoElServicioRechazaLaTransicion() throws Exception {
        when(service.cerrar(70, null)).thenThrow(new BusinessException(HttpStatus.CONFLICT,
                "TRANSICION_ESTADO_INVALIDA", "Hay paradas pendientes."));

        mvc.perform(patch("/entregas/70/cierre"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSICION_ESTADO_INVALIDA"));
    }

    private static EntregaDetalleDTO detalle() {
        return new EntregaDetalleDTO(70, "FINALIZADO", "AA111BB", 7, "Central",
                LocalDateTime.now().minusHours(1), LocalDateTime.now(), null, null, List.of());
    }
}

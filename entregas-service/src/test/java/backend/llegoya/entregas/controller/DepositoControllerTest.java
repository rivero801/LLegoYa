package backend.llegoya.entregas.controller;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.CrearDepositoRequest;
import backend.llegoya.entregas.dto.DireccionRequest;
import backend.llegoya.entregas.service.DepositoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DepositoControllerTest {
    DepositoService service = mock(DepositoService.class);
    MockMvc mvc;
    ObjectMapper json = new ObjectMapper();

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new DepositoController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void crearResponde201() throws Exception {
        when(service.crear(any())).thenReturn(dto());
        mvc.perform(post("/depositos").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(new CrearDepositoRequest("Central", direccion()))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.idDeposito").value(1));
    }

    @Test void requestInvalidoResponde400() throws Exception {
        mvc.perform(post("/depositos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"\",\"direccion\":{\"calle\":\"A\",\"altura\":1,\"ciudad\":\"C\",\"provincia\":\"P\",\"codigoPostal\":\"X\",\"latitud\":91,\"longitud\":0}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDACION_INVALIDA"));
    }

    @Test void consultaInexistenteResponde404() throws Exception {
        when(service.obtener(99)).thenThrow(new ResourceNotFoundException("No existe"));
        mvc.perform(get("/depositos/99")).andExpect(status().isNotFound());
    }

    private static DepositoDTO dto() {
        return new DepositoDTO(1, "Central", true,
                new DireccionDTO(2, "Rivadavia", 100, null, null, null, "Córdoba", "Córdoba", "5000", -31.4, -64.2));
    }

    private static DireccionRequest direccion() {
        return new DireccionRequest("Rivadavia", 100, null, null, null, "Córdoba", "Córdoba", "5000", -31.4, -64.2);
    }
}

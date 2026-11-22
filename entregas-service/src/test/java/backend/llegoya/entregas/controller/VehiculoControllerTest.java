package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.service.VehiculoService;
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

class VehiculoControllerTest {
    private final VehiculoService service = mock(VehiculoService.class);
    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new VehiculoController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void crearResponde201() throws Exception {
        when(service.crear(any())).thenReturn(dto());
        mvc.perform(post("/vehiculos").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(new CrearVehiculoRequest("AA111BB", 1, 1200.0, 8.0))))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.codMatricula").value("AA111BB"));
    }

    @Test void capacidadInvalidaResponde400() throws Exception {
        mvc.perform(post("/vehiculos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codMatricula\":\"AA111BB\",\"depositoId\":1,\"pesoMaximo\":0,\"volumenMaximo\":8}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDACION_INVALIDA"));
    }

    @Test void vehiculoInexistenteResponde404() throws Exception {
        when(service.obtener("AA111BB")).thenThrow(new ResourceNotFoundException("No existe"));
        mvc.perform(get("/vehiculos/AA111BB")).andExpect(status().isNotFound());
    }

    @Test void listadoPasaFiltros() throws Exception {
        when(service.listar("DISPONIBLE", 1)).thenReturn(java.util.List.of(dto()));
        mvc.perform(get("/vehiculos").param("estado", "DISPONIBLE").param("depositoId", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].estado").value("DISPONIBLE"));
        verify(service).listar("DISPONIBLE", 1);
    }

    private static VehiculoDTO dto() {
        return new VehiculoDTO("AA111BB", 1, "DISPONIBLE", 1200.0, 8.0);
    }
}

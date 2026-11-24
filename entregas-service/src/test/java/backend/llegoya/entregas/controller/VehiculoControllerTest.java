package backend.llegoya.entregas.controller;

import backend.llegoya.commons.exception.GlobalExceptionHandler;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.service.VehiculoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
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

    @Test void altaRechazaPesoNegativo() throws Exception {
        requestInvalido("POST", "/vehiculos",
                "{\"codMatricula\":\"AA111BB\",\"depositoId\":1,\"pesoMaximo\":-1,\"volumenMaximo\":8}");
    }

    @Test void altaRechazaVolumenNegativo() throws Exception {
        requestInvalido("POST", "/vehiculos",
                "{\"codMatricula\":\"AA111BB\",\"depositoId\":1,\"pesoMaximo\":1,\"volumenMaximo\":-8}");
    }

    @Test void altaRechazaMatriculaDeMasDe20Caracteres() throws Exception {
        requestInvalido("POST", "/vehiculos",
                "{\"codMatricula\":\"123456789012345678901\",\"depositoId\":1,\"pesoMaximo\":1,\"volumenMaximo\":8}");
    }

    @Test void edicionRechazaPesoNegativo() throws Exception {
        requestInvalido("PUT", "/vehiculos/AA111BB",
                "{\"codMatricula\":\"AA111BB\",\"depositoId\":1,\"pesoMaximo\":-1,\"volumenMaximo\":8}");
    }

    @Test void edicionRechazaVolumenNegativo() throws Exception {
        requestInvalido("PUT", "/vehiculos/AA111BB",
                "{\"codMatricula\":\"AA111BB\",\"depositoId\":1,\"pesoMaximo\":1,\"volumenMaximo\":-8}");
    }

    @Test void edicionRechazaMatriculaDeMasDe20Caracteres() throws Exception {
        requestInvalido("PUT", "/vehiculos/AA111BB",
                "{\"codMatricula\":\"123456789012345678901\",\"depositoId\":1,\"pesoMaximo\":1,\"volumenMaximo\":8}");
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

    @Test void cambioDisponibilidadPermitidoResponde200EnAmbosSentidos() throws Exception {
        when(service.cambiarEstado("AA111BB", backend.llegoya.entregas.entity.enums.EstadoVehiculo.EN_MANTENIMIENTO))
                .thenReturn(new VehiculoDTO("AA111BB", 1, "EN_MANTENIMIENTO", 1200.0, 8.0));
        mvc.perform(patch("/vehiculos/AA111BB/disponibilidad").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"EN_MANTENIMIENTO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("EN_MANTENIMIENTO"));

        when(service.cambiarEstado("AA111BB", backend.llegoya.entregas.entity.enums.EstadoVehiculo.DISPONIBLE))
                .thenReturn(dto());
        mvc.perform(patch("/vehiculos/AA111BB/disponibilidad").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"DISPONIBLE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("DISPONIBLE"));
    }

    @Test void cambioDisponibilidadAEnViajeResponde409() throws Exception {
        when(service.cambiarEstado("AA111BB", backend.llegoya.entregas.entity.enums.EstadoVehiculo.EN_VIAJE))
                .thenThrow(new BusinessException(HttpStatus.CONFLICT, ErrorCodes.VEHICULO_NO_DISPONIBLE,
                        "Transición no permitida"));
        mvc.perform(patch("/vehiculos/AA111BB/disponibilidad").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"EN_VIAJE\"}"))
                .andExpect(status().isConflict());
    }

    private void requestInvalido(String method, String path, String body) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .request(org.springframework.http.HttpMethod.valueOf(method), path)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDACION_INVALIDA"));
    }

    private static VehiculoDTO dto() {
        return new VehiculoDTO("AA111BB", 1, "DISPONIBLE", 1200.0, 8.0);
    }
}

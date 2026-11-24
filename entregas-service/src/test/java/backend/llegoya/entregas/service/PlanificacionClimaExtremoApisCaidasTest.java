package backend.llegoya.entregas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.EntregaPlanificadaResponseDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import backend.llegoya.entregas.dto.ResultadoValidacionPlanificacion;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.geocoding.Coordenadas;
import backend.llegoya.entregas.geocoding.Geocodificador;
import backend.llegoya.entregas.routing.PuntoRuta;
import backend.llegoya.entregas.routing.RutaPlanificada;
import backend.llegoya.entregas.routing.Ruteador;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

/**
 * Pruebas integrales de flujo de planificación ante clima extremo y APIs caídas (T40 / RN02 / F04 / F08).
 *
 * <p>Verifica que ante condiciones climáticas adversas o indisponibilidad de proveedores externos
 * (Nominatim, OSRM, Open-Meteo), el sistema rechace la operación con los códigos HTTP adecuados
 * (422 para clima adverso o geocodificación fallida, 503 para proveedores caídos o datos inválidos),
 * interrumpa la cadena de llamadas subsecuentes (short-circuit) y garantice la total ausencia de
 * persistencia o escrituras parciales.</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PlanificacionClimaExtremoApisCaidasTest {

    private static final String MATRICULA = "ZZ928ZZ";
    private static final int ID_DEPOSITO = 1;
    private static final int NRO_PEDIDO = 91001;
    private static final Coordenadas COORD_DEPOSITO = new Coordenadas(-31.4000, -64.1000);
    private static final Coordenadas COORD_DESTINO = new Coordenadas(-31.5000, -64.2000);

    @Mock
    private PlanificacionValidacionService validacion;

    @Mock
    private Geocodificador geocodificador;

    @Mock
    private Ruteador ruteador;

    @Mock
    private ClimaService clima;

    @Mock
    private PlanificacionPersistencia persistencia;

    private PlanificacionService service;

    private PlanificarEntregaRequestDTO solicitud;
    private Deposito deposito;
    private Vehiculo vehiculo;
    private PedidoResumenDTO pedidoConCoordenadas;
    private PedidoResumenDTO pedidoSinCoordenadas;

    @BeforeEach
    void setUp() {
        service = new PlanificacionService(validacion, geocodificador, ruteador, clima, persistencia);
        solicitud = new PlanificarEntregaRequestDTO(ID_DEPOSITO, MATRICULA, List.of(NRO_PEDIDO));

        Direccion dirDeposito = new Direccion("Origen", 123, null, null, null, "Córdoba", "Córdoba", "X5000",
                COORD_DEPOSITO.latitud(), COORD_DEPOSITO.longitud());
        deposito = new Deposito("Depósito Central", true, dirDeposito);
        deposito.setIdDeposito(ID_DEPOSITO);

        Estado estadoDisponible = new Estado();
        estadoDisponible.setNombre("DISPONIBLE");
        vehiculo = new Vehiculo(MATRICULA, deposito, estadoDisponible, 1000.0, 10.0);

        DireccionDTO dirDestinoConCoord = new DireccionDTO(81, "Destino 91001", 456, null, null, null,
                "Córdoba", "Córdoba", "X5000", COORD_DESTINO.latitud(), COORD_DESTINO.longitud());
        pedidoConCoordenadas = new PedidoResumenDTO(NRO_PEDIDO, ID_DEPOSITO, "PENDIENTE", 5.0, 1.0, false, dirDestinoConCoord);

        DireccionDTO dirDestinoSinCoord = new DireccionDTO(81, "Destino 91001", 456, null, null, null,
                "Córdoba", "Córdoba", "X5000", null, null);
        pedidoSinCoordenadas = new PedidoResumenDTO(NRO_PEDIDO, ID_DEPOSITO, "PENDIENTE", 5.0, 1.0, false, dirDestinoSinCoord);
    }

    private void simularValidacionExitosa(PedidoResumenDTO pedido) {
        var resultadoValidacion = new ResultadoValidacionPlanificacion(
                deposito, vehiculo, List.of(pedido), BigDecimal.valueOf(5.0), BigDecimal.valueOf(1.0));
        when(validacion.validar(solicitud)).thenReturn(resultadoValidacion);
    }

    private void simularRutaExitosa() {
        var tramos = List.of(new RutaPlanificada.Tramo(800.0, 400.0));
        var ruta = new RutaPlanificada(List.of(0), 800.0, 400.0, tramos);
        when(ruteador.calcularRuta(any(PuntoRuta.class), any())).thenReturn(ruta);
    }

    // =========================================================================
    // 1. Escenario exitoso con proveedores simulados
    // =========================================================================
    @Test
    void planificacionExitosaConProveedoresNormales() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        var respuestaEsperada = new EntregaPlanificadaResponseDTO(
                10, ID_DEPOSITO, MATRICULA, "PLANIFICADO", Instant.now(), List.of());
        when(persistencia.crear(any(ResultadoValidacionPlanificacion.class), any(RutaPlanificada.class), any()))
                .thenReturn(respuestaEsperada);

        EntregaPlanificadaResponseDTO resultado = service.planificar(solicitud);

        assertThat(resultado).isNotNull();
        assertThat(resultado.idEntrega()).isEqualTo(10);
        assertThat(resultado.estado()).isEqualTo("PLANIFICADO");

        // Verifica que se consultó clima tanto para origen como para destino
        var captor = ArgumentCaptor.forClass(Duration.class);
        verify(clima).verificarApto(eq(COORD_DEPOSITO), captor.capture());
        verify(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));
        assertThat(captor.getValue().toSeconds()).isEqualTo(400); // 400s de duración

        verify(persistencia).crear(any(ResultadoValidacionPlanificacion.class), any(RutaPlanificada.class), any());
    }

    // =========================================================================
    // 2. Planificación rechazada por lluvia extrema (>= 20 mm/h)
    // =========================================================================
    @Test
    void planificacionRechazadaPorLluviaExtremaEnDestino() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Lluvia intensa de 25.0 mm/h prevista en la hora meteorológica (umbral 20.0 mm/h)."))
                .when(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("Lluvia intensa de 25.0 mm/h");
                });

        // Garantía estricta: ninguna persistencia ni efecto colateral
        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 3. Planificación rechazada por ráfagas extremas (>= 70 km/h)
    // =========================================================================
    @Test
    void planificacionRechazadaPorRafagasExtremasEnDestino() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Ráfagas de viento de 85.0 km/h previstas en la hora meteorológica (umbral 70.0 km/h)."))
                .when(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("Ráfagas de viento de 85.0 km/h");
                });

        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 4. Planificación rechazada por visibilidad reducida (< 200 m)
    // =========================================================================
    @Test
    void planificacionRechazadaPorVisibilidadReducidaEnDestino() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Visibilidad de 150.0 m en la muestra horaria (umbral mínimo 200.0 m)."))
                .when(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("Visibilidad de 150.0 m");
                });

        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 5. Planificación rechazada por tormenta con granizo (WMO 96 y 99)
    // =========================================================================
    @Test
    void planificacionRechazadaPorGranizoWmo96() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Tormenta con granizo en la muestra horaria de las 2026-11-23T10:00:00Z (código WMO 96)."))
                .when(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("código WMO 96");
                });

        verifyNoInteractions(persistencia);
    }

    @Test
    void planificacionRechazadaPorGranizoWmo99() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Tormenta con granizo en la muestra horaria adyacente al recorrido (código WMO 99)."))
                .when(clima).verificarApto(eq(COORD_DESTINO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("código WMO 99");
                });

        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 6. Planificación rechazada por clima adverso en depósito de origen
    // =========================================================================
    @Test
    void planificacionRechazadaPorClimaAdversoEnDepositoOrigen() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO,
                "Ráfagas de viento de 90.0 km/h previstas en la hora meteorológica del depósito."))
                .when(clima).verificarApto(eq(COORD_DEPOSITO), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                    assertThat(error.getMessage()).contains("depósito");
                });

        // Al fallar en el origen, no debe continuar evaluando los destinos
        verify(clima, never()).verificarApto(eq(COORD_DESTINO), any(Duration.class));
        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 7. Planificación rechazada por falla de Nominatim (503 / 422)
    // =========================================================================
    @Test
    void planificacionRechazadaPorFallaDeNominatimNoLlamaAOsrmNiClimaNiPersistencia() {
        simularValidacionExitosa(pedidoSinCoordenadas);

        when(geocodificador.geocodificar(any(DireccionDTO.class)))
                .thenThrow(new ExternalServiceUnavailableException("El servicio de geocodificación no está disponible."));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error.getMessage()).isEqualTo("El servicio de geocodificación no está disponible.");
                });

        // Short-circuit: no se llama a ruteo, ni a clima, ni a persistencia
        verifyNoInteractions(ruteador);
        verifyNoInteractions(clima);
        verifyNoInteractions(persistencia);
    }

    @Test
    void planificacionRechazadaPorDireccionInvalidaEnNominatimNoLlamaAOsrmNiClimaNiPersistencia() {
        simularValidacionExitosa(pedidoSinCoordenadas);

        when(geocodificador.geocodificar(any(DireccionDTO.class)))
                .thenThrow(new UnprocessableEntityException(ErrorCodes.GEOCODIFICACION_FALLIDA,
                        "No se encontró una ubicación para la dirección indicada."));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.GEOCODIFICACION_FALLIDA);
                });

        verifyNoInteractions(ruteador);
        verifyNoInteractions(clima);
        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 8. Planificación rechazada por falla de OSRM (503)
    // =========================================================================
    @Test
    void planificacionRechazadaPorFallaDeOsrmNoLlamaAClimaNiPersistencia() {
        simularValidacionExitosa(pedidoConCoordenadas);

        when(ruteador.calcularRuta(any(PuntoRuta.class), any()))
                .thenThrow(new ExternalServiceUnavailableException("El servicio de rutas no está disponible."));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                });

        // Short-circuit: no se evalúa clima ni se persiste
        verifyNoInteractions(clima);
        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 9. Planificación rechazada por falla de Open-Meteo (503)
    // =========================================================================
    @Test
    void planificacionRechazadaPorFallaDeOpenMeteoNoLlamaAPersistencia() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new ExternalServiceUnavailableException("El servicio de clima no está disponible."))
                .when(clima).verificarApto(any(Coordenadas.class), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error.getMessage()).isEqualTo("El servicio de clima no está disponible.");
                });

        verifyNoInteractions(persistencia);
    }

    // =========================================================================
    // 10. Planificación rechazada por datos meteorológicos inválidos o insuficientes (503)
    // =========================================================================
    @Test
    void planificacionRechazadaPorDatosClimaInvalidosOInsuficientesNoLlamaAPersistencia() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new ExternalServiceUnavailableException("Open-Meteo devolvió valores de clima inválidos."))
                .when(clima).verificarApto(any(Coordenadas.class), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error.getMessage()).contains("inválidos");
                });

        verifyNoInteractions(persistencia);
    }

    @Test
    void planificacionRechazadaPorCoberturaMeteorologicaInsuficienteNoLlamaAPersistencia() {
        simularValidacionExitosa(pedidoConCoordenadas);
        simularRutaExitosa();

        doThrow(new ExternalServiceUnavailableException("Open-Meteo devolvió una respuesta incompleta para la consulta de clima."))
                .when(clima).verificarApto(any(Coordenadas.class), any(Duration.class));

        assertThatThrownBy(() -> service.planificar(solicitud))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(error.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    assertThat(error.getMessage()).contains("incompleta");
                });

        verifyNoInteractions(persistencia);
    }
}

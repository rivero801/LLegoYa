package backend.llegoya.entregas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import backend.llegoya.entregas.meteo.ConsultorClima;
import backend.llegoya.entregas.meteo.HoraClima;
import backend.llegoya.entregas.meteo.PronosticoClima;
import backend.llegoya.entregas.meteo.ReglasClima;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class ClimaServiceTest {
    private static final Coordenadas PUNTO = new Coordenadas(-31.4125, -64.1982);
    private static final Duration VENTANA = Duration.ofHours(2);
    private static final Instant HORA = Instant.parse("2026-11-23T15:00:00Z");

    @Mock
    private ConsultorClima consultor;

    private ClimaService service;

    @BeforeEach
    void setUp() {
        service = new ClimaService(consultor, new ReglasClima());
    }

    @Test
    void noBloqueaCuandoElPronosticoEsApto() {
        when(consultor.consultar(PUNTO, VENTANA)).thenReturn(pronosticoApto());

        assertThatCode(() -> service.verificarApto(PUNTO, VENTANA))
                .doesNotThrowAnyException();
        verify(consultor).consultar(PUNTO, VENTANA);
    }

    @Test
    void bloqueaConClimaAdversoYExponeElDetalle() {
        when(consultor.consultar(PUNTO, VENTANA)).thenReturn(pronosticoAdverso());

        assertThatThrownBy(() -> service.verificarApto(PUNTO, VENTANA))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasMessageContaining("Clima adverso")
                .hasMessageContaining("Lluvia intensa")
                .hasMessageContaining("Ráfagas de viento")
                .hasMessageContaining("Visibilidad")
                .hasMessageContaining("Tormenta con granizo")
                .satisfies(error -> {
                    var business = (BusinessException) error;
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                    assertThat(business.getCode()).isEqualTo(ErrorCodes.CLIMA_ADVERSO);
                });
        verify(consultor).consultar(PUNTO, VENTANA);
    }

    @Test
    void propagaLaIndisponibilidadDelProveedor() {
        when(consultor.consultar(PUNTO, VENTANA))
                .thenThrow(new ExternalServiceUnavailableException("El servicio de clima no está disponible."));

        assertThatThrownBy(() -> service.verificarApto(PUNTO, VENTANA))
                .isInstanceOf(ExternalServiceUnavailableException.class)
                .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verify(consultor).consultar(PUNTO, VENTANA);
    }

    @Test
    void evaluarDevuelveLasAlertasDeClimaAdverso() {
        when(consultor.consultar(PUNTO, VENTANA)).thenReturn(pronosticoAdverso());

        var evaluacion = service.evaluar(PUNTO, VENTANA);

        assertThat(evaluacion.apto()).isFalse();
        assertThat(evaluacion.alertas()).hasSize(4);
        verify(consultor).consultar(PUNTO, VENTANA);
    }

    @Test
    void evaluarDevuelveLaEvaluacionYConsultaElPuntoYLaVentana() {
        when(consultor.consultar(PUNTO, VENTANA)).thenReturn(pronosticoApto());

        var evaluacion = service.evaluar(PUNTO, VENTANA);

        assertThat(evaluacion.apto()).isTrue();
        assertThat(evaluacion.alertas()).isEmpty();
        verify(consultor).consultar(PUNTO, VENTANA);
    }

    private static PronosticoClima pronosticoApto() {
        return new PronosticoClima(List.of(
                new HoraClima(HORA, 1.0, 10.0, 10000.0, 3)));
    }

    private static PronosticoClima pronosticoAdverso() {
        return new PronosticoClima(List.of(
                new HoraClima(HORA, 25.0, 75.0, 150.0, 96)));
    }
}

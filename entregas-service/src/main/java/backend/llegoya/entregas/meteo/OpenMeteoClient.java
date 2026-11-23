package backend.llegoya.entregas.meteo;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Cliente de la API de pronóstico de Open-Meteo.
 *
 * <p>Consulta la precipitación, las ráfagas, la visibilidad y el código WMO por hora. La
 * respuesta se valida de forma estricta: cualquier dato faltante o fuera de rango se informa
 * como indisponibilidad del proveedor y nunca se interpreta como clima apto.</p>
 */
@Component
public class OpenMeteoClient implements ConsultorClima {
    private static final String SERVICIO_NO_DISPONIBLE = "El servicio de clima no está disponible.";
    private static final String RESPUESTA_INCOMPLETA =
            "Open-Meteo devolvió una respuesta incompleta para la consulta de clima.";
    private static final String VALORES_INVALIDOS =
            "Open-Meteo devolvió valores de clima inválidos.";
    private static final int MAX_HORAS = 384;
    private static final long SEGUNDOS_POR_HORA = 3600;

    private final RestClient restClient;

    public OpenMeteoClient(@Qualifier("openMeteoRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public PronosticoClima consultar(Coordenadas punto, Duration ventana) {
        if (punto == null) {
            throw new IllegalArgumentException("Las coordenadas de la consulta de clima son obligatorias.");
        }
        int horas = horasDe(ventana);
        try {
            OpenMeteoResponse respuesta = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/v1/forecast")
                            .queryParam("latitude", punto.latitud())
                            .queryParam("longitude", punto.longitud())
                            .queryParam("hourly", "precipitation,wind_gusts_10m,visibility,weather_code")
                            .queryParam("forecast_hours", horas)
                            .queryParam("timeformat", "unixtime")
                            .queryParam("wind_speed_unit", "kmh")
                            .queryParam("precipitation_unit", "mm")
                            .build())
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(),
                            (request, response) -> {
                                throw noDisponible();
                            })
                    .body(OpenMeteoResponse.class);
            return convertir(respuesta, horas);
        } catch (ExternalServiceUnavailableException exception) {
            throw exception;
        } catch (RestClientException exception) {
            throw noDisponible(exception);
        }
    }

    private int horasDe(Duration ventana) {
        if (ventana == null || ventana.isZero() || ventana.isNegative()) {
            throw new IllegalArgumentException("La ventana de clima debe ser positiva.");
        }
        if (ventana.compareTo(Duration.ofDays(16)) > 0) {
            throw new IllegalArgumentException("La ventana de clima no puede superar los 16 días.");
        }
        long segundos = ventana.toSeconds();
        long horas = Math.max(1, (segundos + SEGUNDOS_POR_HORA - 1) / SEGUNDOS_POR_HORA);
        return (int) Math.min(MAX_HORAS, horas + 1);
    }

    private PronosticoClima convertir(OpenMeteoResponse respuesta, int horasEsperadas) {
        if (respuesta == null || respuesta.hourly() == null) {
            throw respuestaIncompleta();
        }
        Horario horario = respuesta.hourly();
        if (horario.time() == null || horario.precipitation() == null
                || horario.windGusts10m() == null || horario.visibility() == null
                || horario.weatherCode() == null) {
            throw respuestaIncompleta();
        }
        int cantidad = horario.time().size();
        if (cantidad != horasEsperadas || cantidad == 0
                || horario.precipitation().size() != cantidad
                || horario.windGusts10m().size() != cantidad
                || horario.visibility().size() != cantidad
                || horario.weatherCode().size() != cantidad) {
            throw respuestaIncompleta();
        }
        try {
            List<HoraClima> horas = IntStream.range(0, cantidad)
                    .mapToObj(indice -> new HoraClima(
                            instante(horario.time().get(indice)),
                            valor(horario.precipitation().get(indice)),
                            valor(horario.windGusts10m().get(indice)),
                            valor(horario.visibility().get(indice)),
                            codigo(horario.weatherCode().get(indice))))
                    .toList();
            return new PronosticoClima(horas);
        } catch (DateTimeException | IllegalArgumentException exception) {
            throw valoresInvalidos();
        }
    }

    private Instant instante(Long epochSegundos) {
        if (epochSegundos == null) {
            throw valoresInvalidos();
        }
        return Instant.ofEpochSecond(epochSegundos);
    }

    private double valor(Double valor) {
        if (valor == null || !Double.isFinite(valor) || valor < 0) {
            throw valoresInvalidos();
        }
        return valor;
    }

    private int codigo(Integer codigo) {
        if (codigo == null || codigo < 0 || codigo > 99) {
            throw valoresInvalidos();
        }
        return codigo;
    }

    private ExternalServiceUnavailableException respuestaIncompleta() {
        return noDisponible(RESPUESTA_INCOMPLETA);
    }

    private ExternalServiceUnavailableException valoresInvalidos() {
        return noDisponible(VALORES_INVALIDOS);
    }

    private ExternalServiceUnavailableException noDisponible() {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE);
    }

    private ExternalServiceUnavailableException noDisponible(String mensaje) {
        return new ExternalServiceUnavailableException(mensaje);
    }

    private ExternalServiceUnavailableException noDisponible(Throwable cause) {
        return new ExternalServiceUnavailableException(SERVICIO_NO_DISPONIBLE, cause);
    }

    private record OpenMeteoResponse(Horario hourly) {
    }

    private record Horario(
            List<Long> time,
            List<Double> precipitation,
            @JsonProperty("wind_gusts_10m") List<Double> windGusts10m,
            List<Double> visibility,
            @JsonProperty("weather_code") List<Integer> weatherCode
    ) {
    }
}

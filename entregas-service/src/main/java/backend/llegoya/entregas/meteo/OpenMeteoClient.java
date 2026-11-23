package backend.llegoya.entregas.meteo;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente de la API de pronóstico de Open‑Meteo.
 *
 * <p>Consulta la precipitación, las ráfagas, la visibilidad y el código WMO por hora.
 * La respuesta se valida de forma estricta: cualquier dato faltante o fuera de rango se informa
 * como indisponibilidad del proveedor y nunca se interpreta como clima apto.</p>
 *
 * <p>El pronóstico describe el punto consultado. Los agregados no permiten ubicar el
 * fenómeno dentro de su hora y la disponibilidad de códigos de granizo depende del modelo.</p>
 */
@Component
public class OpenMeteoClient implements ConsultorClima {
    private static final String SERVICIO_NO_DISPONIBLE = "El servicio de clima no está disponible.";
    private static final String RESPUESTA_INCOMPLETA = "Open-Meteo devolvió una respuesta incompleta para la consulta de clima.";
    private static final String VALORES_INVALIDOS = "Open-Meteo devolvió valores de clima inválidos.";
    private static final Duration HORIZONTE = Duration.ofDays(16);
    private static final DateTimeFormatter HORA_UTC = new DateTimeFormatterBuilder()
            .appendValue(ChronoField.YEAR, 4).appendPattern("-MM-dd'T'HH:mm")
            .toFormatter(Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final Map<String, String> UNIDADES = Map.of(
            "time", "unixtime", "precipitation", "mm", "wind_gusts_10m", "km/h",
            "visibility", "m", "weather_code", "wmo code");
    // Conjunto de códigos WMO reconocidos por Open‑Meteo (documentados en su API)
    private static final Set<Integer> CODIGOS_WMO_VALIDOS = Set.of(
            0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57,
            61, 63, 65, 66, 67, 71, 73, 75, 77,
            80, 81, 82, 85, 86, 95, 96, 97, 99);

    private final RestClient restClient;
    private final Clock reloj;

    @Autowired
    public OpenMeteoClient(@Qualifier("openMeteoRestClient") RestClient restClient) {
        this(restClient, Clock.systemUTC());
    }

    OpenMeteoClient(RestClient restClient, Clock reloj) {
        var json = JsonMapper.builder()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .build();
        this.restClient = restClient.mutate()
                .configureMessageConverters(converters -> converters.withJsonConverter(new JacksonJsonHttpMessageConverter(json)))
                .build();
        this.reloj = reloj;
    }

    @Override
    public PronosticoClima consultar(Coordenadas punto, Duration ventana) {
        if (punto == null) {
            throw new IllegalArgumentException("Las coordenadas de la consulta de clima son obligatorias.");
        }
        Ventana pronostico = calcularVentana(ventana);
        String primera = HORA_UTC.format(pronostico.primera());
        String ultima = HORA_UTC.format(pronostico.ultima());
        try {
            OpenMeteoResponse respuesta = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/v1/forecast")
                            .queryParam("latitude", punto.latitud())
                            .queryParam("longitude", punto.longitud())
                            .queryParam("hourly", "precipitation,wind_gusts_10m,visibility,weather_code")
                            .queryParam("start_hour", primera)
                            .queryParam("end_hour", ultima)
                            .queryParam("timezone", "GMT")
                            .queryParam("timeformat", "unixtime")
                            .queryParam("wind_speed_unit", "kmh")
                            .queryParam("precipitation_unit", "mm")
                            .build())
                    .retrieve()
                    .onStatus(status -> !status.is2xxSuccessful(), (req, res) -> {
                        throw noDisponible();
                    })
                    .body(OpenMeteoResponse.class);
            return convertir(respuesta, pronostico);
        } catch (RestClientException e) {
            // El transporte puede incluir coordenadas, URLs o fragmentos del cuerpo en la causa.
            throw noDisponible();
        }
    }

    private Ventana calcularVentana(Duration duracion) {
        if (duracion == null || duracion.isZero() || duracion.isNegative()) {
            throw new IllegalArgumentException("La ventana de clima debe ser positiva.");
        }
        if (duracion.compareTo(HORIZONTE) > 0) {
            throw respuestaIncompleta();
        }
        try {
            Instant salida = reloj.instant();
            Instant llegada = salida.plus(duracion);
            Instant primera = salida.truncatedTo(ChronoUnit.HOURS);
            Instant llegadaTruncada = llegada.truncatedTo(ChronoUnit.HOURS);
            Instant ultima = llegada.equals(llegadaTruncada) ? llegadaTruncada
                    : llegadaTruncada.plus(1, ChronoUnit.HOURS);
            // Las muestras instantáneas enmarcan el recorrido. Se usan como aproximación
            // conservadora sin inferir continuidad ni interpolar códigos WMO.
            // Para el rango explícito de /v1/forecast en GMT, el día UTC actual cuenta como día 1.
            Instant limiteExclusivo = salida.truncatedTo(ChronoUnit.DAYS).plus(HORIZONTE);
            if (!ultima.isBefore(limiteExclusivo)
                    || primera.atOffset(ZoneOffset.UTC).getYear() < 1
                    || ultima.atOffset(ZoneOffset.UTC).getYear() > 9999) {
                throw respuestaIncompleta();
            }
            return new Ventana(salida, llegada, primera, ultima);
        } catch (DateTimeException | ArithmeticException e) {
            throw respuestaIncompleta();
        }
    }

    private PronosticoClima convertir(OpenMeteoResponse respuesta, Ventana ventana) {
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
        if (cantidad != ChronoUnit.HOURS.between(ventana.primera(), ventana.ultima()) + 1) {
            throw respuestaIncompleta();
        }
        if (horario.precipitation().size() != cantidad
                || horario.windGusts10m().size() != cantidad
                || horario.visibility().size() != cantidad
                || horario.weatherCode().size() != cantidad) {
            throw respuestaIncompleta();
        }
        validarUnidades(respuesta.hourlyUnits());
        List<HoraClima> horas = new ArrayList<>(cantidad);
        Instant anterior = null;
        for (int i = 0; i < cantidad; i++) {
            Instant hora = instante(horario.time().get(i));
            if (anterior != null && !hora.isAfter(anterior)) {
                throw valoresInvalidos();
            }
            if (anterior != null && ChronoUnit.HOURS.between(anterior, hora) != 1) {
                throw respuestaIncompleta();
            }
            // Dentro del rango solicitado, la hora precedente se solapa con el
            // recorrido durante un tiempo positivo solo si termina después de la salida.
            boolean instantaneaAdyacente = hora.isBefore(ventana.salida()) || hora.isAfter(ventana.llegada());
            horas.add(new HoraClima(hora, valor(horario.precipitation().get(i)),
                    valor(horario.windGusts10m().get(i)), valor(horario.visibility().get(i)),
                    codigo(horario.weatherCode().get(i)), hora.isAfter(ventana.salida()), true, instantaneaAdyacente));
            anterior = hora;
        }
        if (!horas.getFirst().hora().equals(ventana.primera()) || !horas.getLast().hora().equals(ventana.ultima())) {
            throw respuestaIncompleta();
        }
        return new PronosticoClima(horas);
    }

    private void validarUnidades(Map<String, String> unidades) {
        if (unidades == null || UNIDADES.keySet().stream().anyMatch(clave -> unidades.get(clave) == null)) {
            throw respuestaIncompleta();
        }
        if (!unidades.entrySet().containsAll(UNIDADES.entrySet())) {
            throw valoresInvalidos();
        }
    }

    private Instant instante(JsonNode valor) {
        if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong()) {
            throw valoresInvalidos();
        }
        try {
            Instant hora = Instant.ofEpochSecond(valor.longValue());
            if (!hora.equals(hora.truncatedTo(ChronoUnit.HOURS))) {
                throw valoresInvalidos();
            }
            return hora;
        } catch (DateTimeException e) {
            throw valoresInvalidos();
        }
    }

    private double valor(JsonNode valor) {
        if (valor == null || !valor.isNumber()) {
            throw valoresInvalidos();
        }
        var decimal = valor.decimalValue();
        double magnitud = decimal.doubleValue();
        if (!Double.isFinite(magnitud) || decimal.signum() < 0) {
            throw valoresInvalidos();
        }
        return magnitud;
    }

    private int codigo(JsonNode valor) {
        if (valor == null || !valor.isNumber() || !valor.canConvertToInt()
                || !valor.canConvertToExactIntegral() || !CODIGOS_WMO_VALIDOS.contains(valor.intValue())) {
            throw valoresInvalidos();
        }
        return valor.intValue();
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

    private record Ventana(Instant salida, Instant llegada, Instant primera, Instant ultima) {}

    private record OpenMeteoResponse(Horario hourly, @JsonProperty("hourly_units") Map<String, String> hourlyUnits) {}

    private record Horario(
            List<JsonNode> time,
            List<JsonNode> precipitation,
            @JsonProperty("wind_gusts_10m") List<JsonNode> windGusts10m,
            List<JsonNode> visibility,
            @JsonProperty("weather_code") List<JsonNode> weatherCode) {}
}

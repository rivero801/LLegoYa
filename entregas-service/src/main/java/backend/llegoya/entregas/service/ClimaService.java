package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import backend.llegoya.entregas.geocoding.Coordenadas;
import backend.llegoya.entregas.meteo.ConsultorClima;
import backend.llegoya.entregas.meteo.EvaluacionClima;
import backend.llegoya.entregas.meteo.ReglasClima;
import java.time.Duration;
import org.springframework.stereotype.Service;

/**
 * Aplica RN02 durante la planificación. Un pronóstico adverso bloquea la operación con
 * {@code 422 CLIMA_ADVERSO}; una falla del proveedor se propaga como {@code 503}.
 */
@Service
public class ClimaService {
    private final ConsultorClima consultor;
    private final ReglasClima reglas;

    public ClimaService(ConsultorClima consultor, ReglasClima reglas) {
        this.consultor = consultor;
        this.reglas = reglas;
    }

    public EvaluacionClima evaluar(Coordenadas punto, Duration ventana) {
        return reglas.evaluar(consultor.consultar(punto, ventana));
    }

    public void verificarApto(Coordenadas punto, Duration ventana) {
        EvaluacionClima evaluacion = evaluar(punto, ventana);
        if (!evaluacion.apto()) {
            throw new UnprocessableEntityException(ErrorCodes.CLIMA_ADVERSO, evaluacion.mensaje());
        }
    }
}

package backend.llegoya.entregas.meteo;

import backend.llegoya.entregas.geocoding.Coordenadas;
import java.time.Duration;

/**
 * Puerto de consulta climática usado por la planificación. Desacopla T29 del proveedor
 * Open-Meteo concreto, del mismo modo que {@code Geocodificador} y {@code Ruteador}
 * desacoplan la geocodificación y el ruteo.
 */
public interface ConsultorClima {

    /**
     * Consulta el pronóstico horario para un punto y una ventana que comienza en el
     * instante de la consulta. Puede incluir muestras adyacentes a los extremos.
     *
     * @param punto   coordenadas WGS84 de la zona a evaluar
     * @param ventana duración prevista de la entrega
     * @return pronóstico horario ordenado cronológicamente
     */
    PronosticoClima consultar(Coordenadas punto, Duration ventana);
}

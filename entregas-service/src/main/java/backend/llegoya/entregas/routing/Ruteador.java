package backend.llegoya.entregas.routing;

import java.util.List;

/**
 * Puerto de ruteo usado por la planificación. Desacopla T29 del proveedor OSRM concreto,
 * del mismo modo que {@code Geocodificador} desacopla la geocodificación.
 */
public interface Ruteador {

    /**
     * Calcula el orden de visita de los destinos junto con la distancia y la duración totales.
     *
     * @param origen  punto de partida (depósito)
     * @param destinos paradas a visitar, en el orden de entrada
     * @return índices de {@code destinos} en orden de visita, distancia en metros y duración en segundos
     */
    RutaPlanificada calcularRuta(PuntoRuta origen, List<PuntoRuta> destinos);
}

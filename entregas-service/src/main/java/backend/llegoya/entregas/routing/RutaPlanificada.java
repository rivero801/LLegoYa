package backend.llegoya.entregas.routing;

import java.util.List;

/** Resultado de OSRM: índices de puntos de destino en orden de visita, distancia y duración. */
public record RutaPlanificada(List<Integer> ordenDestinos, double distanciaMetros, double duracionSegundos) {
}

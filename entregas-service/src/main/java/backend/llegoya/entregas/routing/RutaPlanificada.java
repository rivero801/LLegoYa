package backend.llegoya.entregas.routing;

import java.util.List;

/** El tramo i, cuando está disponible, termina en el destino i del orden de visita. */
public record RutaPlanificada(List<Integer> ordenDestinos, double distanciaMetros, double duracionSegundos,
                             List<Tramo> tramos) {
    public RutaPlanificada(List<Integer> ordenDestinos, double distanciaMetros, double duracionSegundos) {
        this(ordenDestinos, distanciaMetros, duracionSegundos, List.of());
    }

    public record Tramo(double distanciaMetros, double duracionSegundos) {}
}

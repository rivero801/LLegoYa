package backend.llegoya.entregas.routing;

/** Punto geográfico de una ruta, expresado en coordenadas WGS84. */
public record PuntoRuta(double latitud, double longitud) {
    public void validar() {
        if (!Double.isFinite(latitud) || !Double.isFinite(longitud)
                || latitud < -90 || latitud > 90 || longitud < -180 || longitud > 180) {
            throw new IllegalArgumentException("Las coordenadas de la ruta son inválidas.");
        }
    }

    String comoOsrm() {
        return "%s,%s".formatted(longitud, latitud);
    }
}

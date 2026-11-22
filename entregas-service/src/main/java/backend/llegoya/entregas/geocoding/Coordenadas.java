package backend.llegoya.entregas.geocoding;

public record Coordenadas(double latitud, double longitud) {

    public Coordenadas {
        if (!Double.isFinite(latitud) || !Double.isFinite(longitud)
                || latitud < -90 || latitud > 90 || longitud < -180 || longitud > 180) {
            throw new IllegalArgumentException("Las coordenadas no son válidas.");
        }
    }
}

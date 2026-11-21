package backend.llegoya.entregas.geocoding;

/** Coordenadas WGS84 requeridas por la planificación y el cliente OSRM. */
public record Coordenadas(double latitud, double longitud) {
}

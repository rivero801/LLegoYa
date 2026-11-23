package backend.llegoya.entregas.geocoding;

import backend.llegoya.commons.dto.DireccionDTO;

/**
 * Puerto de geocodificación usado por la planificación. Su implementación concreta se puede
 * reemplazar sin acoplar T29 a un proveedor externo.
 */
public interface Geocodificador {

    Coordenadas geocodificar(DireccionDTO direccion);
}

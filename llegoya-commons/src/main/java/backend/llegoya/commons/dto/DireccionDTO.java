package backend.llegoya.commons.dto;

public record DireccionDTO(
        Integer idDireccion,
        Integer altura,
        String calle,
        String piso,
        String departamento,
        String barrio,
        String ciudad,
        String provincia,
        String codigoPostal,
        Double latitud,
        Double longitud
) {
}

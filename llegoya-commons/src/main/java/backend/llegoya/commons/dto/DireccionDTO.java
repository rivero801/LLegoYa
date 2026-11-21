package backend.llegoya.commons.dto;

public record DireccionDTO(
        Integer idDireccion,
        String calle,
        Integer altura,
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

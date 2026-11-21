package backend.llegoya.commons.dto;

public record DepositoDTO(
        Integer idDeposito,
        String nombre,
        Boolean activo,
        DireccionDTO direccion
) {
}

package backend.llegoya.entregas.dto;

public record VehiculoDTO(
        String codMatricula,
        Integer depositoId,
        String estado,
        Double pesoMaximo,
        Double volumenMaximo
) {}

package backend.llegoya.entregas.dto;

public record EntregaAsociadaDTO(
        Integer idEntrega,
        String estado,
        String matricula,
        Integer depositoId,
        String depositoNombre
) {}

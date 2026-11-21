package backend.llegoya.commons.dto;

import java.util.List;

public record PlanificarEntregaRequestDTO(
        Integer idDeposito,
        String codMatricula,
        List<Integer> pedidosIds
) {
}

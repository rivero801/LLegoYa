package backend.llegoya.entregas.dto;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Vehiculo;
import java.math.BigDecimal;
import java.util.List;

/**
 * Resultado exitoso de las validaciones de elegibilidad y capacidad para la planificación (T28 / F03 / RN06 / RN07).
 * Contiene las entidades y pedidos validados listos para orquestar la ruta y paradas en T29.
 */
public record ResultadoValidacionPlanificacion(
        Deposito deposito,
        Vehiculo vehiculo,
        List<PedidoResumenDTO> pedidos,
        BigDecimal totalPeso,
        BigDecimal totalVolumen
) {
    public double totalPesoDouble() {
        return totalPeso != null ? totalPeso.doubleValue() : 0.0;
    }

    public double totalVolumenDouble() {
        return totalVolumen != null ? totalVolumen.doubleValue() : 0.0;
    }
}

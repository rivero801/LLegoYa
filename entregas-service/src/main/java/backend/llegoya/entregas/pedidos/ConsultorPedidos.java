package backend.llegoya.entregas.pedidos;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import java.util.List;

/**
 * Puerto para consultar pedidos en {@code pedidos-service}.
 * Desacopla la lógica de validación y planificación de la comunicación HTTP remota.
 */
public interface ConsultorPedidos {

    /**
     * Consulta un lote de pedidos por sus identificadores.
     *
     * @param pedidosIds lista de identificadores de pedido a consultar
     * @return lista de pedidos con sus datos comerciales y de destino
     */
    List<PedidoResumenDTO> consultarPorLote(List<Integer> pedidosIds);
}

package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HistoricoEstadoPedidoRepository extends JpaRepository<HistoricoEstadoPedido, Integer> {

    List<HistoricoEstadoPedido> findByPedido_NroPedidoOrderByFechaInicioDescIdHistoricoEstadoDesc(Integer nroPedido);

    List<HistoricoEstadoPedido> findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(Integer nroPedido);

    Optional<HistoricoEstadoPedido> findFirstByPedido_NroPedidoAndFechaFinIsNull(Integer nroPedido);
}

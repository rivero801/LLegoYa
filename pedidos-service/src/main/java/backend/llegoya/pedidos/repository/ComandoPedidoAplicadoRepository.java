package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ComandoPedidoAplicadoRepository extends JpaRepository<ComandoPedidoAplicado, Integer> {

    Optional<ComandoPedidoAplicado> findByCodParadaAndTipo(Integer codParada, String tipo);

    boolean existsByCodParadaAndTipo(Integer codParada, String tipo);
}

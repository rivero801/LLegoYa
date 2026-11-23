package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Pedido;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

import java.util.List;
import java.util.Optional;

public interface PedidoRepository extends JpaRepository<Pedido, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Pedido> findWithLockByNroPedido(Integer nroPedido);

    @Query("""
            SELECT h.estado.nombre FROM HistoricoEstadoPedido h
            WHERE h.pedido.nroPedido = :nroPedido AND h.fechaFin IS NULL
            """)
    Optional<String> findEstadoActualByNroPedido(@Param("nroPedido") Integer nroPedido);

    Optional<Pedido> findByTokenSeguimiento(String tokenSeguimiento);

    List<Pedido> findByIdDeposito(Integer idDeposito);

    @Query("""
            SELECT DISTINCT p FROM Pedido p
            JOIN p.historicos h
            WHERE h.fechaFin IS NULL
              AND UPPER(h.estado.nombre) = UPPER(:nombreEstado)
            """)
    List<Pedido> findByEstadoActual(@Param("nombreEstado") String nombreEstado);

    @Query("""
            SELECT DISTINCT p FROM Pedido p
            JOIN p.historicos h
            WHERE h.fechaFin IS NULL
              AND UPPER(h.estado.nombre) = UPPER(:nombreEstado)
              AND p.idDeposito = :idDeposito
            """)
    List<Pedido> findByEstadoActualAndIdDeposito(
            @Param("nombreEstado") String nombreEstado,
            @Param("idDeposito") Integer idDeposito);
}

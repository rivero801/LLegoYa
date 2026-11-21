package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Pedido;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PedidoRepository extends JpaRepository<Pedido, Integer> {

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

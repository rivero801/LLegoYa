package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Parada;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ParadaRepository extends JpaRepository<Parada, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Parada p JOIN FETCH p.estado WHERE p.codParada = :codParada")
    java.util.Optional<Parada> findByIdForUpdate(@Param("codParada") Integer codParada);

    @Query("""
        SELECT p FROM Parada p
        WHERE (:idEntrega IS NULL OR p.entrega.idEntrega = :idEntrega)
          AND (:nombreEstado IS NULL OR UPPER(p.estado.nombre) = UPPER(:nombreEstado))
          AND (:nroPedido IS NULL OR p.nroPedido = :nroPedido)
        ORDER BY p.entrega.idEntrega ASC, p.orden ASC
    """)
    List<Parada> findByFiltros(@Param("idEntrega") Integer idEntrega,
                               @Param("nombreEstado") String nombreEstado,
                               @Param("nroPedido") Integer nroPedido);

    /**
     * Consulta de paradas pertenecientes a una entrega ordenadas por orden ascendente.
     */
    List<Parada> findByEntrega_IdEntregaOrderByOrdenAsc(Integer idEntrega);

    /**
     * Consulta histórica de paradas asociadas a un pedido determinado.
     */
    List<Parada> findByNroPedido(Integer nroPedido);

    /**
     * Consulta para verificar si un nroPedido ya está asociado a una parada perteneciente
     * a una entrega activa (con estado vigente 'PLANIFICADO' o 'EN_CURSO') para evitar
     * doble asignación simultánea (RN07).
     */
    @Query("""
        SELECT COUNT(p) > 0 FROM Parada p
        JOIN p.entrega e
        JOIN e.historicos h
        WHERE p.nroPedido = :nroPedido
          AND h.fechaFin IS NULL
          AND UPPER(h.estado.nombre) IN ('PLANIFICADO', 'EN_CURSO')
    """)
    boolean existsByNroPedidoInEntregaActiva(@Param("nroPedido") Integer nroPedido);

    /**
     * Retorna los nroPedido de la colección dada que ya se encuentran asociados a una parada
     * en una entrega activa (con estado vigente 'PLANIFICADO' o 'EN_CURSO') para prevenir
     * doble asignación simultánea (RN07).
     */
    @Query("""
        SELECT DISTINCT p.nroPedido FROM Parada p
        JOIN p.entrega e
        JOIN e.historicos h
        WHERE p.nroPedido IN :pedidosIds
          AND h.fechaFin IS NULL
          AND UPPER(h.estado.nombre) IN ('PLANIFICADO', 'EN_CURSO')
    """)
    List<Integer> findPedidosConEntregaActiva(@Param("pedidosIds") Collection<Integer> pedidosIds);

    /**
     * Retorna las paradas activas asociadas a un pedido (si existieran en entregas PLANIFICADO o EN_CURSO).
     */
    @Query("""
        SELECT p FROM Parada p
        JOIN p.entrega e
        JOIN e.historicos h
        WHERE p.nroPedido = :nroPedido
          AND h.fechaFin IS NULL
          AND UPPER(h.estado.nombre) IN ('PLANIFICADO', 'EN_CURSO')
    """)
    List<Parada> findParadasActivasByNroPedido(@Param("nroPedido") Integer nroPedido);

    /**
     * Cantidad de paradas de una entrega con un estado específico
     * (útil para RN05: verificar 0 paradas en 'PENDIENTE' para cerrar entrega).
     */
    @Query("""
        SELECT COUNT(p) FROM Parada p
        WHERE p.entrega.idEntrega = :idEntrega
          AND UPPER(p.estado.nombre) = UPPER(:nombreEstado)
    """)
    long countByEntregaIdAndEstadoNombre(
            @Param("idEntrega") Integer idEntrega,
            @Param("nombreEstado") String nombreEstado
    );
}

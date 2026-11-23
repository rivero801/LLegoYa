package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Entrega;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EntregaRepository extends JpaRepository<Entrega, Integer> {

    @Query("""
        SELECT DISTINCT e FROM Entrega e
        LEFT JOIN e.historicos h ON h.fechaFin IS NULL
        WHERE (:nombreEstado IS NULL OR UPPER(h.estado.nombre) = UPPER(:nombreEstado))
          AND (:idDeposito IS NULL OR e.vehiculo.deposito.idDeposito = :idDeposito)
          AND (:matricula IS NULL OR UPPER(e.vehiculo.codMatricula) = UPPER(:matricula))
        ORDER BY e.idEntrega ASC
    """)
    List<Entrega> findByFiltros(@Param("nombreEstado") String nombreEstado,
                                @Param("idDeposito") Integer idDeposito,
                                @Param("matricula") String matricula);

    /**
     * Consulta entregas filtradas por su estado vigente actual
     * (registro en historico_estado_entregas con fecha_fin IS NULL).
     */
    @Query("""
        SELECT DISTINCT e FROM Entrega e
        JOIN e.historicos h
        WHERE h.fechaFin IS NULL
          AND UPPER(h.estado.nombre) = UPPER(:nombreEstado)
    """)
    List<Entrega> findByEstadoActual(@Param("nombreEstado") String nombreEstado);

    /**
     * Consulta entregas filtradas por un conjunto de estados vigentes actuales
     * (por ejemplo: 'PLANIFICADO', 'EN_CURSO').
     */
    @Query("""
        SELECT DISTINCT e FROM Entrega e
        JOIN e.historicos h
        WHERE h.fechaFin IS NULL
          AND h.estado.nombre IN :nombresEstado
    """)
    List<Entrega> findByEstadoActualIn(@Param("nombresEstado") Collection<String> nombresEstado);

    /**
     * Obtiene una entrega con sus paradas cargadas y ordenadas por orden ascendente.
     */
    @Query("""
        SELECT DISTINCT e FROM Entrega e
        LEFT JOIN FETCH e.paradas p
        WHERE e.idEntrega = :idEntrega
        ORDER BY p.orden ASC
    """)
    Optional<Entrega> findByIdWithParadasOrdenadas(@Param("idEntrega") Integer idEntrega);

    /**
     * Consulta entregas asignadas a un vehículo por su matrícula.
     */
    List<Entrega> findByVehiculo_CodMatricula(String codMatricula);

    /**
     * Verifica si un vehículo ya se encuentra asignado a una entrega activa
     * (con estado vigente 'PLANIFICADO' o 'EN_CURSO') para prevenir doble asignación simultánea (RN06).
     */
    @Query("""
        SELECT COUNT(e) > 0 FROM Entrega e
        JOIN e.historicos h
        WHERE UPPER(e.vehiculo.codMatricula) = UPPER(:matricula)
          AND h.fechaFin IS NULL
          AND UPPER(h.estado.nombre) IN ('PLANIFICADO', 'EN_CURSO')
    """)
    boolean existsByVehiculoInEntregaActiva(@Param("matricula") String matricula);
}


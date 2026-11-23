package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HistoricoEstadoEntregaRepository extends JpaRepository<HistoricoEstadoEntrega, Integer> {

    /**
     * Obtiene el registro de estado vigente (fechaFin IS NULL) de una entrega.
     */
    Optional<HistoricoEstadoEntrega> findByEntrega_IdEntregaAndFechaFinIsNull(Integer idEntrega);

    /**
     * Obtiene la cronología completa de cambios de estado de una entrega ordenada por fecha de inicio.
     */
    List<HistoricoEstadoEntrega> findByEntrega_IdEntregaOrderByFechaInicioAsc(Integer idEntrega);
}


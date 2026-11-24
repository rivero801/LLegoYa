package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.IntentoFallidoPendiente;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Collection;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IntentoFallidoPendienteRepository extends JpaRepository<IntentoFallidoPendiente, Long> {
    Optional<IntentoFallidoPendiente> findByClaveIdempotencia(String claveIdempotencia);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from IntentoFallidoPendiente o where o.id = :id")
    Optional<IntentoFallidoPendiente> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select o from IntentoFallidoPendiente o
            where (o.estado in :estadosPendientes
                   and o.proximoIntentoEn <= :ahora)
               or (o.estado in :estadosProcesando
                   and o.leaseHasta <= :ahora)
            order by o.fechaCreacion asc
            """)
    List<IntentoFallidoPendiente> findRecuperablesForUpdate(
            @Param("ahora") Instant ahora,
            @Param("estadosPendientes") Collection<IntentoFallidoPendiente.EstadoOperacion> estadosPendientes,
            @Param("estadosProcesando") Collection<IntentoFallidoPendiente.EstadoOperacion> estadosProcesando,
            Pageable pageable);
}

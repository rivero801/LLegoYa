package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.ComandoPendiente;
import backend.llegoya.entregas.entity.ComandoPendiente.Fase;
import backend.llegoya.entregas.pedidos.TipoComandoPedido;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ComandoPendienteRepository extends JpaRepository<ComandoPendiente, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ComandoPendiente c where c.clave = :clave")
    Optional<ComandoPendiente> buscarConBloqueo(String clave);

    boolean existsByIdEntregaAndTipoAndFaseNot(int idEntrega, TipoComandoPedido tipo, Fase fase);

    boolean existsByCodParadaAndTipo(int codParada, TipoComandoPedido tipo);

    @Query("""
            select c.clave from ComandoPendiente c
            where c.fase in :fases and c.disponibleDesde <= :ahora
            order by c.disponibleDesde, c.clave
            """)
    List<String> buscarListos(Collection<Fase> fases, Instant ahora, Pageable pagina);
}

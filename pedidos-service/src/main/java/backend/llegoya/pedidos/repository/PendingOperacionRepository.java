package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.PendingOperacion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PendingOperacionRepository extends JpaRepository<PendingOperacion, Long> {

    Optional<PendingOperacion> findByTipoOperacionAndPayloadAndEstado(String tipoOperacion, String payload, String estado);

    List<PendingOperacion> findByEstado(String estado);
}

package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Estado;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EstadoRepository extends JpaRepository<Estado, Integer> {

    Optional<Estado> findByNombreAndAmbito(String nombre, String ambito);
}

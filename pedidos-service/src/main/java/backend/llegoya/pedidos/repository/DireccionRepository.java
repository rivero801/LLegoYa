package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Direccion;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DireccionRepository extends JpaRepository<Direccion, Integer> {
}

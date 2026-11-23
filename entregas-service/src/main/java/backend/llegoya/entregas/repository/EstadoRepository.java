package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Estado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EstadoRepository extends JpaRepository<Estado, Integer> {

    Optional<Estado> findByNombreAndAmbito(String nombre, String ambito);

    Optional<Estado> findByNombreIgnoreCaseAndAmbitoIgnoreCase(String nombre, String ambito);

    List<Estado> findByAmbito(String ambito);

    List<Estado> findByAmbitoIgnoreCase(String ambito);
}


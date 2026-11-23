package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Deposito;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DepositoRepository extends JpaRepository<Deposito, Integer> {

    @Override
    @EntityGraph(attributePaths = "direccion")
    Optional<Deposito> findById(Integer idDeposito);

    /**
     * Consulta todos los depósitos que se encuentran activos.
     */
    List<Deposito> findByActivoTrue();

    List<Deposito> findAllByOrderByIdDepositoAsc();

    /**
     * Consulta un depósito por su ID validando que se encuentre activo.
     */
    Optional<Deposito> findByIdDepositoAndActivoTrue(Integer idDeposito);

    /**
     * Verifica la existencia de un depósito activo.
     */
    boolean existsByIdDepositoAndActivoTrue(Integer idDeposito);
}


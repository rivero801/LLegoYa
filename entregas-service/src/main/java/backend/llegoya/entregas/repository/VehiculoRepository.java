package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Vehiculo;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VehiculoRepository extends JpaRepository<Vehiculo, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Vehiculo> findWithLockByCodMatricula(String codMatricula);

    boolean existsByDeposito_IdDeposito(Integer idDeposito);

    boolean existsByCodMatriculaIgnoreCase(String codMatricula);

    boolean existsByCodMatriculaIgnoreCaseAndCodMatriculaNot(String codMatricula, String distinta);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Vehiculo v WHERE UPPER(v.codMatricula) = UPPER(:matricula)")
    Optional<Vehiculo> findByCodMatriculaForUpdate(@Param("matricula") String matricula);

    List<Vehiculo> findByEstado_Nombre(String nombreEstado);

    List<Vehiculo> findByDeposito_IdDeposito(Integer idDeposito);

    List<Vehiculo> findByEstado_NombreAndDeposito_IdDeposito(String nombreEstado, Integer idDeposito);

    @Query("select v from Vehiculo v where (:nombreEstado is null or v.estado.nombre = :nombreEstado) "
            + "and (:idDeposito is null or v.deposito.idDeposito = :idDeposito)")
    List<Vehiculo> findByEstadoAndDepositoOpcionales(@Param("nombreEstado") String nombreEstado,
                                                     @Param("idDeposito") Integer idDeposito);
}

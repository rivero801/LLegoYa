package backend.llegoya.entregas.repository;

import backend.llegoya.entregas.entity.Vehiculo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface VehiculoRepository extends JpaRepository<Vehiculo, String> {

    /**
     * Consulta vehículos filtrados por el nombre de su estado actual.
     */
    List<Vehiculo> findByEstado_Nombre(String nombreEstado);

    /**
     * Consulta vehículos asignados a un depósito específico.
     */
    List<Vehiculo> findByDeposito_IdDeposito(Integer idDeposito);

    /**
     * Consulta vehículos filtrados simultáneamente por estado y depósito.
     */
    List<Vehiculo> findByEstado_NombreAndDeposito_IdDeposito(String nombreEstado, Integer idDeposito);

    /**
     * Consulta vehículos cuyo estado se encuentre dentro de una colección de estados.
     */
    List<Vehiculo> findByEstado_NombreIn(Collection<String> nombresEstado);

    /**
     * Consulta vehículos por colección de estados y depósito.
     */
    List<Vehiculo> findByEstado_NombreInAndDeposito_IdDeposito(Collection<String> nombresEstado, Integer idDeposito);

    /**
     * Consulta flexible de vehículos con filtros opcionales de estado y depósito.
     */
    @Query("""
        SELECT v FROM Vehiculo v
        WHERE (:nombreEstado IS NULL OR UPPER(v.estado.nombre) = UPPER(:nombreEstado))
          AND (:idDeposito IS NULL OR v.deposito.idDeposito = :idDeposito)
    """)
    List<Vehiculo> findByEstadoAndDepositoOpcionales(
            @Param("nombreEstado") String nombreEstado,
            @Param("idDeposito") Integer idDeposito
    );
}


package backend.llegoya.entregas.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class ReservaActivaRepository {
    private final JdbcTemplate jdbc;

    public ReservaActivaRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean reservarVehiculo(String matricula, Integer idEntrega) {
        try {
            return jdbc.update("INSERT INTO reserva_vehiculo_activa (cod_matricula, id_entrega) VALUES (?, ?)",
                    matricula, idEntrega) == 1;
        } catch (DuplicateKeyException conflicto) {
            return false;
        }
    }

    public boolean reservarPedido(Integer nroPedido, Integer idEntrega) {
        try {
            return jdbc.update("INSERT INTO reserva_pedido_activa (nro_pedido, id_entrega) VALUES (?, ?)",
                    nroPedido, idEntrega) == 1;
        } catch (DuplicateKeyException conflicto) {
            return false;
        }
    }

    public void liberarPorEntrega(Integer idEntrega) {
        jdbc.update("DELETE FROM reserva_pedido_activa WHERE id_entrega = ?", idEntrega);
        jdbc.update("DELETE FROM reserva_vehiculo_activa WHERE id_entrega = ?", idEntrega);
    }
}

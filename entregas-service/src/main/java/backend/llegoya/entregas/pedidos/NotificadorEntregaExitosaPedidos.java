package backend.llegoya.entregas.pedidos;

import java.time.Instant;

public interface NotificadorEntregaExitosaPedidos {
    void confirmarEntrega(Integer nroPedido, Integer idEntrega, Integer codParada, Instant fechaEntrega);
}

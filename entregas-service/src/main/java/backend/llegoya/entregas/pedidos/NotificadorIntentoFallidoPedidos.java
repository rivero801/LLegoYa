package backend.llegoya.entregas.pedidos;

import java.time.Instant;

public interface NotificadorIntentoFallidoPedidos {
    void registrarIntentoFallido(Integer nroPedido, Integer idEntrega, Integer codParada,
                                 String motivo, Instant fechaIntento, String claveIdempotencia);
}

package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.api.CrearPedidoRequest;
import backend.llegoya.pedidos.api.DireccionPedidoRequest;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PedidoWriterTest {
    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final DireccionRepository direcciones = mock(DireccionRepository.class);
    private final EstadoRepository estados = mock(EstadoRepository.class);
    private final ComandoPedidoAplicadoRepository comandos = mock(ComandoPedidoAplicadoRepository.class);
    private final PedidoWriter writer = new PedidoWriter(pedidos, direcciones, estados, comandos);

    @Test
    void creaPedidoPendienteConTokenUrlSafeDe256Bits() {
        Estado pendiente = new Estado("PENDIENTE", "PEDIDO");
        when(estados.findByNombreAndAmbito("PENDIENTE", "PEDIDO")).thenReturn(Optional.of(pendiente));
        when(direcciones.save(any(Direccion.class))).thenAnswer(call -> call.getArgument(0));
        when(pedidos.save(any(Pedido.class))).thenAnswer(call -> {
            Pedido pedido = call.getArgument(0);
            pedido.setNroPedido(42);
            return pedido;
        });

        var creado = writer.crear(request());

        String token = creado.tokenSeguimiento();
        assertThat(token).hasSize(43).matches("[A-Za-z0-9_-]{43}");
        assertThat(Base64.getUrlDecoder().decode(token)).hasSize(32);
        assertThat(creado.pedido().nroPedido()).isEqualTo(42);
        assertThat(creado.pedido().estado()).isEqualTo("PENDIENTE");
        assertThat(creado.pedido().cantIntentosFallidos()).isZero();
    }

    private CrearPedidoRequest request() {
        return new CrearPedidoRequest(4, "Ana Sosa", 2.5, 0.04, 12000.0, true,
                new DireccionPedidoRequest("Av. Colón", 1250, null, null, "Alberdi",
                        "Córdoba", "Córdoba", "X5000", -31.4125, -64.1982));
    }
}

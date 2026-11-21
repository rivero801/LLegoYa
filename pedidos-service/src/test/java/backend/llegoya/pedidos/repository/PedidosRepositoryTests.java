package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "PEDIDOS_APP_PASSWORD=${PEDIDOS_APP_PASSWORD:pedidos_app}",
        "PEDIDOS_MIGRATOR_PASSWORD=${PEDIDOS_MIGRATOR_PASSWORD:pedidos_migrator}"
})
@Transactional
@EnabledIf("isPostgresRunning")
class PedidosRepositoryTests {

    @Autowired
    private PedidoRepository pedidoRepository;

    @Autowired
    private DireccionRepository direccionRepository;

    @Autowired
    private EstadoRepository estadoRepository;

    @Autowired
    private HistoricoEstadoPedidoRepository historicoRepository;

    private Estado pendiente;
    private Estado enRuta;

    static boolean isPostgresRunning() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", 5432), 500);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    @BeforeEach
    void loadSeededStates() {
        pendiente = estadoRepository.findByNombreAndAmbito("PENDIENTE", "PEDIDO").orElseThrow();
        enRuta = estadoRepository.findByNombreAndAmbito("EN_RUTA", "PEDIDO").orElseThrow();
    }

    @Test
    void persistsPedidoAddressAndLogicalDepositReference() {
        Direccion direccion = direccionRepository.save(new Direccion(
                "Av. Colón", 1250, null, null, "Alberdi", "Córdoba", "Córdoba",
                "X5000", -31.4125, -64.1982));

        // El depósito pertenece a Entregas y se conserva como referencia lógica,
        // sin requerir una tabla ni una FK externa en el esquema pedidos.
        Pedido pedido = new Pedido(98765, direccion, "Ana Sosa", 2.5, 0.04,
                12000.0, true, "token-seguimiento-prueba", Instant.now());
        pedido.addHistorico(new HistoricoEstadoPedido(pendiente, Instant.now(), null));

        Pedido guardado = pedidoRepository.saveAndFlush(pedido);

        assertThat(guardado.getNroPedido()).isNotNull();
        assertThat(guardado.getIdDeposito()).isEqualTo(98765);
        assertThat(guardado.getDireccion().getLatitud()).isEqualTo(-31.4125);
        assertThat(guardado.getDireccion().getLongitud()).isEqualTo(-64.1982);
        assertThat(guardado.getCantIntentosFallidos()).isZero();
        assertThat(pedidoRepository.findByTokenSeguimiento("token-seguimiento-prueba"))
                .contains(guardado);
        assertThat(pedidoRepository.findByEstadoActualAndIdDeposito("PENDIENTE", 98765))
                .extracting(Pedido::getNroPedido)
                .contains(guardado.getNroPedido());
    }

    @Test
    void storesStateHistoryAndFindsTheCurrentState() {
        Direccion direccion = direccionRepository.save(new Direccion(
                "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba",
                "X5000", -31.4201, -64.1888));
        Pedido pedido = new Pedido(4, direccion, "Carla Núñez", 1.0, 0.02,
                8000.0, false, "token-historial-prueba", Instant.now());

        HistoricoEstadoPedido inicial = new HistoricoEstadoPedido(
                pendiente, Instant.now().minusSeconds(300), Instant.now().minusSeconds(60));
        pedido.addHistorico(inicial);
        pedido.addHistorico(new HistoricoEstadoPedido(enRuta, Instant.now(), null));
        Pedido guardado = pedidoRepository.saveAndFlush(pedido);

        assertThat(guardado.getEstadoActual().getNombre()).isEqualTo("EN_RUTA");
        assertThat(historicoRepository.findByPedido_NroPedidoOrderByFechaInicioDesc(guardado.getNroPedido()))
                .hasSize(2)
                .extracting(h -> h.getEstado().getNombre())
                .containsExactly("EN_RUTA", "PENDIENTE");
        assertThat(historicoRepository.findFirstByPedido_NroPedidoAndFechaFinIsNull(guardado.getNroPedido()))
                .isPresent()
                .get()
                .extracting(h -> h.getEstado().getNombre())
                .isEqualTo("EN_RUTA");
    }
}

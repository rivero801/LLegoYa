package backend.llegoya.pedidos.repository;

import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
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
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest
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

    @Autowired
    private ComandoPedidoAplicadoRepository comandoRepository;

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
        Instant creado = Instant.parse("2026-11-20T12:00:00Z");
        Pedido pedido = new Pedido(98765, direccion, "Ana Sosa", 2.5, 0.04,
                12000.0, true, "token-seguimiento-prueba", creado);
        pedido.addHistorico(new HistoricoEstadoPedido(pendiente, creado, null));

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
        Instant transicion = Instant.parse("2026-11-20T14:00:00Z");
        Direccion direccion = direccionRepository.save(new Direccion(
                "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba",
                "X5000", -31.4201, -64.1888));
        Pedido pedido = new Pedido(4, direccion, "Carla Núñez", 1.0, 0.02,
                8000.0, false, "token-historial-prueba", transicion);

        HistoricoEstadoPedido inicial = new HistoricoEstadoPedido(pendiente, transicion, transicion);
        HistoricoEstadoPedido vigente = new HistoricoEstadoPedido(enRuta, transicion, null);
        pedido.addHistorico(inicial);
        pedido.addHistorico(vigente);
        Pedido guardado = pedidoRepository.saveAndFlush(pedido);

        Integer idInicial = inicial.getIdHistoricoEstado();
        Integer idVigente = vigente.getIdHistoricoEstado();
        assertThat(idInicial).isNotNull();
        assertThat(idVigente).isNotNull().isGreaterThan(idInicial);
        assertThat(guardado.getEstadoActual().getNombre()).isEqualTo("EN_RUTA");
        assertThat(historicoRepository.findByPedido_NroPedidoOrderByFechaInicioDescIdHistoricoEstadoDesc(guardado.getNroPedido()))
                .hasSize(2)
                .extracting(HistoricoEstadoPedido::getIdHistoricoEstado, h -> h.getEstado().getNombre())
                .containsExactly(tuple(idVigente, "EN_RUTA"), tuple(idInicial, "PENDIENTE"));
        assertThat(historicoRepository.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(guardado.getNroPedido()))
                .extracting(HistoricoEstadoPedido::getIdHistoricoEstado, h -> h.getEstado().getNombre())
                .containsExactly(tuple(idInicial, "PENDIENTE"), tuple(idVigente, "EN_RUTA"));
        assertThat(historicoRepository.findFirstByPedido_NroPedidoAndFechaFinIsNull(guardado.getNroPedido()))
                .isPresent()
                .get()
                .satisfies(h -> {
                    assertThat(h.getIdHistoricoEstado()).isEqualTo(idVigente);
                    assertThat(h.getEstado().getNombre()).isEqualTo("EN_RUTA");
                });
    }

    @Test
    void ordersHistoryByStartDateBeforeUsingTheId() {
        Instant inicio = Instant.parse("2026-11-20T12:00:00Z");
        Instant transicion = Instant.parse("2026-11-20T14:00:00Z");
        Direccion direccion = direccionRepository.save(new Direccion(
                "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba",
                "X5000", -31.4201, -64.1888));
        Pedido pedido = new Pedido(4, direccion, "Carla Núñez", 1.0, 0.02,
                8000.0, false, "token-historial-fechas-distintas", inicio);
        HistoricoEstadoPedido reciente = new HistoricoEstadoPedido(enRuta, transicion, null);
        HistoricoEstadoPedido anterior = new HistoricoEstadoPedido(pendiente, inicio, transicion);

        // Persistir el evento más reciente primero invierte el orden de los IDs respecto de las fechas.
        pedido.addHistorico(reciente);
        pedido.addHistorico(anterior);
        Pedido guardado = pedidoRepository.saveAndFlush(pedido);

        Integer idReciente = reciente.getIdHistoricoEstado();
        Integer idAnterior = anterior.getIdHistoricoEstado();
        assertThat(idReciente).isNotNull();
        assertThat(idAnterior).isNotNull().isGreaterThan(idReciente);
        assertThat(historicoRepository.findByPedido_NroPedidoOrderByFechaInicioDescIdHistoricoEstadoDesc(guardado.getNroPedido()))
                .extracting(HistoricoEstadoPedido::getIdHistoricoEstado, HistoricoEstadoPedido::getFechaInicio)
                .containsExactly(tuple(idReciente, transicion), tuple(idAnterior, inicio));
        assertThat(historicoRepository.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(guardado.getNroPedido()))
                .extracting(HistoricoEstadoPedido::getIdHistoricoEstado, HistoricoEstadoPedido::getFechaInicio)
                .containsExactly(tuple(idAnterior, inicio), tuple(idReciente, transicion));
    }

    @Test
    void storesDifferentCommandTypesForTheSameStop() {
        Instant inicioRuta = Instant.parse("2026-11-20T14:00:00Z");
        Instant fechaEntrega = inicioRuta.plusSeconds(60);
        Direccion direccion = direccionRepository.save(new Direccion(
                "Calle Comandos", 77, null, null, null, "Centro", "Cordoba", "5000", -31.4, -64.2));
        Pedido pedido = new Pedido(4, direccion, "Ana Sosa", 1.0, 0.02,
                8000.0, false, "token-comandos-t19", inicioRuta.minusSeconds(300));
        pedido.addHistorico(new HistoricoEstadoPedido(enRuta, inicioRuta, null));
        Pedido guardado = pedidoRepository.saveAndFlush(pedido);

        comandoRepository.saveAndFlush(new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_INICIO_RUTA,
                990001, guardado, 880001, "parada-990001-inicio-ruta", null, "EN_RUTA", inicioRuta));
        comandoRepository.saveAndFlush(new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_ENTREGA,
                990001, guardado, 880001, "parada-990001-entrega", fechaEntrega, "ENTREGADO", fechaEntrega));

        assertThat(comandoRepository.findByCodParadaAndTipo(990001, ComandoPedidoAplicado.TIPO_INICIO_RUTA))
                .isPresent();
        assertThat(comandoRepository.findByCodParadaAndTipo(990001, ComandoPedidoAplicado.TIPO_ENTREGA))
                .get()
                .extracting(ComandoPedidoAplicado::getFechaEntrega)
                .isEqualTo(fechaEntrega);
    }
}

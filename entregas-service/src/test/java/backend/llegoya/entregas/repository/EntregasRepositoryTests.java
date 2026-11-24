package backend.llegoya.entregas.repository;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.service.VehiculoService;
import jakarta.persistence.EntityManager;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Transactional
class EntregasRepositoryTests {

    @Autowired
    private DireccionRepository direccionRepository;

    @Autowired
    private EstadoRepository estadoRepository;

    @Autowired
    private DepositoRepository depositoRepository;

    @Autowired
    private VehiculoRepository vehiculoRepository;

    @Autowired
    private EntregaRepository entregaRepository;

    @Autowired
    private ParadaRepository paradaRepository;

    @Autowired
    private HistoricoEstadoEntregaRepository historicoEstadoEntregaRepository;

    @Autowired
    private VehiculoService vehiculoService;

    @Autowired
    private EntityManager entityManager;

    private Estado estadoVehiculoDisponible;
    private Estado estadoVehiculoEnViaje;
    private Estado estadoEntregaPlanificado;
    private Estado estadoEntregaEnCurso;
    private Estado estadoEntregaFinalizado;
    private Estado estadoParadaPendiente;
    private Estado estadoParadaEntregada;
    private Estado estadoParadaFallida;

    private Deposito depositoCentral;
    private Deposito depositoInactivo;
    private Direccion direccionDeposito;
    private Integer idDireccionDestino;

    @BeforeEach
    void setUp() {
        // Inicializar o recuperar estados de prueba
        estadoVehiculoDisponible = estadoRepository.findByNombreAndAmbito(EstadoVehiculo.DISPONIBLE.name(), "VEHICULO")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoVehiculo.DISPONIBLE.name(), "VEHICULO")));
        estadoVehiculoEnViaje = estadoRepository.findByNombreAndAmbito(EstadoVehiculo.EN_VIAJE.name(), "VEHICULO")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoVehiculo.EN_VIAJE.name(), "VEHICULO")));

        estadoEntregaPlanificado = estadoRepository.findByNombreAndAmbito(EstadoEntrega.PLANIFICADO.name(), "ENTREGA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoEntrega.PLANIFICADO.name(), "ENTREGA")));
        estadoEntregaEnCurso = estadoRepository.findByNombreAndAmbito(EstadoEntrega.EN_CURSO.name(), "ENTREGA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoEntrega.EN_CURSO.name(), "ENTREGA")));
        estadoEntregaFinalizado = estadoRepository.findByNombreAndAmbito(EstadoEntrega.FINALIZADO.name(), "ENTREGA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoEntrega.FINALIZADO.name(), "ENTREGA")));

        estadoParadaPendiente = estadoRepository.findByNombreAndAmbito(EstadoParada.PENDIENTE.name(), "PARADA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoParada.PENDIENTE.name(), "PARADA")));
        estadoParadaEntregada = estadoRepository.findByNombreAndAmbito(EstadoParada.ENTREGADA.name(), "PARADA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoParada.ENTREGADA.name(), "PARADA")));
        estadoParadaFallida = estadoRepository.findByNombreAndAmbito(EstadoParada.FALLIDA.name(), "PARADA")
                .orElseGet(() -> estadoRepository.save(new Estado(null, EstadoParada.FALLIDA.name(), "PARADA")));

        // Inicializar direcciones y depósitos
        direccionDeposito = direccionRepository.save(new Direccion(
                "Av. Colón", 1250, null, null, "Alberdi", "Córdoba", "Córdoba", "X5000", -31.4125, -64.1982
        ));

        Direccion direccionDestino = direccionRepository.save(new Direccion(
                "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba", "X5000", -31.4201, -64.1888
        ));
        idDireccionDestino = direccionDestino.getIdDireccion();

        depositoCentral = depositoRepository.save(new Deposito("Depósito Central Córdoba", true, direccionDeposito));
        depositoInactivo = depositoRepository.save(new Deposito("Depósito Secundario", false, direccionDeposito));
    }

    @Test
    @DisplayName("Consulta de depósitos activos (activo = true)")
    void testConsultarDepositosActivos() {
        List<Deposito> activos = depositoRepository.findByActivoTrue();
        assertFalse(activos.isEmpty());
        assertTrue(activos.stream().anyMatch(d -> d.getNombre().equals("Depósito Central Córdoba") && d.getActivo()));

        assertTrue(depositoRepository.existsByIdDepositoAndActivoTrue(depositoCentral.getIdDeposito()));
        assertFalse(depositoRepository.existsByIdDepositoAndActivoTrue(depositoInactivo.getIdDeposito()));
    }

    @Test
    @DisplayName("Vehículos filtrados por estado y/o depósito")
    void testVehiculosFiltradosPorEstadoYDeposito() {
        Vehiculo v1 = vehiculoRepository.save(new Vehiculo("AA111BB", depositoCentral, estadoVehiculoDisponible, 1500.0, 10.0));
        Vehiculo v2 = vehiculoRepository.save(new Vehiculo("AA222BB", depositoCentral, estadoVehiculoEnViaje, 2000.0, 15.0));

        List<Vehiculo> disponibles = vehiculoRepository.findByEstado_Nombre("DISPONIBLE");
        assertFalse(disponibles.isEmpty());
        assertTrue(disponibles.stream().anyMatch(v -> v.getCodMatricula().equals("AA111BB")));

        List<Vehiculo> enCentral = vehiculoRepository.findByDeposito_IdDeposito(depositoCentral.getIdDeposito());
        assertTrue(enCentral.size() >= 2);

        List<Vehiculo> disponiblesEnCentral = vehiculoRepository.findByEstado_NombreAndDeposito_IdDeposito("DISPONIBLE", depositoCentral.getIdDeposito());
        assertFalse(disponiblesEnCentral.isEmpty());
        assertTrue(disponiblesEnCentral.stream().anyMatch(v -> v.getCodMatricula().equals("AA111BB")));

        List<Vehiculo> opcionalEstadoSolo = vehiculoRepository.findByEstadoAndDepositoOpcionales("DISPONIBLE", null);
        assertFalse(opcionalEstadoSolo.isEmpty());

        List<Vehiculo> opcionalAmbos = vehiculoRepository.findByEstadoAndDepositoOpcionales("EN_VIAJE", depositoCentral.getIdDeposito());
        assertFalse(opcionalAmbos.isEmpty());
        assertTrue(opcionalAmbos.stream().anyMatch(v -> v.getCodMatricula().equals("AA222BB")));

        List<Vehiculo> opcionalDepositoSolo = vehiculoRepository.findByEstadoAndDepositoOpcionales(null,
                depositoCentral.getIdDeposito());
        assertTrue(opcionalDepositoSolo.stream().anyMatch(v -> v.getCodMatricula().equals("AA111BB")));

        List<Vehiculo> sinFiltros = vehiculoRepository.findByEstadoAndDepositoOpcionales(null, null);
        assertTrue(sinFiltros.stream().anyMatch(v -> v.getCodMatricula().equals("AA111BB")));
    }

    @Test
    @DisplayName("Entregas filtradas por estado y paradas ordenadas por orden ascendente")
    void testEntregasYParadasOrdenadas() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AE123BC", depositoCentral, estadoVehiculoDisponible, 1200.0, 8.0));

        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, null, null));

        // Registrar histórico vigente PLANIFICADO
        HistoricoEstadoEntrega h1 = new HistoricoEstadoEntrega(entrega, estadoEntregaPlanificado, LocalDateTime.now(), null);
        historicoEstadoEntregaRepository.save(h1);

        // Crear paradas en desorden intencional (orden 3, luego 1, luego 2)
        Parada p3 = new Parada(entrega, 103, idDireccionDestino, estadoParadaPendiente, 3);
        Parada p1 = new Parada(entrega, 101, idDireccionDestino, estadoParadaPendiente, 1);
        Parada p2 = new Parada(entrega, 102, idDireccionDestino, estadoParadaPendiente, 2);

        paradaRepository.save(p3);
        paradaRepository.save(p1);
        paradaRepository.save(p2);

        // 1. Filtrar entregas por estado vigente actual
        List<Entrega> planificadas = entregaRepository.findByEstadoActual("PLANIFICADO");
        assertFalse(planificadas.isEmpty());
        assertTrue(planificadas.stream().anyMatch(e -> e.getIdEntrega().equals(entrega.getIdEntrega())));

        // 2. Consultar paradas ordenadas por orden ascendente
        List<Parada> paradasOrdenadas = paradaRepository.findByEntrega_IdEntregaOrderByOrdenAsc(entrega.getIdEntrega());
        assertEquals(3, paradasOrdenadas.size());
        assertEquals(1, paradasOrdenadas.get(0).getOrden());
        assertEquals(101, paradasOrdenadas.get(0).getNroPedido());
        assertEquals(2, paradasOrdenadas.get(1).getOrden());
        assertEquals(102, paradasOrdenadas.get(1).getNroPedido());
        assertEquals(3, paradasOrdenadas.get(2).getOrden());
        assertEquals(103, paradasOrdenadas.get(2).getNroPedido());
    }

    @Test
    @DisplayName("Consulta anti doble-asignación (RN07) y conservación histórica 1:N de Parada")
    void testConsultaAntiDobleAsignacionYRelacionHistorica() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AF999ZZ", depositoCentral, estadoVehiculoDisponible, 1000.0, 6.0));

        // 1. Crear Entrega 1 en PLANIFICADO con Parada para el pedido 500
        Entrega entrega1 = entregaRepository.save(new Entrega(vehiculo, LocalDateTime.now(), null));
        HistoricoEstadoEntrega h1 = historicoEstadoEntregaRepository.save(
                new HistoricoEstadoEntrega(entrega1, estadoEntregaPlanificado, LocalDateTime.now(), null)
        );
        Parada paradaIntento1 = paradaRepository.save(
                new Parada(entrega1, 500, idDireccionDestino, estadoParadaPendiente, 1)
        );

        // RN07: Debe detectar que pedido 500 ya está comprometido en entrega activa
        assertTrue(paradaRepository.existsByNroPedidoInEntregaActiva(500));
        assertEquals(1, paradaRepository.findParadasActivasByNroPedido(500).size());

        // Para un pedido no asignado debe dar false
        assertFalse(paradaRepository.existsByNroPedidoInEntregaActiva(999999));

        // 2. Finalizar Entrega 1 (simular intento fallido y cierre de entrega)
        h1.setFechaFin(LocalDateTime.now());
        historicoEstadoEntregaRepository.save(h1);
        historicoEstadoEntregaRepository.save(
                new HistoricoEstadoEntrega(entrega1, estadoEntregaFinalizado, LocalDateTime.now(), null)
        );
        paradaIntento1.setEstado(estadoParadaFallida);
        paradaRepository.save(paradaIntento1);

        // Ahora la entrega 1 ya no está activa, por lo que el pedido 500 queda liberado
        assertFalse(paradaRepository.existsByNroPedidoInEntregaActiva(500));

        // 3. Crear Entrega 2 y replanificar pedido 500 (segundo intento)
        Entrega entrega2 = entregaRepository.save(new Entrega(vehiculo, LocalDateTime.now(), null));
        historicoEstadoEntregaRepository.save(
                new HistoricoEstadoEntrega(entrega2, estadoEntregaEnCurso, LocalDateTime.now(), null)
        );
        Parada paradaIntento2 = paradaRepository.save(
                new Parada(entrega2, 500, idDireccionDestino, estadoParadaPendiente, 1)
        );

        // Ahora el pedido 500 vuelve a estar comprometido en una entrega activa (EN_CURSO)
        assertTrue(paradaRepository.existsByNroPedidoInEntregaActiva(500));

        // Verificar que ambas paradas históricas existen (Relación Pedido 1:N Parada histórica sin restricción UNIQUE)
        List<Parada> historialPedido500 = paradaRepository.findByNroPedido(500);
        assertEquals(2, historialPedido500.size());
        assertTrue(historialPedido500.stream().anyMatch(p -> p.getEstado().getNombre().equals("FALLIDA")));
        assertTrue(historialPedido500.stream().anyMatch(p -> p.getEstado().getNombre().equals("PENDIENTE")));
    }

    @Test
    @DisplayName("Verifica existsByVehiculoInEntregaActiva y findPedidosConEntregaActiva (T28 / RN06 / RN07)")
    void testConsultasT28VehiculoYPedidosActivos() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AG777ZZ", depositoCentral, estadoVehiculoDisponible, 1000.0, 6.0));

        // 1. Al inicio, el vehículo y los pedidos no tienen entregas activas
        assertFalse(entregaRepository.existsByVehiculoInEntregaActiva("AG777ZZ"));
        assertTrue(paradaRepository.findPedidosConEntregaActiva(List.of(701, 702, 703)).isEmpty());

        // 2. Crear Entrega en estado PLANIFICADO con paradas para 701 y 702
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, LocalDateTime.now(), null));
        HistoricoEstadoEntrega h = historicoEstadoEntregaRepository.save(
                new HistoricoEstadoEntrega(entrega, estadoEntregaPlanificado, LocalDateTime.now(), null)
        );
        paradaRepository.save(new Parada(entrega, 701, idDireccionDestino, estadoParadaPendiente, 1));
        paradaRepository.save(new Parada(entrega, 702, idDireccionDestino, estadoParadaPendiente, 2));

        // Debe detectar vehículo con entrega activa (RN06)
        assertTrue(entregaRepository.existsByVehiculoInEntregaActiva("AG777ZZ"));
        assertTrue(entregaRepository.existsByVehiculoInEntregaActiva("ag777zz")); // case-insensitive

        // Debe detectar pedidos con entrega activa (RN07)
        List<Integer> activos = paradaRepository.findPedidosConEntregaActiva(List.of(701, 702, 703));
        assertEquals(2, activos.size());
        assertTrue(activos.contains(701));
        assertTrue(activos.contains(702));
        assertFalse(activos.contains(703));

        // 3. Cerrar la entrega
        h.setFechaFin(LocalDateTime.now());
        historicoEstadoEntregaRepository.save(h);
        historicoEstadoEntregaRepository.save(
                new HistoricoEstadoEntrega(entrega, estadoEntregaFinalizado, LocalDateTime.now(), null)
        );

        // Ahora el vehículo y los pedidos están liberados
        assertFalse(entregaRepository.existsByVehiculoInEntregaActiva("AG777ZZ"));
        assertTrue(paradaRepository.findPedidosConEntregaActiva(List.of(701, 702, 703)).isEmpty());
    }

    @Test
    @DisplayName("T28: matrícula normalizada no elude la entrega activa del vehículo")
    void testMatriculaCanonicaEnEntregaActiva() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AUDT280", depositoCentral,
                estadoVehiculoDisponible, 1000.0, 6.0));
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, LocalDateTime.now(), null));
        historicoEstadoEntregaRepository.save(new HistoricoEstadoEntrega(entrega, estadoEntregaPlanificado,
                LocalDateTime.now(), null));

        for (String matricula : List.of("AUDT280", "audt280", " AUDT280 ")) {
            var error = assertThrows(backend.llegoya.commons.exception.BusinessException.class,
                    () -> vehiculoService.obtenerDisponibleParaAsignacion(matricula));
            assertEquals("VEHICULO_NO_DISPONIBLE", error.getCode());
        }
    }

    @Test
    void cuentaPendientesSoloDeLaEntregaConsultada() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AT391AA", depositoCentral,
                estadoVehiculoDisponible, 1200.0, 8.0));
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, null, null));
        Entrega otra = entregaRepository.save(new Entrega(vehiculo, null, null));
        paradaRepository.save(new Parada(entrega, 391, idDireccionDestino, estadoParadaFallida, 1));
        paradaRepository.save(new Parada(otra, 392, idDireccionDestino, estadoParadaPendiente, 1));

        assertEquals(0L, paradaRepository.countByEntregaIdAndEstadoNombre(entrega.getIdEntrega(), "PENDIENTE"));

        paradaRepository.save(new Parada(entrega, 393, idDireccionDestino, estadoParadaPendiente, 2));
        assertEquals(1L, paradaRepository.countByEntregaIdAndEstadoNombre(entrega.getIdEntrega(), "PENDIENTE"));
    }

    @Test
    void filtrosDeParadasAplicanEntregaEstadoYPedidoEnConjunto() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AT392AA", depositoCentral,
                estadoVehiculoDisponible, 1200.0, 8.0));
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, null, null));
        Entrega otra = entregaRepository.save(new Entrega(vehiculo, null, null));
        // Las direcciones de parada pertenecen a Pedidos y se guardan como referencias lógicas.
        int idDireccionRemota = Integer.MAX_VALUE;
        Parada buscada = paradaRepository.save(new Parada(entrega, 394, idDireccionRemota, estadoParadaPendiente, 1));
        paradaRepository.save(new Parada(entrega, 396, idDireccionDestino, estadoParadaFallida, 2));
        paradaRepository.save(new Parada(entrega, 395, idDireccionDestino, estadoParadaPendiente, 3));
        paradaRepository.save(new Parada(otra, 394, idDireccionDestino, estadoParadaPendiente, 1));
        entityManager.flush();
        entityManager.clear();

        List<Parada> resultado = paradaRepository.findByFiltros(entrega.getIdEntrega(), "pendiente", 394);
        assertThat(resultado).extracting(Parada::getCodParada).containsExactly(buscada.getCodParada());
        assertEquals(idDireccionRemota, resultado.getFirst().getIdDireccion());
        assertTrue(paradaRepository.findByFiltros(entrega.getIdEntrega(), "FALLIDA", 394).isEmpty());
    }

    @Test
    void postgresProtegeLaRelacionEntreVehiculoYEntregaHistorica() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AT393AA", depositoCentral,
                estadoVehiculoDisponible, 1200.0, 8.0));
        LocalDateTime fin = LocalDateTime.now();
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, fin.minusMinutes(1), fin));
        historicoEstadoEntregaRepository.save(new HistoricoEstadoEntrega(entrega, estadoEntregaFinalizado, fin, null));
        entityManager.flush();
        entityManager.clear();

        var error = assertThrows(DataIntegrityViolationException.class,
                () -> vehiculoRepository.deleteAllByIdInBatch(List.of(vehiculo.getCodMatricula())));
        assertThat(error.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                causa -> assertEquals("23503", causa.getSQLState()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"AT394AA", "at394aa", " At394aA "})
    void postgresRechazaMantenimientoDeVehiculoComprometidoConCualquierVariante(String matricula) {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AT394AA", depositoCentral,
                estadoVehiculoDisponible, 1200.0, 8.0));
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, null, null));
        historicoEstadoEntregaRepository.save(new HistoricoEstadoEntrega(entrega, estadoEntregaPlanificado,
                LocalDateTime.now(), null));
        entityManager.flush();
        entityManager.clear();

        var error = assertThrows(BusinessException.class,
                () -> vehiculoService.cambiarEstado(matricula, EstadoVehiculo.EN_MANTENIMIENTO));
        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("VEHICULO_NO_DISPONIBLE", error.getCode());
        entityManager.flush();
        entityManager.clear();
        assertEquals("DISPONIBLE", vehiculoRepository.findById("AT394AA").orElseThrow().getEstado().getNombre());
    }

    @Test
    void postgresPermiteMantenimientoConMatriculaNormalizadaSiSoloHayUnaEntregaFinalizada() {
        Vehiculo vehiculo = vehiculoRepository.save(new Vehiculo("AT395AA", depositoCentral,
                estadoVehiculoDisponible, 1200.0, 8.0));
        LocalDateTime fin = LocalDateTime.now();
        Entrega entrega = entregaRepository.save(new Entrega(vehiculo, fin.minusMinutes(1), fin));
        historicoEstadoEntregaRepository.save(new HistoricoEstadoEntrega(entrega, estadoEntregaFinalizado, fin, null));
        entityManager.flush();
        entityManager.clear();

        assertEquals("EN_MANTENIMIENTO",
                vehiculoService.cambiarEstado(" at395aa ", EstadoVehiculo.EN_MANTENIMIENTO).estado());
        entityManager.flush();
        entityManager.clear();
        assertEquals("EN_MANTENIMIENTO", vehiculoRepository.findById("AT395AA").orElseThrow().getEstado().getNombre());
    }
}

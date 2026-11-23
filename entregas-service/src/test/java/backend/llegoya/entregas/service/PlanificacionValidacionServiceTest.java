package backend.llegoya.entregas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ConflictException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.commons.exception.UnprocessableEntityException;
import backend.llegoya.entregas.dto.ResultadoValidacionPlanificacion;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.pedidos.ConsultorPedidos;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class PlanificacionValidacionServiceTest {

    @Mock
    private DepositoRepository depositoRepository;

    @Mock
    private VehiculoService vehiculoService;

    @Mock
    private ParadaRepository paradaRepository;

    @Mock
    private ConsultorPedidos consultorPedidos;

    private PlanificacionValidacionService service;

    private Deposito depositoActivo;
    private Deposito depositoInactivo;
    private Deposito otroDeposito;
    private Estado estadoDisponible;
    private Vehiculo vehiculoValido;

    @BeforeEach
    void setUp() {
        service = new PlanificacionValidacionService(
                depositoRepository,
                vehiculoService,
                paradaRepository,
                consultorPedidos
        );

        Direccion dir = new Direccion("Av. Colón", 1250, null, null, "Alberdi", "Córdoba", "Córdoba", "X5000", -31.4125, -64.1982);
        depositoActivo = new Deposito("Depósito Central", true, dir);
        depositoActivo.setIdDeposito(1);
        depositoInactivo = new Deposito("Depósito Inactivo", false, dir);
        depositoInactivo.setIdDeposito(2);
        otroDeposito = new Deposito("Depósito Secundario", true, dir);
        otroDeposito.setIdDeposito(3);

        estadoDisponible = new Estado("DISPONIBLE", "VEHICULO");
        vehiculoValido = new Vehiculo("AE123BC", depositoActivo, estadoDisponible, 500.0, 2.5);
    }

    @Nested
    @DisplayName("Casos exitosos y casos límite de capacidad (RN06)")
    class CasosExitososYLimites {

        @Test
        @DisplayName("Planificación válida con pedidos dentro de los límites de peso y volumen")
        void planificacionValida() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101, 102));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101, 102))).thenReturn(List.of());

            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 120.0, 0.8, false, null);
            var p2 = new PedidoResumenDTO(102, 1, "PENDIENTE", 180.0, 1.0, true, null);
            when(consultorPedidos.consultarPorLote(List.of(101, 102))).thenReturn(List.of(p1, p2));

            ResultadoValidacionPlanificacion res = service.validar(request);

            assertThat(res).isNotNull();
            assertThat(res.deposito()).isEqualTo(depositoActivo);
            assertThat(res.vehiculo()).isEqualTo(vehiculoValido);
            assertThat(res.pedidos()).containsExactly(p1, p2);
            assertThat(res.totalPeso()).isEqualByComparingTo(BigDecimal.valueOf(300.0));
            assertThat(res.totalVolumen()).isEqualByComparingTo(BigDecimal.valueOf(1.8));
            assertThat(res.totalPesoDouble()).isEqualTo(300.0);
            assertThat(res.totalVolumenDouble()).isEqualTo(1.8);
        }

        @Test
        @DisplayName("Caso límite positivo: peso total exactamente igual a la capacidad del vehículo")
        void limitePositivoPesoExacto() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            // Exactamente 500.0 kg
            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 500.0, 1.0, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            ResultadoValidacionPlanificacion res = service.validar(request);

            assertThat(res.totalPeso()).isEqualByComparingTo(BigDecimal.valueOf(500.0));
        }

        @Test
        @DisplayName("Caso límite positivo: volumen total exactamente igual a la capacidad del vehículo")
        void limitePositivoVolumenExacto() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            // Exactamente 2.5 m3
            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 100.0, 2.5, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            ResultadoValidacionPlanificacion res = service.validar(request);

            assertThat(res.totalVolumen()).isEqualByComparingTo(BigDecimal.valueOf(2.5));
        }

        @Test
        @DisplayName("Consistencia en punto flotante: suma 0.1 + 0.2 con capacidad 0.3 no arroja falso rechazo")
        void consistenciaPuntoFlotante() {
            Vehiculo vehiculoChico = new Vehiculo("CHICO1", depositoActivo, estadoDisponible, 100.0, 0.3);
            var request = new PlanificarEntregaRequestDTO(1, "CHICO1", List.of(101, 102));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("CHICO1")).thenReturn(vehiculoChico);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101, 102))).thenReturn(List.of());

            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 10.0, 0.1, false, null);
            var p2 = new PedidoResumenDTO(102, 1, "PENDIENTE", 10.0, 0.2, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101, 102))).thenReturn(List.of(p1, p2));

            ResultadoValidacionPlanificacion res = service.validar(request);

            assertThat(res.totalVolumen()).isEqualByComparingTo(BigDecimal.valueOf(0.3));
        }

        @Test
        @DisplayName("Caso límite negativo: peso supera la capacidad por 0.01 kg -> rechaza con 422 CAPACIDAD_EXCEDIDA")
        void limiteNegativoPesoSuperado() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            // 500.01 kg > 500.0 kg
            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 500.01, 1.0, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(UnprocessableEntityException.class)
                    .hasMessageContaining("peso total")
                    .hasMessageContaining("supera la capacidad máxima")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.CAPACIDAD_EXCEDIDA);
                    });
        }

        @Test
        @DisplayName("Caso límite negativo: volumen supera la capacidad por 0.01 m³ -> rechaza con 422 CAPACIDAD_EXCEDIDA")
        void limiteNegativoVolumenSuperado() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            // 2.51 m³ > 2.5 m³
            var p1 = new PedidoResumenDTO(101, 1, "PENDIENTE", 100.0, 2.51, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(UnprocessableEntityException.class)
                    .hasMessageContaining("volumen total")
                    .hasMessageContaining("supera la capacidad máxima")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.CAPACIDAD_EXCEDIDA);
                    });
        }

        @Test
        @DisplayName("Magnitudes remotas cero o no finitas se rechazan como falla de pedidos-service")
        void rechazaMagnitudesRemotasInvalidas() {
            for (double magnitud : List.of(0.0, Double.POSITIVE_INFINITY, Double.NaN)) {
                var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));
                when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
                when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
                when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());
                when(consultorPedidos.consultarPorLote(List.of(101)))
                        .thenReturn(List.of(new PedidoResumenDTO(101, 1, "PENDIENTE", magnitud, 1.0, false, null)));

                assertThatThrownBy(() -> service.validar(request))
                        .isInstanceOf(ExternalServiceUnavailableException.class)
                        .satisfies(error -> assertThat(((BusinessException) error).getStatus())
                                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
            }
        }

        @Test
        @DisplayName("Capacidades locales no finitas se rechazan como error interno controlado")
        void rechazaCapacidadesLocalesNoFinitas() {
            Vehiculo corrupto = new Vehiculo("CORRUPTO", depositoActivo, estadoDisponible, Double.POSITIVE_INFINITY, Double.NaN);
            var request = new PlanificarEntregaRequestDTO(1, "CORRUPTO", List.of(101));
            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("CORRUPTO")).thenReturn(corrupto);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());
            when(consultorPedidos.consultarPorLote(List.of(101)))
                    .thenReturn(List.of(new PedidoResumenDTO(101, 1, "PENDIENTE", 1.0, 1.0, false, null)));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(error -> {
                        var business = (BusinessException) error;
                        assertThat(business.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                        assertThat(business.getCode()).isEqualTo(ErrorCodes.ERROR_INTERNO_SERVIDOR);
                    });
        }
    }

    @Nested
    @DisplayName("Validaciones de Depósito")
    class ValidacionesDeposito {

        @Test
        @DisplayName("Depósito inexistente -> rechaza con 404 RECURSO_NO_ENCONTRADO")
        void depositoInexistente() {
            var request = new PlanificarEntregaRequestDTO(999, "AE123BC", List.of(101));
            when(depositoRepository.findById(999)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ResourceNotFoundException.class)
                    .hasMessageContaining("El depósito 999 no existe.")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.RECURSO_NO_ENCONTRADO);
                    });
        }

        @Test
        @DisplayName("Depósito inactivo -> rechaza con 422 DEPOSITO_INCOMPATIBLE")
        void depositoInactivo() {
            var request = new PlanificarEntregaRequestDTO(2, "AE123BC", List.of(101));
            when(depositoRepository.findById(2)).thenReturn(Optional.of(depositoInactivo));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(UnprocessableEntityException.class)
                    .hasMessageContaining("inactivo")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.DEPOSITO_INCOMPATIBLE);
                    });
        }
    }

    @Nested
    @DisplayName("Validaciones de Vehículo (RN06)")
    class ValidacionesVehiculo {

        @Test
        @DisplayName("Vehículo no disponible para asignación -> propaga 409 VEHICULO_NO_DISPONIBLE")
        void vehiculoNoDisponible() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));
            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC"))
                    .thenThrow(new ConflictException(ErrorCodes.VEHICULO_NO_DISPONIBLE,
                            "El vehículo AE123BC no está disponible para asignación."));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ConflictException.class)
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.VEHICULO_NO_DISPONIBLE);
                    });
        }

        @Test
        @DisplayName("Vehículo con entrega activa asignada -> propaga 409 VEHICULO_NO_DISPONIBLE")
        void vehiculoConEntregaActiva() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));
            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC"))
                    .thenThrow(new ConflictException(ErrorCodes.VEHICULO_NO_DISPONIBLE,
                            "El vehículo AE123BC ya tiene una entrega activa asignada."));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ConflictException.class)
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.VEHICULO_NO_DISPONIBLE);
                    });
        }

        @Test
        @DisplayName("Vehículo de depósito distinto al de la planificación -> rechaza con 422 DEPOSITO_INCOMPATIBLE")
        void vehiculoOtroDeposito() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));
            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));

            Vehiculo vehiculoOtroDep = new Vehiculo("AE123BC", otroDeposito, estadoDisponible, 500.0, 2.5);
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoOtroDep);

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(UnprocessableEntityException.class)
                    .hasMessageContaining("incompatible con el depósito de planificación")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.DEPOSITO_INCOMPATIBLE);
                    });
        }
    }

    @Nested
    @DisplayName("Validaciones de Elegibilidad de Pedidos (RN07 / F03)")
    class ValidacionesElegibilidadPedidos {

        @Test
        @DisplayName("Pedido ya asignado a una entrega activa en entregas-service -> rechaza con 409 PEDIDO_YA_COMPROMETIDO")
        void pedidoYaAsignadoEnEntregaActiva() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101, 102));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101, 102))).thenReturn(List.of(101));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ConflictException.class)
                    .hasMessageContaining("101")
                    .hasMessageContaining("asignados a una entrega activa")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.PEDIDO_YA_COMPROMETIDO);
                    });
        }

        @ParameterizedTest(name = "Pedido en estado {0} es rechazado")
        @ValueSource(strings = {"EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO"})
        @DisplayName("Pedido no en estado PENDIENTE -> rechaza con 409 PEDIDO_YA_COMPROMETIDO")
        void pedidoEstadoNoPendiente(String estadoNoValido) {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            var p1 = new PedidoResumenDTO(101, 1, estadoNoValido, 50.0, 0.5, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ConflictException.class)
                    .hasMessageContaining("no está en estado PENDIENTE")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.PEDIDO_YA_COMPROMETIDO);
                    });
        }

        @Test
        @DisplayName("Pedido perteneciente a otro depósito -> rechaza con 422 DEPOSITO_INCOMPATIBLE")
        void pedidoOtroDeposito() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            // Pedido 101 pertenece al depósito 3, incompatible con depósito 1
            var p1 = new PedidoResumenDTO(101, 3, "PENDIENTE", 50.0, 0.5, false, null);
            when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(p1));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(UnprocessableEntityException.class)
                    .hasMessageContaining("incompatible con el depósito de entrega")
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.DEPOSITO_INCOMPATIBLE);
                    });
        }

        @Test
        @DisplayName("Falla remota de pedidos-service (503) -> propaga ExternalServiceUnavailableException")
        void pedidosServiceNoDisponible() {
            var request = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101));

            when(depositoRepository.findById(1)).thenReturn(Optional.of(depositoActivo));
            when(vehiculoService.obtenerDisponibleParaAsignacion("AE123BC")).thenReturn(vehiculoValido);
            when(paradaRepository.findPedidosConEntregaActiva(List.of(101))).thenReturn(List.of());

            when(consultorPedidos.consultarPorLote(List.of(101)))
                    .thenThrow(new ExternalServiceUnavailableException("pedidos-service no responde."));

            assertThatThrownBy(() -> service.validar(request))
                    .isInstanceOf(ExternalServiceUnavailableException.class)
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.SERVICIO_REMOTO_NO_DISPONIBLE);
                    });
        }
    }

    @Nested
    @DisplayName("Validaciones de formato de solicitud (400 REQUEST_PLANIFICACION_INVALIDO)")
    class ValidacionesFormatoRequest {

        @Test
        @DisplayName("Solicitud nula")
        void requestNulo() {
            assertThatThrownBy(() -> service.validar(null))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(error -> {
                        var b = (BusinessException) error;
                        assertThat(b.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(b.getCode()).isEqualTo(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO);
                    });
        }

        @Test
        @DisplayName("idDeposito nulo o menor o igual a cero")
        void idDepositoInvalido() {
            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(null, "AE123BC", List.of(1))))
                    .isInstanceOf(BadRequestException.class);

            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(0, "AE123BC", List.of(1))))
                    .isInstanceOf(BadRequestException.class);

            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(-5, "AE123BC", List.of(1))))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Matrícula nula o en blanco")
        void matriculaInvalida() {
            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(1, null, List.of(1))))
                    .isInstanceOf(BadRequestException.class);

            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(1, "   ", List.of(1))))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Lista de pedidos nula o vacía")
        void pedidosIdsVacio() {
            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(1, "AE123BC", null)))
                    .isInstanceOf(BadRequestException.class);

            assertThatThrownBy(() -> service.validar(new PlanificarEntregaRequestDTO(1, "AE123BC", List.of())))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Lista de pedidos con IDs nulos o negativos")
        void pedidosIdsConElementosInvalidos() {
            var conNulo = new PlanificarEntregaRequestDTO(1, "AE123BC", java.util.Arrays.asList(1, null));
            assertThatThrownBy(() -> service.validar(conNulo))
                    .isInstanceOf(BadRequestException.class);

            var conNegativo = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(1, -2));
            assertThatThrownBy(() -> service.validar(conNegativo))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("Lista de pedidos con IDs duplicados")
        void pedidosIdsDuplicados() {
            var conDuplicado = new PlanificarEntregaRequestDTO(1, "AE123BC", List.of(101, 102, 101));
            assertThatThrownBy(() -> service.validar(conDuplicado))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessageContaining("duplicados");
        }
    }
}

package backend.llegoya.entregas.service;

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
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.pedidos.ConsultorPedidos;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;

/**
 * Servicio encargado de las validaciones de elegibilidad y capacidad para la planificación
 * de entregas (T28 / F03 / RN06 / RN07).
 *
 * <p>Verifica vehículo disponible, pertenencia al mismo depósito, estado PENDIENTE de cada pedido,
 * ausencia de asignación activa a otra entrega, y que la suma de pesos y volúmenes no supere
 * la capacidad máxima del vehículo.</p>
 */
@Service
@Transactional(readOnly = true)
public class PlanificacionValidacionService {

    private final DepositoRepository depositoRepository;
    private final VehiculoService vehiculoService;
    private final ParadaRepository paradaRepository;
    private final ConsultorPedidos consultorPedidos;

    public PlanificacionValidacionService(DepositoRepository depositoRepository,
                                          VehiculoService vehiculoService,
                                          ParadaRepository paradaRepository,
                                          ConsultorPedidos consultorPedidos) {
        this.depositoRepository = depositoRepository;
        this.vehiculoService = vehiculoService;
        this.paradaRepository = paradaRepository;
        this.consultorPedidos = consultorPedidos;
    }

    /**
     * Valida integralmente una solicitud de planificación.
     *
     * @param request datos de la planificación (depósito, vehículo y lista de pedidos)
     * @return resultado con entidades y pedidos validados y totales calculados
     */
    public ResultadoValidacionPlanificacion validar(PlanificarEntregaRequestDTO request) {
        validarFormatoRequest(request);

        // 1. Validar depósito existente y activo
        Deposito deposito = validarDeposito(request.idDeposito());

        // 2. Validar vehículo disponible para asignación y coincidencia de depósito (RN06)
        Vehiculo vehiculo = validarVehiculo(request.codMatricula(), deposito);

        // 3. Validar que ningún pedido esté asignado a una entrega activa en entregas-service (RN07)
        validarNoAsignacionActiva(request.pedidosIds());

        // 4. Consultar pedidos en pedidos-service y validar existencia
        List<PedidoResumenDTO> pedidosConsultados = consultorPedidos.consultarPorLote(request.pedidosIds());
        validarPedidosCompletos(request.pedidosIds(), pedidosConsultados);

        // Mantener orden exacto solicitado
        Map<Integer, PedidoResumenDTO> pedidosMap = pedidosConsultados.stream()
                .collect(Collectors.toMap(PedidoResumenDTO::nroPedido, Function.identity()));
        List<PedidoResumenDTO> pedidosOrdenados = request.pedidosIds().stream()
                .map(pedidosMap::get)
                .toList();

        // 5. Validar estado PENDIENTE y depósito común de cada pedido (RN07)
        validarElegibilidadPedidos(pedidosOrdenados, deposito.getIdDeposito());

        // 6. Validar capacidad máxima de peso y volumen del vehículo (RN06)
        TotalesCapacidad totales = validarCapacidad(pedidosOrdenados, vehiculo);

        return new ResultadoValidacionPlanificacion(
                deposito,
                vehiculo,
                pedidosOrdenados,
                totales.peso(),
                totales.volumen()
        );
    }

    private void validarFormatoRequest(PlanificarEntregaRequestDTO request) {
        if (request == null) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "La solicitud de planificación no puede ser nula.");
        }
        if (request.idDeposito() == null || request.idDeposito() <= 0) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "El idDeposito es obligatorio y debe ser mayor a cero.");
        }
        if (request.codMatricula() == null || request.codMatricula().trim().isEmpty()) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "La matrícula del vehículo es obligatoria.");
        }
        if (request.pedidosIds() == null || request.pedidosIds().isEmpty()) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "La lista pedidosIds no puede ser nula ni vacía.");
        }
        if (request.pedidosIds().stream().anyMatch(id -> id == null || id <= 0)) {
            throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                    "Los identificadores de pedidos deben ser enteros positivos.");
        }
        Set<Integer> unicos = new HashSet<>();
        for (Integer id : request.pedidosIds()) {
            if (!unicos.add(id)) {
                throw new BadRequestException(ErrorCodes.REQUEST_PLANIFICACION_INVALIDO,
                        "La lista pedidosIds contiene identificadores duplicados: " + id + ".");
            }
        }
    }

    private Deposito validarDeposito(Integer idDeposito) {
        Deposito deposito = depositoRepository.findById(idDeposito)
                .orElseThrow(() -> new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                        "El depósito " + idDeposito + " no existe."));
        if (!Boolean.TRUE.equals(deposito.getActivo())) {
            throw depositoInactivo(idDeposito);
        }
        return deposito;
    }

    private Vehiculo validarVehiculo(String codMatricula, Deposito deposito) {
        Vehiculo vehiculo = vehiculoService.obtenerDisponibleParaAsignacion(codMatricula);
        validarDepositoVehiculo(vehiculo, deposito.getIdDeposito());
        return vehiculo;
    }

    void revalidarVehiculo(Vehiculo vehiculo, ResultadoValidacionPlanificacion validada) {
        vehiculoService.exigirDisponible(vehiculo);
        Integer idDeposito = validada.deposito().getIdDeposito();
        validarDepositoVehiculo(vehiculo, idDeposito);
        depositoRepository.findByIdDepositoAndActivoTrue(idDeposito)
                .orElseThrow(() -> depositoInactivo(idDeposito));
        validarCapacidad(vehiculo, validada.totalPeso(), validada.totalVolumen());
    }

    private static UnprocessableEntityException depositoInactivo(Integer idDeposito) {
        return new UnprocessableEntityException(ErrorCodes.DEPOSITO_INCOMPATIBLE,
                "El depósito " + idDeposito + " se encuentra inactivo.");
    }

    private void validarDepositoVehiculo(Vehiculo vehiculo, Integer idDeposito) {
        Integer vehiculoDepId = vehiculo.getDeposito() != null ? vehiculo.getDeposito().getIdDeposito() : null;
        if (!idDeposito.equals(vehiculoDepId)) {
            throw new UnprocessableEntityException(ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "El vehículo " + vehiculo.getCodMatricula() + " pertenece al depósito " + vehiculoDepId
                            + ", incompatible con el depósito de planificación " + idDeposito + ".");
        }
    }

    private void validarNoAsignacionActiva(List<Integer> pedidosIds) {
        List<Integer> asignados = paradaRepository.findPedidosConEntregaActiva(pedidosIds);
        if (!asignados.isEmpty()) {
            throw new ConflictException(ErrorCodes.PEDIDO_YA_COMPROMETIDO,
                    "Los siguientes pedidos ya se encuentran asignados a una entrega activa: " + asignados + ".");
        }
    }

    private void validarPedidosCompletos(List<Integer> pedidosIds, List<PedidoResumenDTO> pedidos) {
        if (pedidos == null || pedidos.size() != pedidosIds.size()
                || pedidos.stream().anyMatch(pedido -> pedido == null || pedido.nroPedido() == null)) {
            throw respuestaPedidosInvalida();
        }
        Set<Integer> encontrados = pedidos.stream().map(PedidoResumenDTO::nroPedido).collect(Collectors.toSet());
        if (encontrados.size() != pedidos.size() || !encontrados.equals(Set.copyOf(pedidosIds))) {
            throw respuestaPedidosInvalida();
        }
    }

    private void validarElegibilidadPedidos(List<PedidoResumenDTO> pedidos, Integer idDeposito) {
        for (PedidoResumenDTO pedido : pedidos) {
            if (!"PENDIENTE".equalsIgnoreCase(pedido.estado())) {
                throw new ConflictException(ErrorCodes.PEDIDO_YA_COMPROMETIDO,
                        "El pedido " + pedido.nroPedido() + " no está en estado PENDIENTE (estado actual: "
                                + pedido.estado() + ").");
            }
            if (pedido.idDeposito() == null || !pedido.idDeposito().equals(idDeposito)) {
                throw new UnprocessableEntityException(ErrorCodes.DEPOSITO_INCOMPATIBLE,
                        "El pedido " + pedido.nroPedido() + " pertenece al depósito " + pedido.idDeposito()
                                + ", incompatible con el depósito de entrega " + idDeposito + ".");
            }
        }
    }

    private TotalesCapacidad validarCapacidad(List<PedidoResumenDTO> pedidos, Vehiculo vehiculo) {
        BigDecimal totalPeso = BigDecimal.ZERO;
        BigDecimal totalVolumen = BigDecimal.ZERO;

        for (PedidoResumenDTO pedido : pedidos) {
            if (!esMagnitudPositivaYFinita(pedido.peso())) {
                throw respuestaPedidosInvalida();
            }
            if (!esMagnitudPositivaYFinita(pedido.volumen())) {
                throw respuestaPedidosInvalida();
            }
            totalPeso = totalPeso.add(BigDecimal.valueOf(pedido.peso()));
            totalVolumen = totalVolumen.add(BigDecimal.valueOf(pedido.volumen()));
        }

        validarCapacidad(vehiculo, totalPeso, totalVolumen);
        return new TotalesCapacidad(totalPeso, totalVolumen);
    }

    private void validarCapacidad(Vehiculo vehiculo, BigDecimal totalPeso, BigDecimal totalVolumen) {
        if (!esMagnitudPositivaYFinita(vehiculo.getCapacidadPeso())) {
            throw capacidadLocalInvalida("peso", vehiculo);
        }
        if (!esMagnitudPositivaYFinita(vehiculo.getCapacidadVolumen())) {
            throw capacidadLocalInvalida("volumen", vehiculo);
        }

        BigDecimal capacidadPeso = BigDecimal.valueOf(vehiculo.getCapacidadPeso());
        BigDecimal capacidadVolumen = BigDecimal.valueOf(vehiculo.getCapacidadVolumen());

        if (totalPeso.compareTo(capacidadPeso) > 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    "El peso total de los pedidos (" + totalPeso.toPlainString() + " kg) supera la capacidad máxima del vehículo "
                            + vehiculo.getCodMatricula() + " (" + capacidadPeso.toPlainString() + " kg).");
        }

        if (totalVolumen.compareTo(capacidadVolumen) > 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    "El volumen total de los pedidos (" + totalVolumen.toPlainString() + " m³) supera la capacidad máxima del vehículo "
                            + vehiculo.getCodMatricula() + " (" + capacidadVolumen.toPlainString() + " m³).");
        }
    }

    private record TotalesCapacidad(BigDecimal peso, BigDecimal volumen) {}

    private boolean esMagnitudPositivaYFinita(Double valor) {
        return valor != null && Double.isFinite(valor) && valor > 0;
    }

    private ExternalServiceUnavailableException respuestaPedidosInvalida() {
        return new ExternalServiceUnavailableException("Pedidos-service devolvió datos incompatibles con el contrato.");
    }

    private BusinessException capacidadLocalInvalida(String magnitud, Vehiculo vehiculo) {
        return new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCodes.ERROR_INTERNO_SERVIDOR,
                "El vehículo " + vehiculo.getCodMatricula() + " tiene una capacidad de " + magnitud + " inválida.");
    }
}

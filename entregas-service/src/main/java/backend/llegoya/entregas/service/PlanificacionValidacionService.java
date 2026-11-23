package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.commons.exception.BadRequestException;
import backend.llegoya.commons.exception.ConflictException;
import backend.llegoya.commons.exception.ErrorCodes;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
            throw new UnprocessableEntityException(ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "El depósito " + idDeposito + " se encuentra inactivo.");
        }
        return deposito;
    }

    private Vehiculo validarVehiculo(String codMatricula, Deposito deposito) {
        Vehiculo vehiculo = vehiculoService.obtenerDisponibleParaAsignacion(codMatricula);
        if (vehiculo.getDeposito() == null || !vehiculo.getDeposito().getIdDeposito().equals(deposito.getIdDeposito())) {
            Integer vehiculoDepId = vehiculo.getDeposito() != null ? vehiculo.getDeposito().getIdDeposito() : null;
            throw new UnprocessableEntityException(ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "El vehículo " + vehiculo.getCodMatricula() + " pertenece al depósito " + vehiculoDepId
                            + ", incompatible con el depósito de planificación " + deposito.getIdDeposito() + ".");
        }
        return vehiculo;
    }

    private void validarNoAsignacionActiva(List<Integer> pedidosIds) {
        List<Integer> asignados = paradaRepository.findPedidosConEntregaActiva(pedidosIds);
        if (!asignados.isEmpty()) {
            throw new ConflictException(ErrorCodes.PEDIDO_YA_COMPROMETIDO,
                    "Los siguientes pedidos ya se encuentran asignados a una entrega activa: " + asignados + ".");
        }
    }

    private void validarPedidosCompletos(List<Integer> pedidosIds, List<PedidoResumenDTO> pedidos) {
        if (pedidos == null || pedidos.isEmpty()) {
            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                    "No se encontraron pedidos en pedidos-service para los IDs solicitados: " + pedidosIds + ".");
        }
        Set<Integer> encontrados = pedidos.stream()
                .map(PedidoResumenDTO::nroPedido)
                .collect(Collectors.toSet());
        List<Integer> faltantes = pedidosIds.stream()
                .filter(id -> !encontrados.contains(id))
                .toList();
        if (!faltantes.isEmpty()) {
            throw new ResourceNotFoundException(ErrorCodes.RECURSO_NO_ENCONTRADO,
                    "No se encontraron todos los pedidos solicitados. Faltantes: " + faltantes + ".");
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
            if (pedido.peso() == null || pedido.peso() < 0) {
                throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                        "El pedido " + pedido.nroPedido() + " tiene un peso inválido: " + pedido.peso() + ".");
            }
            if (pedido.volumen() == null || pedido.volumen() < 0) {
                throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                        "El pedido " + pedido.nroPedido() + " tiene un volumen inválido: " + pedido.volumen() + ".");
            }
            totalPeso = totalPeso.add(BigDecimal.valueOf(pedido.peso()));
            totalVolumen = totalVolumen.add(BigDecimal.valueOf(pedido.volumen()));
        }

        if (vehiculo.getCapacidadPeso() == null || vehiculo.getCapacidadPeso() <= 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    "El vehículo " + vehiculo.getCodMatricula() + " no tiene una capacidad de peso válida.");
        }
        if (vehiculo.getCapacidadVolumen() == null || vehiculo.getCapacidadVolumen() <= 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    "El vehículo " + vehiculo.getCodMatricula() + " no tiene una capacidad de volumen válida.");
        }

        BigDecimal capacidadPeso = BigDecimal.valueOf(vehiculo.getCapacidadPeso());
        BigDecimal capacidadVolumen = BigDecimal.valueOf(vehiculo.getCapacidadVolumen());

        if (totalPeso.compareTo(capacidadPeso) > 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    String.format(Locale.ROOT,
                            "El peso total de los pedidos (%.2f kg) supera la capacidad máxima del vehículo %s (%.2f kg).",
                            totalPeso.doubleValue(), vehiculo.getCodMatricula(), capacidadPeso.doubleValue()));
        }

        if (totalVolumen.compareTo(capacidadVolumen) > 0) {
            throw new UnprocessableEntityException(ErrorCodes.CAPACIDAD_EXCEDIDA,
                    String.format(Locale.ROOT,
                            "El volumen total de los pedidos (%.2f m³) supera la capacidad máxima del vehículo %s (%.2f m³).",
                            totalVolumen.doubleValue(), vehiculo.getCodMatricula(), capacidadVolumen.doubleValue()));
        }

        return new TotalesCapacidad(totalPeso, totalVolumen);
    }

    private record TotalesCapacidad(BigDecimal peso, BigDecimal volumen) {}
}

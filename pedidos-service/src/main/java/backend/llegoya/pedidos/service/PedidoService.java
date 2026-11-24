package backend.llegoya.pedidos.service;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.pedidos.api.CrearPedidoRequest;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
import backend.llegoya.pedidos.api.PedidoCreadoResponse;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.pedidos.api.HistorialEstadoPedidoResponse;
import backend.llegoya.pedidos.entity.PendingOperacion;
import backend.llegoya.pedidos.api.SeguimientoPedidoResponse;

import backend.llegoya.pedidos.client.DepositoClient;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.PedidoRepository;
import backend.llegoya.pedidos.repository.HistoricoEstadoPedidoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import backend.llegoya.pedidos.service.PendingOperacionService;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class PedidoService {

    private static final List<String> ESTADOS = List.of("PENDIENTE", "EN_RUTA", "ENTREGADO", "DEVUELTO", "CANCELADO");
    private final PedidoRepository pedidoRepository;
    private final HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository;
    private final DepositoClient depositoClient;
    private final PedidoWriter pedidoWriter;
    private final PendingOperacionService pendingOperacionService;

    public PedidoService(PedidoRepository pedidoRepository,
                         HistoricoEstadoPedidoRepository historicoEstadoPedidoRepository,
                         DepositoClient depositoClient,
                         PedidoWriter pedidoWriter,
                         PendingOperacionService pendingOperacionService) {
        this.pendingOperacionService = pendingOperacionService;
        this.pedidoRepository = pedidoRepository;
        this.historicoEstadoPedidoRepository = historicoEstadoPedidoRepository;
        this.depositoClient = depositoClient;
        this.pedidoWriter = pedidoWriter;
    }

    public PedidoCreadoResponse crear(CrearPedidoRequest request) {
        // Persist pending operation before external call to ensure durability
        String payload = request.toString(); // simple serialization for demo
        PendingOperacion pending = pendingOperacionService.crearOperacion("CREAR_PEDIDO", payload);
        try {
            // Simulate timeout if environment variable is set (for testing)
            if (Boolean.parseBoolean(System.getenv("T35_SIMULATE_TIMEOUT"))) {
                throw new RuntimeException("Simulated timeout during deposito validation");
            }
            depositoClient.validarActivo(request.idDeposito());
            PedidoCreadoResponse resp = pedidoWriter.crear(request);
            // Mark pending as completed
            pendingOperacionService.marcarCompletada(pending.getId());
            return resp;
        } catch (Exception e) {
            // Keep pending operation in PENDING state for retry; log and rethrow if needed
            System.err.println("[T35] Error during crear pedido, will retry: " + e.getMessage());
            // Let the scheduler retry later; optionally wrap in BusinessException
            throw e;
        }
    }

    public PedidoResponse actualizar(Integer id, ActualizarPedidoRequest request) {
        validarEditable(id);
        depositoClient.validarActivo(request.idDeposito());
        return pedidoWriter.actualizar(id, request);
    }

    public PedidoResponse cancelar(Integer id) {
        return pedidoWriter.cancelar(id);
    }

    public PedidoResponse iniciarRuta(Integer id, Integer idEntrega, Integer codParada,
                                      String claveIdempotencia) {
        return pedidoWriter.iniciarRuta(id, idEntrega, codParada, claveIdempotencia);
    }

    public PedidoResponse confirmarEntrega(Integer id, Integer idEntrega, Integer codParada,
                                           Instant fechaEntrega, String claveIdempotencia) {
        return pedidoWriter.confirmarEntrega(id, idEntrega, codParada, fechaEntrega, claveIdempotencia);
    }

    public ResultadoIntentoPedidoDTO registrarIntentoFallido(Integer id,
                                                              IntentoFallidoRequestDTO request,
                                                              String claveIdempotencia) {
        return pedidoWriter.registrarIntentoFallido(id, request, claveIdempotencia);
    }

    private void validarEditable(Integer id) {
        if (!pedidoRepository.existsById(id)) {
            throw noEncontrado(id);
        }
        String estado = pedidoRepository.findEstadoActualByNroPedido(id).orElse(null);
        if (!"PENDIENTE".equals(estado)) {
            String nombre = estado == null ? "sin estado vigente" : estado;
            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "No se puede modificar el pedido " + id + " porque se encuentra en estado " + nombre + ".");
        }
    }

    @Transactional(readOnly = true)
    public List<PedidoResponse> buscar(String estado, Integer idDeposito) {
        String estadoNormalizado = normalizarEstado(estado);
        if (estadoNormalizado != null && idDeposito != null) {
            return pedidoRepository.findByEstadoActualAndIdDeposito(estadoNormalizado, idDeposito)
                    .stream().map(PedidoService::toResponse).toList();
        }
        if (estadoNormalizado != null) {
            return pedidoRepository.findByEstadoActual(estadoNormalizado)
                    .stream().map(PedidoService::toResponse).toList();
        }
        if (idDeposito != null) {
            return pedidoRepository.findByIdDeposito(idDeposito)
                    .stream().map(PedidoService::toResponse).toList();
        }
        return pedidoRepository.findAll().stream().map(PedidoService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public PedidoResponse buscarPorId(Integer id) {
        return pedidoRepository.findById(id).map(PedidoService::toResponse)
                .orElseThrow(() -> noEncontrado(id));
    }

    @Transactional(readOnly = true)
    public List<HistorialEstadoPedidoResponse> historialEstados(Integer id) {
        if (!pedidoRepository.existsById(id)) {
            throw noEncontrado(id);
        }
        return historicoEstadoPedidoRepository.findByPedido_NroPedidoOrderByFechaInicioAscIdHistoricoEstadoAsc(id).stream()
                .map(historico -> new HistorialEstadoPedidoResponse(
                        historico.getEstado().getNombre(), historico.getFechaInicio(), historico.getFechaFin()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PedidoResumenDTO> buscarPorIds(String ids) {
        List<Integer> solicitados = parsearIds(ids);
        List<Pedido> pedidos = pedidoRepository.findAllById(solicitados);
        if (pedidos.size() != solicitados.size()) {
            List<Integer> encontrados = pedidos.stream().map(Pedido::getNroPedido).toList();
            List<Integer> faltantes = solicitados.stream().filter(id -> !encontrados.contains(id)).toList();
            throw new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.PEDIDOS_NO_ENCONTRADOS,
                    "No existen pedidos registrados para los siguientes IDs: " + faltantes + ".");
        }
        return solicitados.stream()
                .map(id -> pedidos.stream().filter(pedido -> pedido.getNroPedido().equals(id)).findFirst().orElseThrow())
                .map(PedidoService::toResumen)
                .toList();
    }

    @Transactional(readOnly = true)
    public SeguimientoPedidoResponse seguimiento(String token) {
        if (token == null || token.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El token de seguimiento es obligatorio.");
        }
        Pedido pedido = pedidoRepository.findByTokenSeguimiento(token).orElseThrow(
                () -> new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                        "No existe un pedido para el token de seguimiento indicado."));
        return new SeguimientoPedidoResponse(pedido.getNroPedido(), estadoActual(pedido), pedido.getFechaCreacion());
    }

    private String normalizarEstado(String estado) {
        if (estado == null || estado.isBlank()) return null;
        String normalizado = estado.trim().toUpperCase(Locale.ROOT);
        if (!ESTADOS.contains(normalizado)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El estado indicado no es válido.");
        }
        return normalizado;
    }

    private List<Integer> parsearIds(String ids) {
        if (ids == null || ids.isBlank()) throw idsInvalidos();
        List<Integer> parseados = new ArrayList<>();
        try {
            for (String valor : ids.split(",", -1)) {
                int id = Integer.parseInt(valor.trim());
                if (id <= 0 || parseados.contains(id)) throw idsInvalidos();
                parseados.add(id);
            }
        } catch (NumberFormatException exception) {
            throw idsInvalidos();
        }
        return List.copyOf(parseados);
    }

    private BusinessException idsInvalidos() {
        return new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.PARAMETRO_IDS_INVALIDO,
                "El parámetro ids debe contener enteros positivos, sin repetidos y separados por coma.");
    }

    private BusinessException noEncontrado(Integer id) {
        return new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                "No existe el pedido " + id + ".");
    }

    private static PedidoResponse toResponse(Pedido pedido) {
        return new PedidoResponse(pedido.getNroPedido(), pedido.getIdDeposito(), pedido.getDestinatario(),
                pedido.getPeso(), pedido.getVolumen(), pedido.getValorDeclarado(), pedido.getEsFragil(),
                estadoActual(pedido), toDireccion(pedido), pedido.getFechaCreacion(), pedido.getCantIntentosFallidos());
    }

    private static PedidoResumenDTO toResumen(Pedido pedido) {
        return new PedidoResumenDTO(pedido.getNroPedido(), pedido.getIdDeposito(), estadoActual(pedido),
                pedido.getPeso(), pedido.getVolumen(), pedido.getEsFragil(), toDireccion(pedido));
    }

    private static DireccionDTO toDireccion(Pedido pedido) {
        var direccion = pedido.getDireccion();
        return new DireccionDTO(direccion.getIdDireccion(), direccion.getCalle(), direccion.getAltura(),
                direccion.getPiso(), direccion.getDepartamento(), direccion.getBarrio(), direccion.getCiudad(),
                direccion.getProvincia(), direccion.getCodigoPostal(), direccion.getLatitud(), direccion.getLongitud());
    }

    private static String estadoActual(Pedido pedido) {
        return Optional.ofNullable(pedido.getEstadoActual()).map(estado -> estado.getNombre()).orElse(null);
    }
}

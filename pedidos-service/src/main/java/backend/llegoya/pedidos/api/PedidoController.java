package backend.llegoya.pedidos.api;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.commons.dto.ConfirmarEntregaRequestDTO;
import backend.llegoya.commons.dto.InicioRutaRequestDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.pedidos.service.PedidoService;
import backend.llegoya.pedidos.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@Validated
@RequestMapping
@Tag(name = "Pedidos", description = "Alta, consulta y seguimiento de pedidos")
@StandardApiErrors
public class PedidoController {

    private final PedidoService pedidoService;

    public PedidoController(PedidoService pedidoService) {
        this.pedidoService = pedidoService;
    }

    @PostMapping("/pedidos")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Registrar un pedido", description = "Valida el depósito, registra dirección e historial inicial y genera un token aleatorio de seguimiento.")
    public ResponseEntity<PedidoCreadoResponse> crear(@Valid @RequestBody CrearPedidoRequest request) {
        PedidoCreadoResponse creado = pedidoService.crear(request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/pedidos/{id}").buildAndExpand(creado.pedido().nroPedido()).toUri();
        return ResponseEntity.created(location).body(creado);
    }

    @PutMapping("/pedidos/{id}")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Modificar un pedido pendiente", description = "Reemplaza los datos editables y la dirección destino. El depósito debe existir y estar activo.")
    public PedidoResponse actualizar(@PathVariable @Positive Integer id,
                                     @Valid @RequestBody ActualizarPedidoRequest request) {
        return pedidoService.actualizar(id, request);
    }

    @PatchMapping("/pedidos/{id}/cancelacion")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Cancelar un pedido pendiente", description = "Registra CANCELADO en el historial. Rechaza pedidos que ya no están PENDIENTE.")
    public PedidoResponse cancelar(@PathVariable @Positive Integer id) {
        return pedidoService.cancelar(id);
    }

    @PatchMapping("/pedidos/{id}/inicio-ruta")
    @SecurityRequirement(name = "BearerAuth")
    @PreAuthorize("hasRole('INTERNAL_SERVICE')")
    @Operation(summary = "Notificar el inicio de ruta de un pedido")
    public PedidoResponse iniciarRuta(
            @PathVariable @Positive Integer id,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String claveIdempotencia,
            @Valid @RequestBody InicioRutaRequestDTO request) {
        validarComandoInicio(request, claveIdempotencia);
        return pedidoService.iniciarRuta(id, request.idEntrega(), request.codParada(), claveIdempotencia);
    }

    @PatchMapping("/pedidos/{id}/entrega")
    @SecurityRequirement(name = "BearerAuth")
    @PreAuthorize("hasRole('INTERNAL_SERVICE')")
    @Operation(summary = "Confirmar la entrega exitosa de un pedido")
    public PedidoResponse confirmarEntrega(
            @PathVariable @Positive Integer id,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String claveIdempotencia,
            @Valid @RequestBody ConfirmarEntregaRequestDTO request) {
        validarComandoEntrega(request, claveIdempotencia);
        return pedidoService.confirmarEntrega(id, request.idEntrega(), request.codParada(),
                request.fechaEntrega(), claveIdempotencia);
    }

    private void validarComandoInicio(InicioRutaRequestDTO request, String claveIdempotencia) {
        if (request == null || request.idEntrega() == null || request.idEntrega() <= 0
                || request.codParada() == null || request.codParada() <= 0) {
            throw solicitudInternaInvalida("idEntrega y codParada deben ser enteros positivos.");
        }
        validarClaveIdempotencia(claveIdempotencia,
                "parada-" + request.codParada() + "-inicio-ruta");
    }

    private void validarComandoEntrega(ConfirmarEntregaRequestDTO request, String claveIdempotencia) {
        if (request == null || request.idEntrega() == null || request.idEntrega() <= 0
                || request.codParada() == null || request.codParada() <= 0
                || request.fechaEntrega() == null) {
            throw solicitudInternaInvalida("idEntrega, codParada y fechaEntrega son obligatorios.");
        }
        validarClaveIdempotencia(claveIdempotencia,
                "parada-" + request.codParada() + "-entrega");
    }

    private void validarClaveIdempotencia(String recibida, String esperada) {
        if (!esperada.equals(recibida)) {
            throw solicitudInternaInvalida("X-Idempotency-Key no coincide con la parada y operación.");
        }
    }

    private BusinessException solicitudInternaInvalida(String mensaje) {
        return new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, mensaje);
    }

    @PatchMapping("/pedidos/{id}/intento-fallido")
    @SecurityRequirement(name = "BearerAuth")
    @PreAuthorize("hasRole('INTERNAL_SERVICE')")
    @Operation(summary = "Registrar un intento de entrega fallido",
            description = "Incrementa idempotentemente los intentos y devuelve a PENDIENTE o DEVUELTO al tercer fallo.")
    public ResultadoIntentoPedidoDTO registrarIntentoFallido(
            @PathVariable @Positive Integer id,
            @RequestHeader(value = "X-Idempotency-Key", required = false) String claveIdempotencia,
            @Valid @RequestBody IntentoFallidoRequestDTO request) {
        if (claveIdempotencia == null || claveIdempotencia.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El header X-Idempotency-Key es obligatorio.");
        }
        return pedidoService.registrarIntentoFallido(id, request, claveIdempotencia);
    }

    @GetMapping(value = "/pedidos", params = "ids")
    @SecurityRequirement(name = "BearerAuth")
    @PreAuthorize("hasRole('INTERNAL_SERVICE')")
    @Operation(summary = "Consultar lote de pedidos")
    public List<PedidoResumenDTO> buscarPorIds(@RequestParam String ids,
                                               @RequestParam(required = false) String estado,
                                               @RequestParam(required = false) @Positive Integer idDeposito) {
        if (estado != null || idDeposito != null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.PARAMETRO_IDS_INVALIDO,
                    "El parametro ids no se puede combinar con los filtros estado o idDeposito.");
        }
        return pedidoService.buscarPorIds(ids);
    }

    @GetMapping(value = "/pedidos", params = "!ids")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Consultar pedidos", description = "Permite filtrar por estado y/o deposito.")
    public ResponseEntity<?> buscar(@RequestParam(required = false) String estado,
                                    @RequestParam(required = false) @Positive Integer idDeposito) {
        return ResponseEntity.ok(pedidoService.buscar(estado, idDeposito));
    }

    @GetMapping("/pedidos/{id}/historial-estados")
    @SecurityRequirement(name = "BearerAuth")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    @Operation(summary = "Consultar el historial de estados de un pedido",
            description = "Devuelve estados y fechas en orden cronologico, sin datos personales del destinatario.")
    public List<HistorialEstadoPedidoResponse> historialEstados(@PathVariable @Positive Integer id) {
        return pedidoService.historialEstados(id);
    }

    @GetMapping("/pedidos/{id}")
    @SecurityRequirement(name = "BearerAuth")
    @Operation(summary = "Consultar un pedido por número")
    public PedidoResponse buscarPorId(@PathVariable @Positive Integer id) {
        return pedidoService.buscarPorId(id);
    }

    @GetMapping("/seguimiento/{token}")
    @Operation(summary = "Consultar el estado público de un pedido", description = "Requiere el token impredecible entregado al crear el pedido.")
    public SeguimientoPedidoResponse seguimiento(@PathVariable String token) {
        return pedidoService.seguimiento(token);
    }
}

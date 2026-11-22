package backend.llegoya.pedidos.api;

import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.pedidos.service.PedidoService;
import io.swagger.v3.oas.annotations.Operation;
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
public class PedidoController {

    private final PedidoService pedidoService;

    public PedidoController(PedidoService pedidoService) {
        this.pedidoService = pedidoService;
    }

    @PostMapping("/pedidos")
    @Operation(summary = "Registrar un pedido", description = "Valida el depósito, registra dirección e historial inicial y genera un token aleatorio de seguimiento.")
    public ResponseEntity<PedidoCreadoResponse> crear(@Valid @RequestBody CrearPedidoRequest request) {
        PedidoCreadoResponse creado = pedidoService.crear(request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/pedidos/{id}").buildAndExpand(creado.pedido().nroPedido()).toUri();
        return ResponseEntity.created(location).body(creado);
    }

    @PutMapping("/pedidos/{id}")
    @Operation(summary = "Modificar un pedido pendiente", description = "Reemplaza los datos editables y la dirección destino. El depósito debe existir y estar activo.")
    public PedidoResponse actualizar(@PathVariable @Positive Integer id,
                                     @Valid @RequestBody ActualizarPedidoRequest request) {
        return pedidoService.actualizar(id, request);
    }

    @PatchMapping("/pedidos/{id}/cancelacion")
    @Operation(summary = "Cancelar un pedido pendiente", description = "Registra CANCELADO en el historial. Rechaza pedidos que ya no están PENDIENTE.")
    public PedidoResponse cancelar(@PathVariable @Positive Integer id) {
        return pedidoService.cancelar(id);
    }

    @PatchMapping("/pedidos/{id}/intento-fallido")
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

    @GetMapping("/pedidos")
    @Operation(summary = "Consultar pedidos", description = "Permite filtrar por estado y/o depósito. La variante ids se reserva para consultas internas por lote.")
    public ResponseEntity<?> buscar(@RequestParam(required = false) String estado,
                                    @RequestParam(required = false) @Positive Integer idDeposito,
                                    @RequestParam(required = false) String ids) {
        if (ids != null) {
            if (estado != null || idDeposito != null) {
                throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.PARAMETRO_IDS_INVALIDO,
                        "El parámetro ids no se puede combinar con los filtros estado o idDeposito.");
            }
            List<PedidoResumenDTO> pedidos = pedidoService.buscarPorIds(ids);
            return ResponseEntity.ok(pedidos);
        }
        return ResponseEntity.ok(pedidoService.buscar(estado, idDeposito));
    }

    @GetMapping("/pedidos/{id}")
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

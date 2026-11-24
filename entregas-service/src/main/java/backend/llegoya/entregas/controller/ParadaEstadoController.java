package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.RegistrarFalloParadaRequest;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.service.ParadaEstadoService;
import backend.llegoya.entregas.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
@RequestMapping("/paradas")
@Tag(name = "Paradas", description = "Registro de resultados de entrega")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class ParadaEstadoController {
    private final ParadaEstadoService paradaEstadoService;

    public ParadaEstadoController(ParadaEstadoService paradaEstadoService) {
        this.paradaEstadoService = paradaEstadoService;
    }

    @PatchMapping("/{id}/entrega")
    @PreAuthorize("hasAnyRole('REPARTIDOR', 'OPERADOR_LOGISTICO')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Registrar una entrega exitosa", description = "Confirma el pedido en pedidos-service y marca la parada como entregada de forma idempotente.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Entrega exitosa registrada o reintento idempotente"),
            @ApiResponse(responseCode = "404", description = "Parada o pedido inexistente"),
            @ApiResponse(responseCode = "409", description = "Estado incompatible con una entrega exitosa"),
            @ApiResponse(responseCode = "503", description = "No se pudo confirmar la entrega en pedidos-service")
    })
    public ParadaConsultaDTO registrarEntrega(@PathVariable Integer id) {
        return paradaEstadoService.registrarEntrega(id);
    }

    @PatchMapping("/{id}/fallo")
    @PreAuthorize("hasAnyRole('REPARTIDOR', 'OPERADOR_LOGISTICO')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Registrar un intento fallido", description = "Persiste la intención, notifica idempotentemente a pedidos-service y confirma la parada tras recibir éxito.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Intento fallido registrado o reintento idempotente"),
            @ApiResponse(responseCode = "400", description = "El motivo es obligatorio y admite hasta 1000 caracteres"),
            @ApiResponse(responseCode = "404", description = "Parada o pedido inexistente"),
            @ApiResponse(responseCode = "409", description = "Estado incompatible con el intento fallido"),
            @ApiResponse(responseCode = "503", description = "No se pudo confirmar el fallo en pedidos-service")
    })
    public ParadaConsultaDTO registrarFallo(@PathVariable Integer id,
                                            @Valid @RequestBody RegistrarFalloParadaRequest request) {
        return paradaEstadoService.registrarFallo(id, request.motivo());
    }
}

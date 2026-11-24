package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.CierreEntregaRequestDTO;
import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.service.EntregaEstadoService;
import backend.llegoya.entregas.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/entregas")
@Tag(name = "Entregas", description = "Transiciones del ciclo de vida de entregas")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class EntregaEstadoController {
    private final EntregaEstadoService entregaEstadoService;

    public EntregaEstadoController(EntregaEstadoService entregaEstadoService) {
        this.entregaEstadoService = entregaEstadoService;
    }

    @PatchMapping("/{id}/inicio")
    @PreAuthorize("hasRole('REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Iniciar una entrega", description = "Inicia el recorrido y notifica a pedidos-service para pasar los pedidos a EN_RUTA.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Entrega iniciada"),
            @ApiResponse(responseCode = "404", description = "Entrega inexistente"),
            @ApiResponse(responseCode = "409", description = "Estado incompatible"),
            @ApiResponse(responseCode = "503", description = "No se pudo notificar a pedidos-service")
    })
    public void iniciar(@PathVariable Integer id) {
        entregaEstadoService.iniciar(id);
    }

    @PatchMapping("/{id}/cierre")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    @Operation(summary = "Cerrar una entrega", description = "Finaliza una entrega con todas sus paradas resueltas. "
            + "El cuerpo es opcional: requiereMantenimiento=true deriva el vehículo a mantenimiento; "
            + "false o null lo deja DISPONIBLE.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Entrega finalizada"),
            @ApiResponse(responseCode = "404", description = "Entrega inexistente"),
            @ApiResponse(responseCode = "409", description = "Estado o paradas incompatibles con el cierre")
    })
    public EntregaDetalleDTO finalizar(@PathVariable Integer id,
                                       @RequestBody(required = false) CierreEntregaRequestDTO request) {
        return entregaEstadoService.cerrar(id, request == null ? null : request.requiereMantenimiento());
    }
}

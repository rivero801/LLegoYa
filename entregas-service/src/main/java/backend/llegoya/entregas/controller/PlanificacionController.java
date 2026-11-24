package backend.llegoya.entregas.controller;

import backend.llegoya.commons.dto.EntregaPlanificadaResponseDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.entregas.service.PlanificacionService;
import backend.llegoya.entregas.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/entregas")
@Tag(name = "Planificación", description = "Validación de pedidos y planificación de recorridos")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class PlanificacionController {
    private final PlanificacionService planificacion;

    public PlanificacionController(PlanificacionService planificacion) {
        this.planificacion = planificacion;
    }

    @PostMapping
    @Operation(summary = "Planificar una entrega")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public EntregaPlanificadaResponseDTO planificar(@RequestBody PlanificarEntregaRequestDTO solicitud) {
        return planificacion.planificar(solicitud);
    }
}

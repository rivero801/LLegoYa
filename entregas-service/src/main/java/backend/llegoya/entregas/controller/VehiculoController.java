package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.ActualizarVehiculoRequest;
import backend.llegoya.entregas.dto.CambiarEstadoVehiculoRequest;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.service.VehiculoService;
import backend.llegoya.entregas.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/vehiculos")
@Tag(name = "Vehículos", description = "Administración de vehículos y disponibilidad")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class VehiculoController {
    private final VehiculoService vehiculoService;

    public VehiculoController(VehiculoService vehiculoService) {
        this.vehiculoService = vehiculoService;
    }

    @PostMapping
    @Operation(summary = "Registrar un vehículo")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO crear(@Valid @RequestBody CrearVehiculoRequest request) {
        return vehiculoService.crear(request);
    }

    @GetMapping
    @Operation(summary = "Listar vehículos")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public List<VehiculoDTO> listar(@RequestParam(required = false) String estado,
                                    @RequestParam(required = false) Integer depositoId) {
        return vehiculoService.listar(estado, depositoId);
    }

    @GetMapping("/{matricula}")
    @Operation(summary = "Consultar un vehículo por matrícula")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO obtener(@PathVariable String matricula) {
        return vehiculoService.obtener(matricula);
    }

    @PutMapping("/{matricula}")
    @Operation(summary = "Actualizar un vehículo")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO actualizar(@PathVariable String matricula,
                                  @Valid @RequestBody ActualizarVehiculoRequest request) {
        return vehiculoService.actualizar(matricula, request);
    }

    @PatchMapping("/{matricula}/disponibilidad")
    @Operation(summary = "Cambiar disponibilidad de un vehículo")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO cambiarDisponibilidad(@PathVariable String matricula,
                                             @Valid @RequestBody CambiarEstadoVehiculoRequest request) {
        return vehiculoService.cambiarEstado(matricula, request.estado());
    }

    @PatchMapping("/{matricula}/baja")
    @Operation(summary = "Dar de baja un vehículo")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO darDeBaja(@PathVariable String matricula) {
        return vehiculoService.darDeBaja(matricula);
    }
}

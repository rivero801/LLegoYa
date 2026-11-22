package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.ActualizarVehiculoRequest;
import backend.llegoya.entregas.dto.CambiarEstadoVehiculoRequest;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.service.VehiculoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/vehiculos")
public class VehiculoController {
    private final VehiculoService vehiculoService;

    public VehiculoController(VehiculoService vehiculoService) {
        this.vehiculoService = vehiculoService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO crear(@Valid @RequestBody CrearVehiculoRequest request) {
        return vehiculoService.crear(request);
    }

    @GetMapping
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public List<VehiculoDTO> listar(@RequestParam(required = false) String estado,
                                    @RequestParam(required = false) Integer depositoId) {
        return vehiculoService.listar(estado, depositoId);
    }

    @GetMapping("/{matricula}")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO obtener(@PathVariable String matricula) {
        return vehiculoService.obtener(matricula);
    }

    @PutMapping("/{matricula}")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO actualizar(@PathVariable String matricula,
                                  @Valid @RequestBody ActualizarVehiculoRequest request) {
        return vehiculoService.actualizar(matricula, request);
    }

    @PatchMapping("/{matricula}/disponibilidad")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO cambiarDisponibilidad(@PathVariable String matricula,
                                             @Valid @RequestBody CambiarEstadoVehiculoRequest request) {
        return vehiculoService.cambiarEstado(matricula, request.estado());
    }

    @PatchMapping("/{matricula}/baja")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public VehiculoDTO darDeBaja(@PathVariable String matricula) {
        return vehiculoService.cambiarEstado(matricula, EstadoVehiculo.DE_BAJA);
    }
}

package backend.llegoya.entregas.controller;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.entregas.dto.ActualizarDepositoRequest;
import backend.llegoya.entregas.dto.CambiarEstadoDepositoRequest;
import backend.llegoya.entregas.dto.CrearDepositoRequest;
import backend.llegoya.entregas.service.DepositoService;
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
@RequestMapping("/depositos")
@Tag(name = "Depósitos", description = "Administración de depósitos y domicilios")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class DepositoController {
    private final DepositoService depositoService;

    public DepositoController(DepositoService depositoService) {
        this.depositoService = depositoService;
    }

    @PostMapping
    @Operation(summary = "Crear un depósito")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO crear(@Valid @RequestBody CrearDepositoRequest request) {
        return depositoService.crear(request);
    }

    @GetMapping
    @Operation(summary = "Listar depósitos")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public List<DepositoDTO> listar(@RequestParam(defaultValue = "false") boolean incluirInactivos) {
        return depositoService.listar(incluirInactivos);
    }

    @GetMapping("/{idDeposito}")
    @Operation(summary = "Consultar un depósito")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'INTERNAL_SERVICE')")
    public DepositoDTO obtener(@PathVariable Integer idDeposito) {
        return depositoService.obtener(idDeposito);
    }

    @PutMapping("/{idDeposito}")
    @Operation(summary = "Actualizar un depósito")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO actualizar(@PathVariable Integer idDeposito,
                                  @Valid @RequestBody ActualizarDepositoRequest request) {
        return depositoService.actualizar(idDeposito, request);
    }

    @PatchMapping("/{idDeposito}/baja")
    @Operation(summary = "Cambiar la actividad de un depósito")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO cambiarEstado(@PathVariable Integer idDeposito,
                                     @Valid @RequestBody CambiarEstadoDepositoRequest request) {
        return depositoService.cambiarEstado(idDeposito, request.activo());
    }
}

package backend.llegoya.entregas.controller;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.entregas.dto.ActualizarDepositoRequest;
import backend.llegoya.entregas.dto.CambiarEstadoDepositoRequest;
import backend.llegoya.entregas.dto.CrearDepositoRequest;
import backend.llegoya.entregas.service.DepositoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/depositos")
public class DepositoController {
    private final DepositoService depositoService;

    public DepositoController(DepositoService depositoService) {
        this.depositoService = depositoService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO crear(@Valid @RequestBody CrearDepositoRequest request) {
        return depositoService.crear(request);
    }

    @GetMapping
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public List<DepositoDTO> listar(@RequestParam(defaultValue = "false") boolean incluirInactivos) {
        return depositoService.listar(incluirInactivos);
    }

    @GetMapping("/{idDeposito}")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'INTERNAL_SERVICE')")
    public DepositoDTO obtener(@PathVariable Integer idDeposito) {
        return depositoService.obtener(idDeposito);
    }

    @PutMapping("/{idDeposito}")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO actualizar(@PathVariable Integer idDeposito,
                                  @Valid @RequestBody ActualizarDepositoRequest request) {
        return depositoService.actualizar(idDeposito, request);
    }

    @PatchMapping("/{idDeposito}/baja")
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public DepositoDTO cambiarEstado(@PathVariable Integer idDeposito,
                                     @Valid @RequestBody CambiarEstadoDepositoRequest request) {
        return depositoService.cambiarEstado(idDeposito, request.activo());
    }
}

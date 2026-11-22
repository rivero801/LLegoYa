package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.service.EntregaEstadoService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;

@RestController
@RequestMapping("/entregas")
public class EntregaEstadoController {
    private final EntregaEstadoService entregaEstadoService;

    public EntregaEstadoController(EntregaEstadoService entregaEstadoService) {
        this.entregaEstadoService = entregaEstadoService;
    }

    @PatchMapping("/{id}/inicio")
    @PreAuthorize("hasRole('REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    public void iniciar(@PathVariable Integer id) {
        entregaEstadoService.iniciar(id);
    }

    @PatchMapping("/{id}/cierre")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    public void finalizar(@PathVariable Integer id) {
        entregaEstadoService.finalizar(id);
    }
}

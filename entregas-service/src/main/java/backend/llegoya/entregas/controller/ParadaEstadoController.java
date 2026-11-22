package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.RegistrarFalloParadaRequest;
import backend.llegoya.entregas.service.ParadaEstadoService;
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
public class ParadaEstadoController {
    private final ParadaEstadoService paradaEstadoService;

    public ParadaEstadoController(ParadaEstadoService paradaEstadoService) {
        this.paradaEstadoService = paradaEstadoService;
    }

    @PatchMapping("/{id}/entrega")
    @PreAuthorize("hasRole('REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    public void registrarEntrega(@PathVariable Integer id) {
        paradaEstadoService.registrarEntrega(id);
    }

    @PatchMapping("/{id}/fallo")
    @PreAuthorize("hasRole('REPARTIDOR')")
    @ResponseStatus(HttpStatus.OK)
    public void registrarFallo(@PathVariable Integer id, @Valid @RequestBody RegistrarFalloParadaRequest request) {
        paradaEstadoService.registrarFallo(id, request.motivo());
    }
}

package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.dto.EntregaResumenDTO;
import backend.llegoya.entregas.dto.EntregaRutaDTO;
import backend.llegoya.entregas.dto.ParadaRutaDTO;
import backend.llegoya.entregas.service.EntregaConsultaService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/entregas")
public class EntregaConsultaController {
    private final EntregaConsultaService consultaService;

    public EntregaConsultaController(EntregaConsultaService consultaService) {
        this.consultaService = consultaService;
    }

    @GetMapping
    @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
    public List<EntregaResumenDTO> listar(@RequestParam(required = false) String estado,
                                          @RequestParam(required = false) Integer depositoId,
                                          @RequestParam(required = false) String matricula) {
        return consultaService.listar(estado, depositoId, matricula);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public EntregaDetalleDTO obtener(@PathVariable Integer id) {
        return consultaService.obtener(id);
    }

    @GetMapping("/{id}/ruta")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public EntregaRutaDTO ruta(@PathVariable Integer id) {
        return consultaService.ruta(id);
    }

    @GetMapping("/{id}/paradas")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public List<ParadaRutaDTO> paradas(@PathVariable Integer id) {
        return consultaService.paradas(id);
    }
}

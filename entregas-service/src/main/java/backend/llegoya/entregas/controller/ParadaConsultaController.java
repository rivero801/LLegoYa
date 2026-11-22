package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.service.ParadaConsultaService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/paradas")
public class ParadaConsultaController {
    private final ParadaConsultaService consultaService;

    public ParadaConsultaController(ParadaConsultaService consultaService) {
        this.consultaService = consultaService;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public List<ParadaConsultaDTO> listar(@RequestParam(required = false) Integer entregaId,
                                          @RequestParam(required = false) String estado,
                                          @RequestParam(required = false) Integer nroPedido) {
        return consultaService.listar(entregaId, estado, nroPedido);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public ParadaConsultaDTO obtener(@PathVariable Integer id) {
        return consultaService.obtener(id);
    }
}

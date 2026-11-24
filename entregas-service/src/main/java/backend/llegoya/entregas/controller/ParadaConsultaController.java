package backend.llegoya.entregas.controller;

import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.service.ParadaConsultaService;
import backend.llegoya.entregas.openapi.StandardApiErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/paradas")
@Tag(name = "Paradas", description = "Consultas de paradas de entrega")
@SecurityRequirement(name = "BearerAuth")
@StandardApiErrors
public class ParadaConsultaController {
    private final ParadaConsultaService consultaService;

    public ParadaConsultaController(ParadaConsultaService consultaService) {
        this.consultaService = consultaService;
    }

    @GetMapping
    @Operation(summary = "Listar paradas")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public List<ParadaConsultaDTO> listar(@RequestParam(required = false) Integer entregaId,
                                          @RequestParam(required = false) String estado,
                                          @RequestParam(required = false) Integer nroPedido) {
        return consultaService.listar(entregaId, estado, nroPedido);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Consultar una parada")
    @PreAuthorize("hasAnyRole('OPERADOR_LOGISTICO', 'REPARTIDOR')")
    public ParadaConsultaDTO obtener(@PathVariable Integer id) {
        return consultaService.obtener(id);
    }
}

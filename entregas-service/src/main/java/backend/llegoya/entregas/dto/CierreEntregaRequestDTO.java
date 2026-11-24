package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Opciones para cerrar una entrega.")
public record CierreEntregaRequestDTO(Boolean requiereMantenimiento) {
}

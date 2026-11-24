package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Motivo del intento de entrega fallido.")
public record RegistrarFalloParadaRequest(@NotBlank String motivo) {}

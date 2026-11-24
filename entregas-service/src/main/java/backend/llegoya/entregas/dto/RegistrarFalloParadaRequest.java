package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "Motivo del intento de entrega fallido.")
public record RegistrarFalloParadaRequest(@NotBlank @Size(max = 1000) String motivo) {}

package backend.llegoya.entregas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegistrarFalloParadaRequest(@NotBlank @Size(max = 1000) String motivo) {}

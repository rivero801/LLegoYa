package backend.llegoya.entregas.dto;

import jakarta.validation.constraints.NotBlank;

public record RegistrarFalloParadaRequest(@NotBlank String motivo) {}

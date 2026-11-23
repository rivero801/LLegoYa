package backend.llegoya.entregas.dto;

import jakarta.validation.constraints.NotNull;

public record CambiarEstadoDepositoRequest(@NotNull Boolean activo) {}

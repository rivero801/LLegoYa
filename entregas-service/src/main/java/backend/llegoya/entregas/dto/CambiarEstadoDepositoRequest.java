package backend.llegoya.entregas.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Actividad solicitada para el depósito.")
public record CambiarEstadoDepositoRequest(@NotNull Boolean activo) {}

package backend.llegoya.entregas.dto;

import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

@Schema(description = "Estado de disponibilidad solicitado para el vehículo.")
public record CambiarEstadoVehiculoRequest(@NotNull EstadoVehiculo estado) {}

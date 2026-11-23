package backend.llegoya.entregas.dto;

import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import jakarta.validation.constraints.NotNull;

public record CambiarEstadoVehiculoRequest(@NotNull EstadoVehiculo estado) {}

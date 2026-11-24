package backend.llegoya.entregas.dto;

import java.time.LocalDateTime;

public record ParadaRutaDTO(
        Integer codParada,
        Integer orden,
        Integer nroPedido,
        Integer idDireccion,
        String estado,
        Double distanciaTramoMetros,
        Double duracionTramoSegundos,
        LocalDateTime fechaResolucion,
        String motivoFallo
) {}

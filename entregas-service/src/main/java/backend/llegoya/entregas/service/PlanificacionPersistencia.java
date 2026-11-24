package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.EntregaPlanificadaResponseDTO;
import backend.llegoya.commons.dto.ParadaPlanificadaDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import backend.llegoya.entregas.routing.RutaPlanificada;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class PlanificacionPersistencia {
    private final EntregaRepository entregas;
    private final EstadoRepository estados;
    private final VehiculoRepository vehiculos;

    PlanificacionPersistencia(EntregaRepository entregas, EstadoRepository estados, VehiculoRepository vehiculos) {
        this.entregas = entregas;
        this.estados = estados;
        this.vehiculos = vehiculos;
    }

    @Transactional
    public EntregaPlanificadaResponseDTO crear(String matricula, Integer idDeposito, RutaPlanificada ruta,
                                               List<PlanificacionService.Destino> destinos) {
        var vehiculo = vehiculos.findByCodMatriculaForUpdate(matricula)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El vehículo " + matricula + " no existe."));
        if (!EstadoVehiculo.DISPONIBLE.name().equals(vehiculo.getEstado().getNombre())
                || entregas.existsByVehiculoInEntregaActiva(matricula)) {
            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "El vehículo " + matricula + " ya no está disponible para asignación.");
        }
        if (vehiculo.getDeposito() == null
                || !idDeposito.equals(vehiculo.getDeposito().getIdDeposito())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "El vehículo " + matricula + " ya no pertenece al depósito de planificación.");
        }

        Estado planificado = estado(EstadoEntrega.PLANIFICADO.name(), "ENTREGA");
        Estado pendiente = estado(EstadoParada.PENDIENTE.name(), "PARADA");
        Instant fecha = Instant.now().truncatedTo(ChronoUnit.MICROS);

        var entrega = new Entrega(vehiculo, null, null);
        entrega.setDistanciaMetros(ruta.distanciaMetros());
        entrega.setDuracionSegundos(ruta.duracionSegundos());
        entrega.addHistorico(new HistoricoEstadoEntrega(entrega, planificado,
                LocalDateTime.ofInstant(fecha, ZoneId.systemDefault()), null));
        for (int i = 0; i < destinos.size(); i++) {
            var destino = destinos.get(i);
            var parada = new Parada(entrega, destino.nroPedido(), destino.direccion().idDireccion(), pendiente, i + 1);
            if (!ruta.tramos().isEmpty()) {
                var tramo = ruta.tramos().get(i);
                parada.setDistanciaTramoMetros(tramo.distanciaMetros());
                parada.setDuracionTramoSegundos(tramo.duracionSegundos());
            }
            entrega.addParada(parada);
        }
        entregas.saveAndFlush(entrega);

        var paradas = IntStream.range(0, destinos.size()).mapToObj(i -> {
            Parada parada = entrega.getParadas().get(i);
            return new ParadaPlanificadaDTO(parada.getCodParada(), parada.getNroPedido(), parada.getOrden(),
                    pendiente.getNombre(), destinos.get(i).direccion());
        }).toList();
        return new EntregaPlanificadaResponseDTO(entrega.getIdEntrega(), idDeposito, matricula,
                planificado.getNombre(), fecha, paradas);
    }

    private Estado estado(String nombre, String ambito) {
        return estados.findByNombreAndAmbito(nombre, ambito)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado " + nombre + "."));
    }
}

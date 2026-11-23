package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Transactional
public class EntregaEstadoService {
    private static final String AMBITO_ENTREGA = "ENTREGA";
    private static final String AMBITO_VEHICULO = "VEHICULO";

    private final EntregaRepository entregaRepository;
    private final HistoricoEstadoEntregaRepository historicoRepository;
    private final EstadoRepository estadoRepository;
    private final ParadaRepository paradaRepository;
    private final VehiculoRepository vehiculoRepository;

    public EntregaEstadoService(EntregaRepository entregaRepository,
                                HistoricoEstadoEntregaRepository historicoRepository,
                                EstadoRepository estadoRepository,
                                ParadaRepository paradaRepository,
                                VehiculoRepository vehiculoRepository) {
        this.entregaRepository = entregaRepository;
        this.historicoRepository = historicoRepository;
        this.estadoRepository = estadoRepository;
        this.paradaRepository = paradaRepository;
        this.vehiculoRepository = vehiculoRepository;
    }

    public Entrega iniciar(Integer idEntrega) {
        Entrega entrega = buscar(idEntrega);
        HistoricoEstadoEntrega vigente = buscarEstadoVigente(idEntrega);
        if (!EstadoEntrega.PLANIFICADO.name().equals(vigente.getEstado().getNombre())) {
            throw transicionInvalida("Solo se puede iniciar una entrega en estado PLANIFICADO.");
        }
        if (!EstadoVehiculo.DISPONIBLE.name().equals(entrega.getVehiculo().getEstado().getNombre())) {
            throw transicionInvalida("El vehículo asignado no está DISPONIBLE.");
        }

        LocalDateTime ahora = LocalDateTime.now();
        cambiarHistorial(entrega, vigente, EstadoEntrega.EN_CURSO, ahora);
        entrega.setFechaInicio(ahora);
        entrega.setFechaFin(null);
        entrega.getVehiculo().setEstado(buscarEstado(EstadoVehiculo.EN_VIAJE.name(), AMBITO_VEHICULO));
        vehiculoRepository.save(entrega.getVehiculo());
        entregaRepository.save(entrega);
        return entrega;
    }

    public Entrega finalizar(Integer idEntrega) {
        Entrega entrega = buscar(idEntrega);
        HistoricoEstadoEntrega vigente = buscarEstadoVigente(idEntrega);
        if (!EstadoEntrega.EN_CURSO.name().equals(vigente.getEstado().getNombre())) {
            throw transicionInvalida("Solo se puede finalizar una entrega en estado EN_CURSO.");
        }
        if (paradaRepository.countByEntregaIdAndEstadoNombre(idEntrega, "PENDIENTE") > 0) {
            throw transicionInvalida("No se puede finalizar la entrega porque tiene paradas pendientes.");
        }

        LocalDateTime ahora = LocalDateTime.now();
        cambiarHistorial(entrega, vigente, EstadoEntrega.FINALIZADO, ahora);
        entrega.setFechaFin(ahora);
        entrega.getVehiculo().setEstado(buscarEstado(EstadoVehiculo.DISPONIBLE.name(), AMBITO_VEHICULO));
        vehiculoRepository.save(entrega.getVehiculo());
        entregaRepository.save(entrega);
        return entrega;
    }

    private void cambiarHistorial(Entrega entrega, HistoricoEstadoEntrega vigente,
                                  EstadoEntrega destino, LocalDateTime ahora) {
        vigente.setFechaFin(ahora);
        historicoRepository.save(vigente);
        HistoricoEstadoEntrega nuevo = new HistoricoEstadoEntrega(entrega,
                buscarEstado(destino.name(), AMBITO_ENTREGA), ahora, null);
        entrega.addHistorico(nuevo);
        historicoRepository.save(nuevo);
    }

    private Entrega buscar(Integer idEntrega) {
        return entregaRepository.findById(idEntrega)
                .orElseThrow(() -> new ResourceNotFoundException("La entrega " + idEntrega + " no existe."));
    }

    private HistoricoEstadoEntrega buscarEstadoVigente(Integer idEntrega) {
        return historicoRepository.findByEntrega_IdEntregaAndFechaFinIsNull(idEntrega)
                .orElseThrow(() -> transicionInvalida("La entrega no tiene un estado vigente."));
    }

    private Estado buscarEstado(String nombre, String ambito) {
        return estadoRepository.findByNombreAndAmbito(nombre, ambito)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado " + nombre + "."));
    }

    private static BusinessException transicionInvalida(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }
}

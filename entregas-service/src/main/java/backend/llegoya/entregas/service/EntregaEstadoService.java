package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.dto.EntregaDetalleDTO;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.pedidos.NotificadorInicioRutaPedidos;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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
    private final ReservaActivaRepository reservas;
    private final ConsultaEntregaMapper consultaEntregaMapper;
    private final ComandoPendienteTransacciones comandos;
    private final ProcesadorComandosPedidos procesador;
    private final NotificadorInicioRutaPedidos notificadorCompatible;

    @org.springframework.beans.factory.annotation.Autowired
    public EntregaEstadoService(EntregaRepository entregaRepository,
                                HistoricoEstadoEntregaRepository historicoRepository,
                                EstadoRepository estadoRepository,
                                ParadaRepository paradaRepository,
                                VehiculoRepository vehiculoRepository,
                                ReservaActivaRepository reservas,
                                ConsultaEntregaMapper consultaEntregaMapper,
                                ComandoPendienteTransacciones comandos,
                                ProcesadorComandosPedidos procesador) {
        this.entregaRepository = entregaRepository;
        this.historicoRepository = historicoRepository;
        this.estadoRepository = estadoRepository;
        this.paradaRepository = paradaRepository;
        this.vehiculoRepository = vehiculoRepository;
        this.reservas = reservas;
        this.consultaEntregaMapper = consultaEntregaMapper;
        this.comandos = comandos;
        this.procesador = procesador;
        this.notificadorCompatible = null;
    }

    /** Conserva el constructor público usado por clientes unitarios anteriores a T35. */
    @Deprecated
    public EntregaEstadoService(EntregaRepository entregaRepository,
                                HistoricoEstadoEntregaRepository historicoRepository,
                                EstadoRepository estadoRepository,
                                ParadaRepository paradaRepository,
                                VehiculoRepository vehiculoRepository,
                                ReservaActivaRepository reservas,
                                ConsultaEntregaMapper consultaEntregaMapper,
                                NotificadorInicioRutaPedidos notificadorCompatible) {
        this.entregaRepository = entregaRepository;
        this.historicoRepository = historicoRepository;
        this.estadoRepository = estadoRepository;
        this.paradaRepository = paradaRepository;
        this.vehiculoRepository = vehiculoRepository;
        this.reservas = reservas;
        this.consultaEntregaMapper = consultaEntregaMapper;
        this.comandos = null;
        this.procesador = null;
        this.notificadorCompatible = notificadorCompatible;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Entrega iniciar(Integer idEntrega) {
        if (notificadorCompatible != null) {
            return iniciarCompatible(idEntrega);
        }
        for (String clave : comandos.prepararInicio(idEntrega)) {
            procesador.enviarEnSolicitud(clave);
        }
        return comandos.entregaIniciada(idEntrega);
    }

    private Entrega iniciarCompatible(Integer idEntrega) {
        Entrega entrega = buscar(idEntrega);
        HistoricoEstadoEntrega vigente = buscarEstadoVigente(idEntrega);
        exigirPlanificada(vigente);
        if (!EstadoVehiculo.DISPONIBLE.name().equals(entrega.getVehiculo().getEstado().getNombre())) {
            throw transicionInvalida("El vehículo asignado no está DISPONIBLE.");
        }
        Estado estadoEnCurso = buscarEstado(EstadoEntrega.EN_CURSO.name(), AMBITO_ENTREGA);
        Estado estadoEnViaje = buscarEstado(EstadoVehiculo.EN_VIAJE.name(), AMBITO_VEHICULO);
        for (var parada : paradaRepository.findByEntrega_IdEntregaOrderByOrdenAsc(idEntrega)) {
            notificadorCompatible.iniciarRuta(parada.getNroPedido(), idEntrega, parada.getCodParada());
        }
        Vehiculo vehiculo = bloquearVehiculo(entrega);
        vigente = buscarEstadoVigente(idEntrega);
        exigirPlanificada(vigente);
        LocalDateTime ahora = LocalDateTime.now();
        cambiarHistorial(entrega, vigente, estadoEnCurso, ahora);
        entrega.setFechaInicio(ahora);
        entrega.setFechaFin(null);
        vehiculo.setEstado(estadoEnViaje);
        vehiculoRepository.save(vehiculo);
        entregaRepository.save(entrega);
        return entrega;
    }

    public Entrega finalizar(Integer idEntrega) {
        return finalizar(idEntrega, false);
    }

    public EntregaDetalleDTO cerrar(Integer idEntrega, Boolean requiereMantenimiento) {
        Entrega finalizada = finalizar(idEntrega, Boolean.TRUE.equals(requiereMantenimiento));
        return consultaEntregaMapper.toDetalle(finalizada);
    }

    private Entrega finalizar(Integer idEntrega, boolean requiereMantenimiento) {
        Entrega entrega = buscar(idEntrega);
        if (entrega.getVehiculo() == null) {
            throw transicionInvalida("No se puede finalizar la entrega porque no tiene un vehículo asignado.");
        }
        Vehiculo vehiculo = bloquearVehiculo(entrega);
        HistoricoEstadoEntrega vigente = buscarEstadoVigente(idEntrega);
        if (!EstadoEntrega.EN_CURSO.name().equals(vigente.getEstado().getNombre())) {
            throw transicionInvalida("Solo se puede finalizar una entrega en estado EN_CURSO.");
        }
        if (vehiculo.getEstado() == null
                || !EstadoVehiculo.EN_VIAJE.name().equals(vehiculo.getEstado().getNombre())) {
            throw transicionInvalida("Solo se puede finalizar la entrega si el vehículo está EN_VIAJE.");
        }
        var paradas = paradaRepository.findByEntrega_IdEntregaOrderByOrdenAsc(idEntrega);
        if (paradas.isEmpty()) {
            throw transicionInvalida("No se puede finalizar la entrega porque no tiene paradas asociadas.");
        }
        boolean hayParadasSinResolver = paradas.stream().anyMatch(parada -> {
            try {
                return !EstadoParada.valueOf(parada.getEstado().getNombre()).esFinal();
            } catch (IllegalArgumentException | NullPointerException exception) {
                return true;
            }
        });
        if (hayParadasSinResolver) {
            throw transicionInvalida("No se puede finalizar la entrega porque tiene paradas pendientes o sin resolver.");
        }

        Estado estadoFinalizado = buscarEstado(EstadoEntrega.FINALIZADO.name(), AMBITO_ENTREGA);
        String nombreEstadoVehiculo = requiereMantenimiento
                ? EstadoVehiculo.EN_MANTENIMIENTO.name() : EstadoVehiculo.DISPONIBLE.name();
        Estado estadoVehiculoDestino = buscarEstado(nombreEstadoVehiculo, AMBITO_VEHICULO);

        LocalDateTime ahora = LocalDateTime.now();
        cambiarHistorial(entrega, vigente, estadoFinalizado, ahora);
        entrega.setFechaFin(ahora);
        vehiculo.setEstado(estadoVehiculoDestino);
        vehiculoRepository.save(vehiculo);
        entregaRepository.save(entrega);
        reservas.liberarPorEntrega(idEntrega);
        return entrega;
    }

    private void cambiarHistorial(Entrega entrega, HistoricoEstadoEntrega vigente,
                                  Estado estadoDestino, LocalDateTime ahora) {
        vigente.setFechaFin(ahora);
        historicoRepository.save(vigente);
        HistoricoEstadoEntrega nuevo = new HistoricoEstadoEntrega(entrega, estadoDestino, ahora, null);
        entrega.addHistorico(nuevo);
        historicoRepository.save(nuevo);
    }

    private Entrega buscar(Integer idEntrega) {
        return entregaRepository.findById(idEntrega)
                .orElseThrow(() -> new ResourceNotFoundException("La entrega " + idEntrega + " no existe."));
    }

    private Vehiculo bloquearVehiculo(Entrega entrega) {
        String matricula = entrega.getVehiculo().getCodMatricula();
        return vehiculoRepository.findWithLockByCodMatricula(matricula)
                .orElseThrow(() -> new ResourceNotFoundException("El vehículo " + matricula + " no existe."));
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

    private static void exigirPlanificada(HistoricoEstadoEntrega vigente) {
        if (!EstadoEntrega.PLANIFICADO.name().equals(vigente.getEstado().getNombre())) {
            throw transicionInvalida("Solo se puede iniciar una entrega en estado PLANIFICADO.");
        }
    }

    private static BusinessException transicionInvalida(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }
}

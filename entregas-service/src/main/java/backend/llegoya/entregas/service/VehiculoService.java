package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ActualizarVehiculoRequest;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.mapper.VehiculoMapper;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class VehiculoService {
    private static final String AMBITO_VEHICULO = "VEHICULO";
    private static final List<String> ESTADOS_ENTREGA_ACTIVA = List.of("PLANIFICADO", "EN_CURSO");

    private final VehiculoRepository vehiculoRepository;
    private final DepositoRepository depositoRepository;
    private final EstadoRepository estadoRepository;
    private final EntregaRepository entregaRepository;
    private final VehiculoMapper mapper;

    public VehiculoService(VehiculoRepository vehiculoRepository, DepositoRepository depositoRepository,
                           EstadoRepository estadoRepository, EntregaRepository entregaRepository,
                           VehiculoMapper mapper) {
        this.vehiculoRepository = vehiculoRepository;
        this.depositoRepository = depositoRepository;
        this.estadoRepository = estadoRepository;
        this.entregaRepository = entregaRepository;
        this.mapper = mapper;
    }

    public VehiculoDTO crear(CrearVehiculoRequest request) {
        String matricula = normalizarMatricula(request.codMatricula());
        validarMatriculaLibre(matricula);
        Deposito deposito = buscarDepositoActivo(request.depositoId());
        Estado estado = buscarEstado(EstadoVehiculo.DISPONIBLE);
        Vehiculo vehiculo = new Vehiculo(matricula, deposito, estado,
                request.pesoMaximo(), request.volumenMaximo());
        return mapper.toDto(vehiculoRepository.save(vehiculo));
    }

    @Transactional(readOnly = true)
    public List<VehiculoDTO> listar(String estado, Integer depositoId) {
        String filtroEstado = estado == null || estado.isBlank() ? null : validarNombreEstado(estado);
        List<Vehiculo> vehiculos = vehiculoRepository.findByEstadoAndDepositoOpcionales(filtroEstado, depositoId);
        return vehiculos.stream().map(mapper::toDto).toList();
    }

    @Transactional(readOnly = true)
    public VehiculoDTO obtener(String matricula) {
        return mapper.toDto(buscar(matricula));
    }

    public VehiculoDTO actualizar(String matriculaActual, ActualizarVehiculoRequest request) {
        Vehiculo vehiculo = buscarConBloqueo(matriculaActual);
        String matriculaCanonica = vehiculo.getCodMatricula();
        String nuevaMatricula = normalizarMatricula(request.codMatricula());
        Deposito nuevoDeposito = buscarDepositoActivo(request.depositoId());
        if (!matriculaCanonica.equalsIgnoreCase(nuevaMatricula)) {
            if (!entregaRepository.findByVehiculo_CodMatricula(matriculaCanonica).isEmpty()) {
                throw conflicto("No se puede cambiar la matrícula de un vehículo con entregas asociadas.");
            }
            if (vehiculoRepository.existsByCodMatriculaIgnoreCaseAndCodMatriculaNot(nuevaMatricula, matriculaCanonica)) {
                throw matriculaDuplicada(nuevaMatricula);
            }
            vehiculoRepository.delete(vehiculo);
            Vehiculo reemplazo = new Vehiculo(nuevaMatricula, nuevoDeposito, vehiculo.getEstado(),
                    request.pesoMaximo(), request.volumenMaximo());
            return mapper.toDto(vehiculoRepository.save(reemplazo));
        }
        if (!nuevoDeposito.getIdDeposito().equals(vehiculo.getDeposito().getIdDeposito())
                && tieneEntregaActiva(matriculaCanonica)) {
            throw conflicto("No se puede cambiar el depósito de un vehículo con una entrega activa.");
        }
        vehiculo.setCodMatricula(nuevaMatricula);
        vehiculo.setDeposito(nuevoDeposito);
        vehiculo.setCapacidadPeso(request.pesoMaximo());
        vehiculo.setCapacidadVolumen(request.volumenMaximo());
        return mapper.toDto(vehiculoRepository.save(vehiculo));
    }

    public VehiculoDTO cambiarEstado(String matricula, EstadoVehiculo nuevoEstado) {
        if (nuevoEstado != EstadoVehiculo.DISPONIBLE && nuevoEstado != EstadoVehiculo.EN_MANTENIMIENTO) {
            throw conflicto("La disponibilidad solo permite DISPONIBLE o EN_MANTENIMIENTO.");
        }
        Vehiculo vehiculo = buscarConBloqueo(matricula);
        String estadoActual = vehiculo.getEstado().getNombre();
        boolean transicionPermitida = ("DISPONIBLE".equals(estadoActual)
                && nuevoEstado == EstadoVehiculo.EN_MANTENIMIENTO)
                || ("EN_MANTENIMIENTO".equals(estadoActual) && nuevoEstado == EstadoVehiculo.DISPONIBLE);
        if (!transicionPermitida) {
            throw conflicto("La transición de " + estadoActual + " a " + nuevoEstado + " no está permitida.");
        }
        if (tieneEntregaActiva(vehiculo.getCodMatricula())) {
            throw conflicto("No se puede cambiar la disponibilidad de un vehículo con una entrega activa.");
        }
        vehiculo.setEstado(buscarEstado(nuevoEstado));
        return mapper.toDto(vehiculoRepository.save(vehiculo));
    }

    @Transactional(readOnly = true)
    public Vehiculo obtenerDisponibleParaAsignacion(String matricula) {
        Vehiculo vehiculo = buscar(matricula);
        exigirDisponible(vehiculo);
        if (tieneEntregaActiva(vehiculo.getCodMatricula())) {
            throw conflicto("El vehículo " + matricula + " ya tiene una entrega activa asignada.");
        }
        return vehiculo;
    }

    public VehiculoDTO darDeBaja(String matricula) {
        Vehiculo vehiculo = buscarConBloqueo(matricula);
        String estadoActual = vehiculo.getEstado().getNombre();
        if ((!"DISPONIBLE".equals(estadoActual) && !"EN_MANTENIMIENTO".equals(estadoActual))
                || tieneEntregaActiva(vehiculo.getCodMatricula())) {
            throw conflicto("No se puede dar de baja un vehículo en viaje o comprometido en una entrega.");
        }
        vehiculo.setEstado(buscarEstado(EstadoVehiculo.DE_BAJA));
        return mapper.toDto(vehiculoRepository.save(vehiculo));
    }

    private Vehiculo buscar(String matricula) {
        return vehiculoRepository.findById(normalizarMatricula(matricula))
                .orElseThrow(() -> new ResourceNotFoundException("El vehículo " + matricula + " no existe."));
    }

    Vehiculo buscarConBloqueo(String matricula) {
        return vehiculoRepository.findWithLockByCodMatricula(normalizarMatricula(matricula))
                .orElseThrow(() -> new ResourceNotFoundException("El vehículo " + matricula + " no existe."));
    }

    void exigirDisponible(Vehiculo vehiculo) {
        if (!EstadoVehiculo.DISPONIBLE.name().equals(vehiculo.getEstado().getNombre())) {
            throw conflicto("El vehículo " + vehiculo.getCodMatricula() + " no está disponible para asignación.");
        }
    }

    private Deposito buscarDepositoActivo(Integer depositoId) {
        return depositoRepository.findByIdDepositoAndActivoTrue(depositoId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "El depósito " + depositoId + " no existe o está inactivo."));
    }

    private Estado buscarEstado(EstadoVehiculo estado) {
        return estadoRepository.findByNombreAndAmbito(estado.name(), AMBITO_VEHICULO)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No está configurado el estado de vehículo " + estado.name() + "."));
    }

    private void validarMatriculaLibre(String matricula) {
        if (vehiculoRepository.existsByCodMatriculaIgnoreCase(matricula)) {
            throw matriculaDuplicada(matricula);
        }
    }

    private boolean tieneEntregaActiva(String matricula) {
        return entregaRepository.findByVehiculo_CodMatricula(matricula).stream()
                .anyMatch(this::esEntregaActiva);
    }

    private boolean esEntregaActiva(Entrega entrega) {
        if (entrega.getHistoricos() != null && !entrega.getHistoricos().isEmpty()) {
            return entrega.getHistoricos().stream().anyMatch(h -> h.getFechaFin() == null
                    && ESTADOS_ENTREGA_ACTIVA.contains(h.getEstado().getNombre()));
        }
        return entrega.getFechaFin() == null && entrega.getFechaInicio() != null;
    }

    private String validarNombreEstado(String estado) {
        try {
            return EstadoVehiculo.valueOf(estado.trim().toUpperCase()).name();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El estado de vehículo solicitado no es válido.");
        }
    }

    private static String normalizarMatricula(String matricula) {
        char[] letras = matricula.trim().toCharArray();
        for (int i = 0; i < letras.length; i++) {
            if (letras[i] >= 'a' && letras[i] <= 'z') {
                letras[i] = (char) (letras[i] - 'a' + 'A');
            }
        }
        return new String(letras);
    }

    private static BusinessException matriculaDuplicada(String matricula) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                "La matrícula " + matricula + " ya está registrada.");
    }

    private static BusinessException conflicto(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.VEHICULO_NO_DISPONIBLE, mensaje);
    }
}

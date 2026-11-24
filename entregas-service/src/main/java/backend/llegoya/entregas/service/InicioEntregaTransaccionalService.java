package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.entity.ComandoPendiente;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.repository.ComandoPendienteRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import java.time.LocalDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import static backend.llegoya.entregas.entity.ComandoPendiente.Fase.CONFIRMADO;
import static backend.llegoya.entregas.pedidos.TipoComandoPedido.INICIO;

/** Transiciones locales de inicio ejecutadas dentro de las transacciones del registro de comandos. */
@Service
class InicioEntregaTransaccionalService {
    private final EntregaRepository entregas;
    private final HistoricoEstadoEntregaRepository historicos;
    private final EstadoRepository estados;
    private final VehiculoRepository vehiculos;
    private final ComandoPendienteRepository comandos;

    InicioEntregaTransaccionalService(EntregaRepository entregas, HistoricoEstadoEntregaRepository historicos,
                                      EstadoRepository estados, VehiculoRepository vehiculos,
                                      ComandoPendienteRepository comandos) {
        this.entregas = entregas;
        this.historicos = historicos;
        this.estados = estados;
        this.vehiculos = vehiculos;
        this.comandos = comandos;
    }

    Entrega buscar(int idEntrega) {
        return entregas.findById(idEntrega)
                .orElseThrow(() -> new ResourceNotFoundException("La entrega " + idEntrega + " no existe."));
    }

    Inicio validarYBloquear(int idEntrega) {
        Entrega entrega = buscar(idEntrega);
        String matricula = entrega.getVehiculo().getCodMatricula();
        Vehiculo vehiculo = vehiculos.findWithLockByCodMatricula(matricula)
                .orElseThrow(() -> new ResourceNotFoundException("El vehículo " + matricula + " no existe."));
        HistoricoEstadoEntrega vigente = historicos.findByEntrega_IdEntregaAndFechaFinIsNull(idEntrega)
                .orElseThrow(() -> conflicto("La entrega no tiene un estado vigente."));
        if (!EstadoEntrega.PLANIFICADO.name().equals(vigente.getEstado().getNombre())) {
            throw conflicto("Solo se puede iniciar una entrega en estado PLANIFICADO.");
        }
        if (!EstadoVehiculo.DISPONIBLE.name().equals(vehiculo.getEstado().getNombre())) {
            throw conflicto("El vehículo asignado no está DISPONIBLE.");
        }
        return new Inicio(entrega, vigente, vehiculo);
    }

    void confirmar(ComandoPendiente comando) {
        // Serializa las confirmaciones de la entrega y el cierre con el mismo bloqueo de vehículo.
        Inicio inicio = validarYBloquear(comando.idEntrega());
        comando.confirmar();
        comandos.flush();
        if (!comandos.existsByIdEntregaAndTipoAndFaseNot(comando.idEntrega(), INICIO, CONFIRMADO)) {
            activar(inicio);
        }
    }

    void activar(Inicio inicio) {
        Estado enCurso = buscarEstado(EstadoEntrega.EN_CURSO.name(), "ENTREGA");
        Estado enViaje = buscarEstado(EstadoVehiculo.EN_VIAJE.name(), "VEHICULO");
        LocalDateTime ahora = LocalDateTime.now();
        inicio.vigente().setFechaFin(ahora);
        // El historial vigente tiene una restricción única parcial.
        historicos.saveAndFlush(inicio.vigente());
        Entrega entrega = inicio.entrega();
        var nuevo = new HistoricoEstadoEntrega(entrega, enCurso, ahora, null);
        entrega.addHistorico(nuevo);
        historicos.save(nuevo);
        entrega.setFechaInicio(ahora);
        entrega.setFechaFin(null);
        inicio.vehiculo().setEstado(enViaje);
        vehiculos.save(inicio.vehiculo());
        entregas.save(entrega);
    }

    private Estado buscarEstado(String nombre, String ambito) {
        return estados.findByNombreAndAmbito(nombre, ambito)
                .orElseThrow(() -> conflicto("No está configurado el estado " + nombre + "."));
    }

    private static BusinessException conflicto(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }

    record Inicio(Entrega entrega, HistoricoEstadoEntrega vigente, Vehiculo vehiculo) {
    }
}

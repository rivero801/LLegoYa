package backend.llegoya.entregas.service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.IntStream;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import backend.llegoya.commons.dto.EntregaPlanificadaResponseDTO;
import backend.llegoya.commons.dto.ParadaPlanificadaDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.entregas.dto.ResultadoValidacionPlanificacion;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.enums.EstadoEntrega;
import backend.llegoya.entregas.entity.enums.EstadoParada;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.routing.RutaPlanificada;
import jakarta.persistence.EntityManager;

@Service
class PlanificacionPersistencia {
    private final EntregaRepository entregas;
    private final EstadoRepository estados;
    private final VehiculoService vehiculos;
    private final PlanificacionValidacionService validacion;
    private final ReservaActivaRepository reservas;
    private final EntityManager entidades;

    PlanificacionPersistencia(EntregaRepository entregas, EstadoRepository estados, VehiculoService vehiculos,
                              PlanificacionValidacionService validacion, ReservaActivaRepository reservas,
                              EntityManager entidades) {
        this.entregas = entregas;
        this.estados = estados;
        this.vehiculos = vehiculos;
        this.validacion = validacion;
        this.reservas = reservas;
        this.entidades = entidades;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public EntregaPlanificadaResponseDTO crear(ResultadoValidacionPlanificacion validada, RutaPlanificada ruta,
                                               List<PlanificacionService.Destino> destinos) {
        var vehiculo = vehiculos.buscarConBloqueo(validada.vehiculo().getCodMatricula());
        // Open EntityManager in View puede conservar el vehículo leído antes del ruteo.
        entidades.refresh(vehiculo);
        validacion.revalidarVehiculo(vehiculo, validada);
        String matricula = vehiculo.getCodMatricula();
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
        reservarRecursos(entrega.getIdEntrega(), matricula, destinos);

        var paradas = IntStream.range(0, destinos.size()).mapToObj(i -> {
            Parada parada = entrega.getParadas().get(i);
            return new ParadaPlanificadaDTO(parada.getCodParada(), parada.getNroPedido(), parada.getOrden(),
                    pendiente.getNombre(), destinos.get(i).direccion());
        }).toList();
        return new EntregaPlanificadaResponseDTO(entrega.getIdEntrega(), validada.deposito().getIdDeposito(), matricula,
                planificado.getNombre(), fecha, paradas);
    }

    private void reservarRecursos(Integer idEntrega, String matricula, List<PlanificacionService.Destino> destinos) {
        if (!reservas.reservarVehiculo(matricula, idEntrega)) {
            throw new ColisionReserva(ErrorCodes.VEHICULO_NO_DISPONIBLE,
                    "El vehículo " + matricula + " ya tiene una entrega activa asignada.");
        }
        var pedidosOrdenados = destinos.stream().map(PlanificacionService.Destino::nroPedido).sorted().toList();
        for (Integer nroPedido : pedidosOrdenados) {
            if (!reservas.reservarPedido(nroPedido, idEntrega)) {
                throw new ColisionReserva(ErrorCodes.PEDIDO_YA_COMPROMETIDO,
                        "El pedido " + nroPedido + " ya se encuentra asignado a una entrega activa.");
            }
        }
    }

    static final class ColisionReserva extends RuntimeException {
        final String codigo;

        ColisionReserva(String codigo, String mensaje) {
            super(mensaje);
            this.codigo = codigo;
        }
    }

    private Estado estado(String nombre, String ambito) {
        return estados.findByNombreAndAmbito(nombre, ambito)
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado " + nombre + "."));
    }
}

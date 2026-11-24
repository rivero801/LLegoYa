package backend.llegoya.entregas.mapper;

import backend.llegoya.entregas.dto.*;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Parada;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

@Component
public class ConsultaEntregaMapper {
    public EntregaResumenDTO toResumen(Entrega entrega) {
        var vehiculo = entrega.getVehiculo();
        var deposito = vehiculo.getDeposito();
        return new EntregaResumenDTO(entrega.getIdEntrega(), estado(entrega), vehiculo.getCodMatricula(),
                deposito.getIdDeposito(), deposito.getNombre(), entrega.getParadas().size(),
                entrega.getFechaInicio(), entrega.getFechaFin());
    }

    public EntregaDetalleDTO toDetalle(Entrega entrega) {
        var vehiculo = entrega.getVehiculo();
        var deposito = vehiculo.getDeposito();
        return new EntregaDetalleDTO(entrega.getIdEntrega(), estado(entrega), vehiculo.getCodMatricula(),
                deposito.getIdDeposito(), deposito.getNombre(), entrega.getFechaInicio(), entrega.getFechaFin(),
                entrega.getDistanciaMetros(), entrega.getDuracionSegundos(),
                toParadasRuta(entrega.getParadas()));
    }

    public EntregaRutaDTO toRuta(Entrega entrega) {
        return new EntregaRutaDTO(entrega.getIdEntrega(), estado(entrega),
                entrega.getVehiculo().getCodMatricula(), entrega.getDistanciaMetros(), entrega.getDuracionSegundos(),
                toParadasRuta(entrega.getParadas()));
    }

    public ParadaConsultaDTO toParada(Parada parada) {
        Entrega entrega = parada.getEntrega();
        var vehiculo = entrega.getVehiculo();
        var deposito = vehiculo.getDeposito();
        EntregaAsociadaDTO asociada = new EntregaAsociadaDTO(entrega.getIdEntrega(), estado(entrega),
                vehiculo.getCodMatricula(), deposito.getIdDeposito(), deposito.getNombre());
        return new ParadaConsultaDTO(parada.getCodParada(), parada.getOrden(), parada.getNroPedido(),
                parada.getIdDireccion(), parada.getEstado().getNombre(), parada.getFechaResolucion(),
                parada.getMotivoFallo(), asociada);
    }

    private List<ParadaRutaDTO> toParadasRuta(List<Parada> paradas) {
        return paradas.stream().sorted(Comparator.comparing(Parada::getOrden,
                        Comparator.nullsLast(Integer::compareTo)))
                .map(parada -> new ParadaRutaDTO(parada.getCodParada(), parada.getOrden(),
                        parada.getNroPedido(), parada.getIdDireccion(), parada.getEstado().getNombre(),
                        parada.getDistanciaTramoMetros(), parada.getDuracionTramoSegundos(),
                        parada.getFechaResolucion(), parada.getMotivoFallo()))
                .toList();
    }

    private static String estado(Entrega entrega) {
        return entrega.getEstadoActual() == null ? null : entrega.getEstadoActual().getNombre();
    }
}

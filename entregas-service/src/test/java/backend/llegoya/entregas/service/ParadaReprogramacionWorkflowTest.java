package backend.llegoya.entregas.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import org.mockito.Mock;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.pedidos.ConsultorPedidos;
import backend.llegoya.entregas.pedidos.NotificadorInicioRutaPedidos;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.HistoricoEstadoEntregaRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import backend.llegoya.entregas.repository.ReservaActivaRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import backend.llegoya.entregas.routing.RutaPlanificada;
import jakarta.persistence.EntityManager;

@ExtendWith(MockitoExtension.class)
class ParadaReprogramacionWorkflowTest {
    @Mock EntregaRepository entregas;
    @Mock HistoricoEstadoEntregaRepository historicos;
    @Mock EstadoRepository estados;
    @Mock ParadaRepository paradas;
    @Mock VehiculoRepository vehiculos;
    @Mock ReservaActivaRepository reservas;
    @Mock EntityManager entidades;
    @Mock ConsultaEntregaMapper mapper;
    @Mock NotificadorInicioRutaPedidos notificadorInicio;
    @Mock DepositoRepository depositos;
    @Mock VehiculoService vehiculoService;
    @Mock ConsultorPedidos consultorPedidos;

    @Test
    void paradaFallidaQuedaEnHistorialYPedidoSePuedeReplanificarTrasCerrarEntrega() {
        Deposito deposito = new Deposito("Central", true,
                new Direccion("Base", 1, null, null, null, "Córdoba", "Córdoba", "5000", -31.4, -64.2));
        deposito.setIdDeposito(7);
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito, estado("EN_VIAJE", "VEHICULO"), 100.0, 100.0);
        Entrega entregaAnterior = new Entrega(vehiculo, LocalDateTime.now().minusHours(1), null);
        entregaAnterior.setIdEntrega(4);
        HistoricoEstadoEntrega enCurso = new HistoricoEstadoEntrega(entregaAnterior,
                estado("EN_CURSO", "ENTREGA"), LocalDateTime.now().minusHours(1), null);
        entregaAnterior.addHistorico(enCurso);
        Parada paradaFallida = new Parada(entregaAnterior, 101, 201,
                estado("FALLIDA", "PARADA"), 1);
        paradaFallida.setCodParada(501);
        paradaFallida.setMotivoFallo("domicilio cerrado");
        paradaFallida.setFechaResolucion(LocalDateTime.now().minusMinutes(5));
        entregaAnterior.addParada(paradaFallida);

        when(entregas.findById(4)).thenReturn(Optional.of(entregaAnterior));
        when(historicos.findByEntrega_IdEntregaAndFechaFinIsNull(4)).thenReturn(Optional.of(enCurso));
        when(paradas.findByEntrega_IdEntregaOrderByOrdenAsc(4)).thenReturn(List.of(paradaFallida));
        when(estados.findByNombreAndAmbito("FINALIZADO", "ENTREGA"))
                .thenReturn(Optional.of(estado("FINALIZADO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("DISPONIBLE", "VEHICULO"))
                .thenReturn(Optional.of(estado("DISPONIBLE", "VEHICULO")));
        when(vehiculos.save(vehiculo)).thenReturn(vehiculo);
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(entregas.save(entregaAnterior)).thenReturn(entregaAnterior);

        new EntregaEstadoService(entregas, historicos, estados, paradas, vehiculos, reservas, mapper, notificadorInicio)
                .finalizar(4);

        assertThat(entregaAnterior.getEstadoActual().getNombre()).isEqualTo("FINALIZADO");
        assertThat(paradaFallida.getEstado().getNombre()).isEqualTo("FALLIDA");
        assertThat(entregaAnterior.getParadas()).containsExactly(paradaFallida);

        when(depositos.findById(7)).thenReturn(Optional.of(deposito));
        when(vehiculoService.obtenerDisponibleParaAsignacion("AA111BB")).thenReturn(vehiculo);
        when(paradas.findPedidosConEntregaActiva(anyCollection())).thenAnswer(invocation ->
                List.of("PLANIFICADO", "EN_CURSO").contains(entregaAnterior.getEstadoActual().getNombre())
                        ? List.of(101) : List.of());
        var direccion = new DireccionDTO(201, "Mitre", 200, null, null, "Centro", "Córdoba",
                "Córdoba", "5000", -31.41, -64.19);
        when(consultorPedidos.consultarPorLote(List.of(101))).thenReturn(List.of(
                new PedidoResumenDTO(101, 7, "PENDIENTE", 2.0, 1.0, false, direccion)));

        var validada = new PlanificacionValidacionService(depositos, vehiculoService, paradas, consultorPedidos)
                .validar(new PlanificarEntregaRequestDTO(7, "AA111BB", List.of(101)));
        assertThat(validada.pedidos()).hasSize(1);

        EntregaRepository entregasNuevas = org.mockito.Mockito.mock(EntregaRepository.class);
        when(estados.findByNombreAndAmbito("PLANIFICADO", "ENTREGA"))
                .thenReturn(Optional.of(estado("PLANIFICADO", "ENTREGA")));
        when(estados.findByNombreAndAmbito("PENDIENTE", "PARADA"))
                .thenReturn(Optional.of(estado("PENDIENTE", "PARADA")));
        when(entregasNuevas.saveAndFlush(any())).thenAnswer(invocation -> {
            Entrega nueva = invocation.getArgument(0);
            nueva.setIdEntrega(5);
            nueva.getParadas().forEach(parada -> parada.setCodParada(601));
            return nueva;
        });
        when(vehiculoService.buscarConBloqueo("AA111BB")).thenReturn(vehiculo);
        when(reservas.reservarVehiculo("AA111BB", 5)).thenReturn(true);
        when(reservas.reservarPedido(101, 5)).thenReturn(true);
        var nuevoDestino = new PlanificacionService.Destino(101, direccion,
                new backend.llegoya.entregas.geocoding.Coordenadas(-31.41, -64.19));
        var creada = new PlanificacionPersistencia(entregasNuevas, estados, vehiculoService,
                org.mockito.Mockito.mock(PlanificacionValidacionService.class), reservas, entidades)
                .crear(validada, new RutaPlanificada(List.of(0), 1000.0, 300.0), List.of(nuevoDestino));

        assertThat(creada.paradas()).hasSize(1);
        assertThat(creada.paradas().getFirst().codParada()).isEqualTo(601);
        assertThat(paradaFallida.getCodParada()).isEqualTo(501);
        assertThat(paradaFallida.getEstado().getNombre()).isEqualTo("FALLIDA");
    }

    private static Estado estado(String nombre, String ambito) {
        return new Estado(nombre, ambito);
    }
}

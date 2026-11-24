package backend.llegoya.entregas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.IntentoFallidoPendiente;
import backend.llegoya.entregas.entity.IntentoFallidoPendiente.EstadoOperacion;
import backend.llegoya.entregas.pedidos.PedidosClient;
import backend.llegoya.entregas.repository.IntentoFallidoPendienteRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {"llegoya.t35.retry-delay=3600000"})
class IntentoFallidoDispatcherT35Test {
    private static final Instant FECHA = Instant.parse("2026-11-24T12:30:00Z");

    @Autowired IntentoFallidoDispatcher dispatcher;
    @Autowired IntentoFallidoPendienteRepository operaciones;
    @MockitoBean PedidosClient pedidos;
    @MockitoBean ParadaFalloTransaccionalService paradas;

    @BeforeEach
    void limpiar() {
        operaciones.deleteAll();
    }

    @Test
    void persisteAnteCaidaYRecuperaMismoComandoSinDuplicarEfectoRemoto() {
        var prep = new ParadaFalloTransaccionalService.Preparacion(
                501, 70, 101, "domicilio cerrado", FECHA, null);
        var respuesta = new ParadaConsultaDTO(501, 1, 101, 20, "FALLIDA", null,
                "domicilio cerrado", null);
        var efectosRemotos = new ConcurrentHashMap<String, String>();
        var transmisiones = new CopyOnWriteArrayList<String>();
        var cantidadEfectos = new AtomicInteger();
        var perderPrimeraRespuesta = new AtomicBoolean(true);

        doAnswer(invocacion -> {
            String key = invocacion.getArgument(5);
            String payload = invocacion.getArgument(0) + "|" + invocacion.getArgument(1) + "|"
                    + invocacion.getArgument(2) + "|" + invocacion.getArgument(3) + "|" + invocacion.getArgument(4);
            transmisiones.add(key + "|" + payload);
            if (efectosRemotos.putIfAbsent(key, payload) == null) cantidadEfectos.incrementAndGet();
            if (perderPrimeraRespuesta.getAndSet(false)) {
                throw new ExternalServiceUnavailableException("timeout luego del commit remoto");
            }
            return null;
        }).when(pedidos).registrarIntentoFallido(any(), any(), any(), any(), any(), any());
        org.mockito.Mockito.when(paradas.confirmar(any())).thenReturn(respuesta);

        assertThatThrownBy(() -> dispatcher.registrarYProcesar(prep))
                .isInstanceOf(ExternalServiceUnavailableException.class);

        IntentoFallidoPendiente persistida = operaciones.findByClaveIdempotencia("parada-501-fallo").orElseThrow();
        assertThat(persistida.getEstado()).isEqualTo(EstadoOperacion.PENDING);
        assertThat(persistida.getIntentos()).isEqualTo(1);
        assertThat(persistida.getPayload()).contains("domicilio cerrado").contains(FECHA.toString());

        persistida.setProximoIntentoEn(Instant.now().minusSeconds(1));
        operaciones.saveAndFlush(persistida);
        dispatcher.recuperarPendientes();

        IntentoFallidoPendiente completada = operaciones.findById(persistida.getId()).orElseThrow();
        assertThat(completada.getEstado()).isEqualTo(EstadoOperacion.COMPLETED);
        assertThat(completada.getIntentos()).isEqualTo(2);
        assertThat(transmisiones).hasSize(2).containsOnly(transmisiones.getFirst());
        assertThat(cantidadEfectos).hasValue(1);
        verify(paradas, times(1)).confirmar(any());
    }
}

package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.entregas.entity.*;
import backend.llegoya.entregas.mapper.ConsultaEntregaMapper;
import backend.llegoya.entregas.repository.EntregaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EntregaConsultaServiceTest {
    @Mock EntregaRepository entregas;
    EntregaConsultaService service;

    @BeforeEach void setUp() {
        service = new EntregaConsultaService(entregas, new ConsultaEntregaMapper());
    }

    @Test void listaConYSinFiltrosOpcionales() {
        Entrega entrega = entrega();
        when(entregas.findByFiltros(null, null, null)).thenReturn(List.of(entrega));
        when(entregas.findByFiltros("EN_CURSO", 7, "aa111bb")).thenReturn(List.of(entrega));

        assertThat(service.listar(null, null, null)).singleElement()
                .satisfies(dto -> assertThat(dto.cantidadParadas()).isEqualTo(2));
        assertThat(service.listar(" EN_CURSO ", 7, " aa111bb ")).hasSize(1);
        verify(entregas).findByFiltros(null, null, null);
        verify(entregas).findByFiltros("EN_CURSO", 7, "aa111bb");
    }

    @Test void detalleYRutaOrdenanParadasYExponenEstadoVehiculoDeposito() {
        Entrega entrega = entrega();
        when(entregas.findByIdWithParadasOrdenadas(4)).thenReturn(Optional.of(entrega));

        var detalle = service.obtener(4);
        assertThat(detalle.estado()).isEqualTo("EN_CURSO");
        assertThat(detalle.matricula()).isEqualTo("AA111BB");
        assertThat(detalle.depositoId()).isEqualTo(7);
        assertThat(detalle.paradas()).extracting(p -> p.orden()).containsExactly(1, 2);
        assertThat(detalle.paradas()).extracting(p -> p.nroPedido()).containsExactly(101, 102);
        assertThat(service.ruta(4).paradas()).extracting(p -> p.orden()).containsExactly(1, 2);
        assertThat(service.paradas(4)).extracting(p -> p.orden()).containsExactly(1, 2);
    }

    @Test void entregaInexistenteDevuelve404() {
        when(entregas.findByIdWithParadasOrdenadas(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.obtener(99)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    static Entrega entrega() {
        Deposito deposito = new Deposito("Central", true, null);
        deposito.setIdDeposito(7);
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito, new Estado(1, "EN_VIAJE", "VEHICULO"), 1000.0, 8.0);
        Entrega entrega = new Entrega(vehiculo, LocalDateTime.now().minusMinutes(10), null);
        entrega.setIdEntrega(4);
        entrega.addHistorico(new HistoricoEstadoEntrega(entrega, new Estado(2, "EN_CURSO", "ENTREGA"),
                LocalDateTime.now().minusMinutes(10), null));
        entrega.addParada(new Parada(entrega, 102, 202, new Estado(3, "PENDIENTE", "PARADA"), 2));
        entrega.addParada(new Parada(entrega, 101, 201, new Estado(3, "PENDIENTE", "PARADA"), 1));
        return entrega;
    }
}

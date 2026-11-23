package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.entregas.entity.Parada;
import backend.llegoya.entregas.repository.ParadaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static backend.llegoya.entregas.service.EntregaConsultaServiceTest.entrega;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ParadaConsultaServiceTest {
    @Mock ParadaRepository paradas;
    ParadaConsultaService service;

    @BeforeEach void setUp() {
        service = new ParadaConsultaService(paradas, new backend.llegoya.entregas.mapper.ConsultaEntregaMapper());
    }

    @Test void filtraYDevuelveDatosDeLaEntregaAsociada() {
        Parada parada = entrega().getParadas().get(0);
        when(paradas.findByFiltros(4, "PENDIENTE", 102)).thenReturn(List.of(parada));
        var resultado = service.listar(4, " PENDIENTE ", 102);
        assertThat(resultado).singleElement().satisfies(dto -> {
            assertThat(dto.nroPedido()).isEqualTo(102);
            assertThat(dto.entrega().idEntrega()).isEqualTo(4);
            assertThat(dto.entrega().estado()).isEqualTo("EN_CURSO");
            assertThat(dto.entrega().matricula()).isEqualTo("AA111BB");
            assertThat(dto.entrega().depositoId()).isEqualTo(7);
        });
    }

    @Test void consultaDetalleInexistenteDevuelve404() {
        when(paradas.findById(99)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.obtener(99)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}

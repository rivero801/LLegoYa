package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.entity.PendingOperacion;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PendingOperacionServiceTest {

    private final PendingOperacionRepository repo = mock(PendingOperacionRepository.class);
    private final PendingOperacionService service = new PendingOperacionService(repo);

    @Test
    void crearOperacion_asignaTimestampsYPersiste() {
        // Prepare payload and type
        String tipo = "VALIDAR_DEPOSITO";
        String payload = "{\"id\":8}";
        // repo.save returns the passed entity
        when(repo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PendingOperacion operacion = service.crearOperacion(tipo, payload);

        verify(repo).save(operacion);
        // Timestamps are set by @PrePersist in the entity
        assertThat(operacion.getFechaCreacion()).isNotNull();
        assertThat(operacion.getEstado()).isEqualTo("PENDING");
        assertThat(operacion.getTipoOperacion()).isEqualTo(tipo);
        assertThat(operacion.getPayload()).isEqualTo(payload);
    }

    @Test
    void buscarPorId_devuelveOptional() {
        PendingOperacion oper = new PendingOperacion();
        oper.setId(1L);
        when(repo.findById(1L)).thenReturn(Optional.of(oper));

        Optional<PendingOperacion> encontrado = service.buscarPorId(1L);
        assertThat(encontrado).isPresent().contains(oper);
    }

    @Test
    void listarTodas_devuelveLista() {
        PendingOperacion op1 = new PendingOperacion();
        op1.setId(1L);
        PendingOperacion op2 = new PendingOperacion();
        op2.setId(2L);
        when(repo.findAll()).thenReturn(java.util.List.of(op1, op2));

        var lista = service.listarTodas();
        assertThat(lista).hasSize(2).containsExactly(op1, op2);
    }
}

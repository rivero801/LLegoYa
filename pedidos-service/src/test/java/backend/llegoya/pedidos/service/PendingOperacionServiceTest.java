package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.entity.PendingOperacion;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import java.time.LocalDateTime;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class PendingOperacionServiceTest {

    private final PendingOperacionRepository repo = mock(PendingOperacionRepository.class);
    private final PendingOperacionService service = new PendingOperacionService(repo);

    @Test
    void guardar_asignaTimestampsYPersiste() {
        PendingOperacion oper = new PendingOperacion();
        oper.setTipoOperacion("VALIDAR_DEPOSITO");
        oper.setPayload("{\"id\":8}");
        oper.setEstado("PENDING");
        // repo.save returns the same instance
        when(repo.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        PendingOperacion guardada = service.guardar(oper);

        // Verifica que se haya llamado al repo
        verify(repo).save(oper);
        // Los timestamps son asignados por @PrePersist en la entidad
        assertThat(guardada.getFechaCreacion()).isNotNull();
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

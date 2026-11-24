package backend.llegoya.pedidos;

import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import backend.llegoya.pedidos.service.PendingOperacionService;
import backend.llegoya.pedidos.service.PedidoWriter;
import org.mockito.Mockito;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class TestConfig {

    @Bean
    public PendingOperacionRepository pendingOperacionRepository() {
        return Mockito.mock(PendingOperacionRepository.class);
    }

    @Bean
    public PendingOperacionService pendingOperacionService(PendingOperacionRepository repo) {
        return new PendingOperacionService(repo);
    }

    @Bean
    public PedidoWriter pedidoWriter() {
        return Mockito.mock(PedidoWriter.class);
    }
}

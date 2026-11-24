package backend.llegoya.pedidos;

import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import org.mockito.Mockito;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PendingOperacionTestConfig {
    @Bean
    public PendingOperacionRepository pendingOperacionRepository() {
        return Mockito.mock(PendingOperacionRepository.class);
    }
}

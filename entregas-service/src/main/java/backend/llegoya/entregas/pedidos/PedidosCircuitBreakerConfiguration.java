package backend.llegoya.entregas.pedidos;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class PedidosCircuitBreakerConfiguration {
    @Bean
    CircuitBreaker pedidosServiceCircuitBreaker() {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3)
                .recordException(exception -> exception instanceof ExternalServiceUnavailableException)
                .build();
        return CircuitBreaker.of("pedidos-service", config);
    }
}

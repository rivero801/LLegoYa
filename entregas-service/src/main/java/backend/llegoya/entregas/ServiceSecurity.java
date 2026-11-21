package backend.llegoya.entregas;

import backend.llegoya.commons.security.ApiPolicy;
import backend.llegoya.commons.security.JwtPolicy;
import backend.llegoya.commons.security.ServletApiSecurity;
import backend.llegoya.commons.security.TechnicalHttpClient;
import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(ServletApiSecurity.class)
class ServiceSecurity {
    @Bean
    ApiPolicy.Service servicePolicy() {
        return ApiPolicy.Service.ENTREGAS;
    }

    @Bean
    TechnicalHttpClient pedidosTechnicalClient(JwtPolicy jwt,
            @Value("${LLEGOYA_ENTREGAS_CLIENT_SECRET:}") String secret,
            @Value("${LLEGOYA_TOKEN_URI:}") String tokenUri,
            @Value("${PEDIDOS_BASE_URL:http://127.0.0.1:8081}") URI destination) {
        URI endpoint = URI.create(tokenUri.isBlank() ? jwt.issuer() + "/protocol/openid-connect/token" : tokenUri);
        return new TechnicalHttpClient(jwt.entregasClient(), secret, endpoint, destination);
    }
}

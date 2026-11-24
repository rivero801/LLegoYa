package backend.llegoya.entregas.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
    @Bean
    OpenAPI entregasOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("LlegoYa - Servicio de Entregas")
                        .version("1.0.0")
                        .description("API para depósitos, vehículos, planificación y ejecución de entregas."))
                .components(new Components().addSecuritySchemes("BearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                                .bearerFormat("JWT").description("Token JWT emitido por Keycloak.")));
    }
}

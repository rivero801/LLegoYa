package backend.llegoya.entregas;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import backend.llegoya.commons.filter.CorrelationIdFilter;
import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.entregas.controller.ParadaEstadoController;
import backend.llegoya.entregas.service.ParadaEstadoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = EntregasSecurityTests.SecurityTestApplication.class, properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
        + "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration,"
        + "org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration")
class EntregasSecurityTests {
    private static final String PEER = "llegoya-pedidos";
    private static final String OWN = "llegoya-interno";

    @Autowired WebApplicationContext context;
    @Autowired CorrelationIdFilter correlationFilter;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ParadaEstadoService paradaEstadoService;
    private MockMvc mvc;

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({ServiceSecurity.class, TestEndpoints.class, ParadaEstadoController.class})
    static class SecurityTestApplication {
    }

    @BeforeEach
    void prepare() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(correlationFilter).apply(springSecurity()).build();
        when(decoder.decode(anyString())).thenAnswer(call -> {
            String token = call.getArgument(0);
            Instant now = Instant.now();
            String client = switch (token) {
                case "peer", "peerFunctionalRole", "peerWithoutRole" -> PEER;
                case "wrongPeer" -> OWN;
                default -> "llegoya-web";
            };
            var roles = switch (token) {
                case "operator" -> List.of("OPERADOR_LOGISTICO");
                case "driver" -> List.of("REPARTIDOR");
                case "admin" -> List.of("ADMINISTRADOR");
                case "peer", "wrongPeer", "functionalTechnicalRole" -> List.of("INTERNAL_SERVICE");
                case "peerFunctionalRole" -> List.of("OPERADOR_LOGISTICO", "REPARTIDOR");
                default -> List.of("UNKNOWN");
            };
            return Jwt.withTokenValue(token).header("alg", "RS256").subject("identity")
                    .issuedAt(now).expiresAt(now.plusSeconds(300))
                    .audience(List.of(client.equals("llegoya-web") ? "llegoya-api" : "llegoya-api-interna"))
                    .claim("azp", client).claim("typ", "Bearer").claim("realm_access", Map.of("roles", roles)).build();
        });
    }

    @ParameterizedTest
    @CsvSource({
        "POST, /depositos, OPERATOR",
        "GET, /depositos, OPERATOR",
        "GET, /depositos/4, OPERATOR_OR_TECH",
        "PUT, /depositos/4, OPERATOR",
        "PATCH, /depositos/4/baja, OPERATOR",
        "POST, /vehiculos, OPERATOR",
        "GET, /vehiculos, OPERATOR",
        "GET, /vehiculos/AE123BC, OPERATOR",
        "PUT, /vehiculos/AE123BC, OPERATOR",
        "PATCH, /vehiculos/AE123BC/disponibilidad, OPERATOR",
        "PATCH, /vehiculos/AE123BC/baja, OPERATOR",
        "POST, /entregas, OPERATOR",
        "GET, /entregas, OPERATOR",
        "GET, /entregas/70, OPERATOR_OR_DRIVER",
        "GET, /entregas/70/ruta, OPERATOR_OR_DRIVER",
        "GET, /entregas/70/paradas, OPERATOR_OR_DRIVER",
        "GET, /paradas, OPERATOR_OR_DRIVER",
        "GET, /paradas/501, OPERATOR_OR_DRIVER",
        "PATCH, /entregas/70/cierre, OPERATOR_OR_DRIVER",
        "PATCH, /entregas/70/inicio, DRIVER",
        "PATCH, /paradas/501/entrega, OPERATOR_OR_DRIVER",
        "PATCH, /paradas/501/fallo, OPERATOR_OR_DRIVER"
    })
    void appliesDirectMatrix(String method, String path, String access) throws Exception {
        assertAccess(method, path, null, access.equals("PUBLIC") ? 204 : 401);
        assertAccess(method, path, "operator", List.of("PUBLIC", "OPERATOR", "OPERATOR_OR_TECH", "OPERATOR_OR_DRIVER")
                .contains(access) ? 204 : 403);
        assertAccess(method, path, "driver", List.of("PUBLIC", "DRIVER", "OPERATOR_OR_DRIVER").contains(access) ? 204 : 403);
        assertAccess(method, path, "peer", List.of("PUBLIC", "TECH", "OPERATOR_OR_TECH").contains(access) ? 204 : 403);
        for (String denied : List.of("wrongPeer", "admin", "functionalTechnicalRole", "peerFunctionalRole", "peerWithoutRole")) {
            assertAccess(method, path, denied, access.equals("PUBLIC") ? 204 : 403);
        }
    }

    @Test
    void errorContractAndMethodSecurity() throws Exception {
        mvc.perform(request(HttpMethod.GET, "/depositos").header("X-Correlation-Id", "t12-correlation")
                        .header("X-Roles", "OPERADOR_LOGISTICO"))
                .andExpect(status().isUnauthorized()).andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(header().string("X-Correlation-Id", "t12-correlation"))
                .andExpect(jsonPath("$.code").value("NO_AUTENTICADO"))
                .andExpect(jsonPath("$.correlationId").value("t12-correlation"));
        assertThat(CorrelationIdContext.getCurrent()).isNull();
        mvc.perform(request(HttpMethod.GET, "/depositos/99").header("Authorization", "Bearer peer")
                        .header("X-Correlation-Id", "method-security"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Correlation-Id", "method-security"))
                .andExpect(jsonPath("$.code").value("ACCESO_DENEGADO"));
        assertThat(CorrelationIdContext.getCurrent()).isNull();
        assertAccess("GET", "/actuator/health", "operator", 403);
        mvc.perform(request(HttpMethod.GET, "/v3/api-docs"))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void rejectsAmbiguousBearerTransportWithSafeJson() throws Exception {
        mvc.perform(request(HttpMethod.GET, "/depositos?access_token=private-token")
                        .header("Authorization", "Bearer operator"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("WWW-Authenticate", "Bearer error=\"invalid_request\""))
                .andExpect(jsonPath("$.path").value("/depositos"));
        mvc.perform(request(HttpMethod.GET, "/depositos")
                        .header("Authorization", "Bearer operator", "Bearer driver"))
                .andExpect(status().isBadRequest());
        assertThat(CorrelationIdContext.getCurrent()).isNull();
    }

    private void assertAccess(String method, String path, String token, int expected) throws Exception {
        var request = request(HttpMethod.valueOf(method), URI.create(path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        var requestBuilder = request;
        if ("PATCH".equals(method) && path.endsWith("/fallo")) {
            requestBuilder.contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"domicilio cerrado\"}");
        }
        int statusEsperado = expected == 204
                && (path.endsWith("/fallo") || path.endsWith("/entrega")) ? 200 : expected;
        mvc.perform(requestBuilder).andExpect(status().is(statusEsperado));
    }

    @RestController
    static class TestEndpoints {
        @RequestMapping("/{*path}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void fixture() {}

        @GetMapping("/depositos/99")
        @PreAuthorize("hasRole('OPERADOR_LOGISTICO')")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void securedFixture() {}
    }
}

package backend.llegoya.commons.security;

import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.commons.util.HeaderConstants;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.web.client.RestClient;

public final class TechnicalHttpClient {
    private final RestClient restClient;

    public TechnicalHttpClient(String clientId, String secret, URI tokenEndpoint, URI destination) {
        validateEndpoint(tokenEndpoint);
        validateEndpoint(destination);
        Credentials credentials = secret.isBlank() ? null : new Credentials(clientId, secret, tokenEndpoint);
        var transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(5));
        restClient = RestClient.builder().baseUrl(destination.toString()).requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    URI target = request.getURI();
                    if (!sameOrigin(destination, target) || target.getUserInfo() != null) {
                        throw new IllegalArgumentException("El destino HTTP no corresponde al servicio técnico configurado");
                    }
                    if (credentials == null) {
                        throw new ExternalServiceUnavailableException("Identidad técnica no configurada.");
                    }
                    HttpHeaders headers = request.getHeaders();
                    headers.setBearerAuth(credentials.accessToken());
                    String correlation = CorrelationIdContext.getCurrent();
                    headers.set(HeaderConstants.CORRELATION_ID_HEADER, SecurityErrors.correlationId(correlation));
                    return execution.execute(request, body);
                })
                .build();
    }

    public RestClient restClient() {
        return restClient;
    }

    private static boolean sameOrigin(URI expected, URI actual) {
        return actual.getHost() != null && expected.getScheme().equalsIgnoreCase(actual.getScheme())
                && expected.getHost().equalsIgnoreCase(actual.getHost())
                && port(expected) == port(actual);
    }

    private static int port(URI uri) {
        return uri.getPort() != -1 ? uri.getPort() : "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    private static void validateEndpoint(URI uri) {
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null
                || uri.getRawAuthority().endsWith(":") || uri.getPort() == 0 || uri.getPort() > 65_535) {
            throw new IllegalArgumentException("Configuración de URI técnica inválida");
        }
    }

    private static final class Credentials {
        private final AuthorizedClientServiceOAuth2AuthorizedClientManager manager;
        private final OAuth2AuthorizeRequest request;

        Credentials(String clientId, String secret, URI tokenEndpoint) {
            var registration = ClientRegistration.withRegistrationId(clientId)
                    .clientId(clientId).clientSecret(secret)
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                    .tokenUri(tokenEndpoint.toString()).build();
            var registrations = new InMemoryClientRegistrationRepository(registration);
            manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                    new InMemoryOAuth2AuthorizedClientService(registrations));
            var tokenHttp = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build());
            tokenHttp.setReadTimeout(Duration.ofSeconds(5));
            var tokenResponseClient = new RestClientClientCredentialsTokenResponseClient();
            tokenResponseClient.setRestClient(RestClient.builder().requestFactory(tokenHttp)
                    .messageConverters(List.of(new FormHttpMessageConverter(), new OAuth2AccessTokenResponseHttpMessageConverter()))
                    .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                    .build());
            manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                    .clientCredentials(client -> client.accessTokenResponseClient(tokenResponseClient)).build());
            var principal = UsernamePasswordAuthenticationToken.authenticated(clientId, "", List.of());
            request = OAuth2AuthorizeRequest.withClientRegistrationId(clientId).principal(principal).build();
        }

        synchronized String accessToken() {
            try {
                var authorized = manager.authorize(request);
                if (authorized != null) {
                    return authorized.getAccessToken().getTokenValue();
                }
            } catch (OAuth2AuthorizationException failure) {
                throw new ExternalServiceUnavailableException("No se pudo obtener la autorización técnica.");
            }
            throw new ExternalServiceUnavailableException("No se pudo obtener la autorización técnica.");
        }
    }
}

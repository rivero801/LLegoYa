package backend.llegoya.entregas.geocoding;

import java.net.http.HttpClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@EnableConfigurationProperties(NominatimProperties.class)
class NominatimConfiguration {

    @Bean("nominatimRestClient")
    RestClient nominatimRestClient(NominatimProperties properties) {
        var transport = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var requestFactory = new JdkClientHttpRequestFactory(transport);
        requestFactory.setReadTimeout(properties.readTimeout());
        var builder = RestClient.builder()
                .defaultHeader(HttpHeaders.USER_AGENT, properties.userAgent())
                .defaultHeader(HttpHeaders.ACCEPT_LANGUAGE, properties.acceptLanguage())
                .requestFactory(requestFactory);
        if (properties.enabled()) {
            builder.baseUrl(properties.baseUrl());
        }
        return builder.build();
    }
}

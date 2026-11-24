package backend.llegoya.commons.security;

import static backend.llegoya.commons.util.HeaderConstants.ROLE_OPERADOR_LOGISTICO;
import static backend.llegoya.commons.util.HeaderConstants.ROLE_REPARTIDOR;
import static backend.llegoya.commons.util.HeaderConstants.ROLE_INTERNAL_SERVICE;

import java.util.List;
import java.util.Optional;
import org.springframework.http.server.PathContainer;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

public final class ApiPolicy {
    public enum Service { PEDIDOS, ENTREGAS }
    public enum Access { PUBLIC, OPERATOR, DRIVER, OPERATOR_OR_DRIVER, OPERATOR_OR_ENTREGAS, OPERATOR_OR_PEDIDOS, ENTREGAS }

    public record Operation(Service service, String method, PathPattern pattern, Access access) {
        boolean matches(String requestMethod, PathContainer path) {
            return method.equals(requestMethod) && pattern.matches(path);
        }
    }

    private static final List<Operation> EXTERNAL = List.of(
        pedidos("GET", "/seguimiento/{token}", Access.PUBLIC),
        pedidos("POST", "/pedidos", Access.OPERATOR),
        pedidos("GET", "/pedidos", Access.OPERATOR),
        pedidos("GET", "/pedidos/{id}", Access.OPERATOR),
        pedidos("PUT", "/pedidos/{id}", Access.OPERATOR),
        pedidos("PATCH", "/pedidos/{id}/cancelacion", Access.OPERATOR),
        pedidos("GET", "/pedidos/{id}/historial-estados", Access.OPERATOR),
        entregas("POST", "/depositos", Access.OPERATOR),
        entregas("GET", "/depositos", Access.OPERATOR),
        entregas("GET", "/depositos/{id}", Access.OPERATOR),
        entregas("PUT", "/depositos/{id}", Access.OPERATOR),
        entregas("PATCH", "/depositos/{id}/baja", Access.OPERATOR),
        entregas("POST", "/vehiculos", Access.OPERATOR),
        entregas("GET", "/vehiculos", Access.OPERATOR),
        entregas("GET", "/vehiculos/{matricula}", Access.OPERATOR),
        entregas("PUT", "/vehiculos/{matricula}", Access.OPERATOR),
        entregas("PATCH", "/vehiculos/{matricula}/disponibilidad", Access.OPERATOR),
        entregas("PATCH", "/vehiculos/{matricula}/baja", Access.OPERATOR),
        entregas("POST", "/entregas", Access.OPERATOR),
        entregas("GET", "/entregas", Access.OPERATOR),
        entregas("GET", "/entregas/{id}", Access.OPERATOR_OR_DRIVER),
        entregas("GET", "/entregas/{id}/ruta", Access.OPERATOR_OR_DRIVER),
        entregas("GET", "/entregas/{id}/paradas", Access.OPERATOR_OR_DRIVER),
        entregas("GET", "/paradas", Access.OPERATOR_OR_DRIVER),
        entregas("GET", "/paradas/{id}", Access.OPERATOR_OR_DRIVER),
        entregas("PATCH", "/entregas/{id}/cierre", Access.OPERATOR_OR_DRIVER),
        entregas("PATCH", "/entregas/{id}/inicio", Access.DRIVER),
        entregas("PATCH", "/paradas/{id}/entrega", Access.OPERATOR_OR_DRIVER),
        entregas("PATCH", "/paradas/{id}/fallo", Access.OPERATOR_OR_DRIVER)
    );

    private static final List<Operation> DIRECT = List.of(
        pedidos("GET", "/pedidos", Access.OPERATOR_OR_ENTREGAS),
        pedidos("GET", "/pedidos/{id}", Access.OPERATOR_OR_ENTREGAS),
        pedidos("PATCH", "/pedidos/{id}/inicio-ruta", Access.ENTREGAS),
        pedidos("PATCH", "/pedidos/{id}/entrega", Access.ENTREGAS),
        pedidos("PATCH", "/pedidos/{id}/intento-fallido", Access.ENTREGAS),
        entregas("GET", "/depositos/{id}", Access.OPERATOR_OR_PEDIDOS)
    );
    private static final Operation PEDIDOS_BATCH =
            pedidos("GET", "/pedidos", Access.ENTREGAS);

    private ApiPolicy() {}

    private static Operation pedidos(String method, String path, Access access) {
        return operation(Service.PEDIDOS, method, path, access);
    }

    private static Operation entregas(String method, String path, Access access) {
        return operation(Service.ENTREGAS, method, path, access);
    }

    private static Operation operation(Service service, String method, String path, Access access) {
        return new Operation(service, method, PathPatternParser.defaultInstance.parse(path), access);
    }

    public static Optional<Operation> external(String method, PathContainer path, boolean hasIds) {
        return EXTERNAL.stream().filter(operation -> operation.matches(method, path)).findFirst()
                .filter(operation -> !(hasIds && operation.method().equals("GET")
                        && operation.pattern().getPatternString().equals("/pedidos")));
    }

    public static Optional<Operation> direct(Service service, String method, PathContainer path, boolean hasIds) {
        if (service == Service.PEDIDOS && hasIds && PEDIDOS_BATCH.matches(method, path)) {
            return Optional.of(PEDIDOS_BATCH);
        }
        var direct = DIRECT.stream().filter(operation -> operation.service() == service)
                .filter(operation -> operation.matches(method, path))
                .filter(operation -> hasIds || !operation.pattern().getPatternString().equals("/pedidos"))
                .findFirst();
        return direct.or(() -> external(method, path, false).filter(operation -> operation.service() == service));
    }

    public static boolean permits(Access access, Authentication principal, JwtPolicy jwt) {
        if (access == Access.PUBLIC) {
            return true;
        }
        if (!(principal instanceof JwtAuthenticationToken token) || !token.isAuthenticated()) {
            return false;
        }
        boolean operator = hasRole(token, ROLE_OPERADOR_LOGISTICO);
        return switch (access) {
            case OPERATOR -> operator;
            case DRIVER -> hasRole(token, ROLE_REPARTIDOR);
            case OPERATOR_OR_DRIVER -> operator || hasRole(token, ROLE_REPARTIDOR);
            case OPERATOR_OR_ENTREGAS -> operator || technical(token, jwt.entregasClient());
            case OPERATOR_OR_PEDIDOS -> operator || technical(token, jwt.pedidosClient());
            case ENTREGAS -> technical(token, jwt.entregasClient());
            case PUBLIC -> true;
        };
    }

    private static boolean hasRole(Authentication token, String role) {
        return token.getAuthorities().stream().anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role));
    }

    private static boolean technical(JwtAuthenticationToken token, String client) {
        return hasRole(token, ROLE_INTERNAL_SERVICE) && client.equals(token.getToken().getClaims().get("azp"));
    }
}

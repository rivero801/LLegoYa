package backend.llegoya.gateway;

import java.util.function.Predicate;

import org.springframework.cloud.gateway.handler.predicate.AbstractRoutePredicateFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

@Component
class WithoutPedidoIdsRoutePredicateFactory extends AbstractRoutePredicateFactory<Object> {

    WithoutPedidoIdsRoutePredicateFactory() {
        super(Object.class);
    }

    @Override
    public Predicate<ServerWebExchange> apply(Object config) {
        return exchange -> !exchange.getRequest().getQueryParams().containsKey("ids");
    }
}

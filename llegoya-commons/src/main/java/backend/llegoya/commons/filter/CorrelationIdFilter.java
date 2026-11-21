package backend.llegoya.commons.filter;

import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.commons.util.HeaderConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String incomingId = request.getHeader(HeaderConstants.CORRELATION_ID_HEADER);
        String correlationId = (incomingId != null && !incomingId.isBlank())
                ? incomingId.trim()
                : UUID.randomUUID().toString();

        CorrelationIdContext.set(correlationId);
        response.setHeader(HeaderConstants.CORRELATION_ID_HEADER, correlationId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            CorrelationIdContext.clear();
        }
    }
}

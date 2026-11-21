package backend.llegoya.commons.filter;

import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.commons.util.HeaderConstants;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @AfterEach
    void tearDown() {
        CorrelationIdContext.clear();
    }

    @Test
    void conservaCorrelationIdEntranteEnMdcYRespuesta() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/pedidos");
        request.addHeader(HeaderConstants.CORRELATION_ID_HEADER, "corr-test-123");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInsideChain = new AtomicReference<>();

        FilterChain chain = (req, res) -> mdcInsideChain.set(CorrelationIdContext.getCurrent());

        filter.doFilter(request, response, chain);

        assertThat(mdcInsideChain.get()).isEqualTo("corr-test-123");
        assertThat(response.getHeader(HeaderConstants.CORRELATION_ID_HEADER)).isEqualTo("corr-test-123");
        assertThat(CorrelationIdContext.getCurrent()).isNull();
    }

    @Test
    void generaUuidCuandoNoLlegaCabecera() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/entregas");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> mdcInsideChain = new AtomicReference<>();

        FilterChain chain = (req, res) -> mdcInsideChain.set(CorrelationIdContext.getCurrent());

        filter.doFilter(request, response, chain);

        assertThat(mdcInsideChain.get()).isNotBlank();
        assertThat(response.getHeader(HeaderConstants.CORRELATION_ID_HEADER))
                .isEqualTo(mdcInsideChain.get());
        assertThat(CorrelationIdContext.getCurrent()).isNull();
    }
}

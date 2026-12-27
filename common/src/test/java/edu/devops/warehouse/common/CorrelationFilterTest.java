package edu.devops.warehouse.common;

import jakarta.servlet.http.HttpServlet;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class CorrelationFilterTest {
    @Test
    void propagatesProvidedCorrelationId() throws Exception {
        var req = new MockHttpServletRequest();
        String id = "corr-123";
        req.addHeader(CorrelationFilter.HEADER, id);
        var res = new MockHttpServletResponse();
        new CorrelationFilter().doFilter(req, res, new MockFilterChain(new HttpServlet() {
            @Override protected void doGet(jakarta.servlet.http.HttpServletRequest r,
                                           jakarta.servlet.http.HttpServletResponse s) {
                assertEquals(id, MDC.get(CorrelationFilter.MDC_KEY));
            }
        }));
        assertEquals(id, res.getHeader(CorrelationFilter.HEADER));
        assertNull(MDC.get(CorrelationFilter.MDC_KEY));
    }

    @Test
    void generatesCorrelationIdWhenMissing() throws Exception {
        var req = new MockHttpServletRequest();
        var res = new MockHttpServletResponse();
        new CorrelationFilter().doFilter(req, res, new MockFilterChain(new HttpServlet() {
            @Override protected void doGet(jakarta.servlet.http.HttpServletRequest r,
                                           jakarta.servlet.http.HttpServletResponse s) {
                assertNotNull(MDC.get(CorrelationFilter.MDC_KEY));
            }
        }));
        assertNotNull(res.getHeader(CorrelationFilter.HEADER));
    }
}

package com.bidtakeoff.common.trace;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.FilterChain;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();
    private final List<String> seenWhileHandling = new ArrayList<>();
    private final FilterChain chain = (request, response) -> seenWhileHandling.add(RequestId.current());

    @Test
    void usesTheGatewaysIdForTheWholeRequestAndClearsItAfterwards() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Request-Id", "req-123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, chain);

        assertThat(seenWhileHandling).containsExactly("req-123");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("req-123");
        // The thread goes back to the pool; the next request must not inherit this id.
        assertThat(MDC.get("requestId")).isNull();
    }

    @Test
    void makesAnIdWhenTheRequestHasNoneOrOneThatIsNotSafeToLog() throws Exception {
        MockHttpServletResponse plain = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), plain, chain);
        assertThat(plain.getHeader("X-Request-Id")).matches("[0-9a-f-]{36}");

        MockHttpServletRequest injected = new MockHttpServletRequest();
        injected.addHeader("X-Request-Id", "x ERROR forged log line");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(injected, response, chain);
        assertThat(response.getHeader("X-Request-Id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void workCanBeRunUnderAnIdAndThePreviousOneComesBack() {
        MDC.put("requestId", "outer");
        RequestId.with("inner", () -> seenWhileHandling.add(RequestId.current()));
        assertThat(seenWhileHandling).containsExactly("inner");
        assertThat(RequestId.current()).isEqualTo("outer");
        MDC.clear();
    }
}

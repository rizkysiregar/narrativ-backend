package com.rizkysiregar.narrativ.common.web;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RequestTraceFilterTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestTraceFilter.class);
    private final ListAppender<ILoggingEvent> logged = new ListAppender<>();
    private Level originalLevel;

    @BeforeEach
    void attachAppender() {
        originalLevel = logger.getLevel();
        logger.setLevel(Level.ALL);
        logged.start();
        logger.addAppender(logged);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(logged);
        logger.setLevel(originalLevel);
        MDC.clear();
    }

    private RequestTraceFilter filter(RequestTraceFilter.BodyMode mode) {
        return new RequestTraceFilter(new ObjectMapper(), mode);
    }

    private MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRemoteAddr("203.0.113.9");
        return request;
    }

    private MockHttpServletRequest jsonRequest(String json) {
        MockHttpServletRequest request = request("POST", "/auth/login");
        request.setContentType("application/json");
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    /** Runs the filter around a handler that reads the whole body and answers with the given status. */
    private MockHttpServletResponse run(RequestTraceFilter filter, MockHttpServletRequest request, int status) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = (req, res) -> {
            req.getInputStream().readAllBytes();
            ((MockHttpServletResponse) res).setStatus(status);
        };
        filter.doFilter(request, response, chain);
        return response;
    }

    private ILoggingEvent theLine() {
        assertEquals(1, logged.list.size(), "one access log line per request");
        return logged.list.get(0);
    }

    // ----------------------------------------------------------------- one line per request

    @Test
    void aSuccessfulRequestIsOneInfoLineWithoutItsBody() throws Exception {
        run(filter(RequestTraceFilter.BodyMode.ERRORS), jsonRequest("{\"a\":1}"), 200);

        ILoggingEvent line = theLine();
        assertEquals(Level.INFO, line.getLevel());
        String text = line.getFormattedMessage();
        assertTrue(text.startsWith("HTTP.REQUEST id="), text);
        assertTrue(text.contains("method=POST path=/auth/login"), text);
        assertTrue(text.contains("status=200"), text);
        assertTrue(text.contains("ip=203.0.113.9"), text);
        assertTrue(text.contains("body=[not logged]"), text);
        // headers and the forwarding chain are for failures only
        assertFalse(text.contains("headers="), text);
    }

    @Test
    void healthAndMetricsProbesAreNotLogged() throws Exception {
        MockHttpServletResponse response = run(filter(RequestTraceFilter.BodyMode.ALWAYS),
                request("GET", "/actuator/health"), 200);

        assertEquals(200, response.getStatus());
        assertTrue(logged.list.isEmpty());
    }

    @Test
    void aClientErrorIsAWarningWithTheHeadersAndTheForwardingChain() throws Exception {
        MockHttpServletRequest request = request("GET", "/posts/1");
        request.addHeader("X-Forwarded-For", "198.51.100.1");
        request.addHeader("X-Real-IP", "198.51.100.2");
        request.addHeader("Forwarded", "for=198.51.100.3");
        request.addHeader("User-Agent", "test-agent");

        run(filter(RequestTraceFilter.BodyMode.ERRORS), request, 404);

        ILoggingEvent line = theLine();
        assertEquals(Level.WARN, line.getLevel());
        String text = line.getFormattedMessage();
        assertTrue(text.contains("status=404"), text);
        assertTrue(text.contains("forwardedFor=198.51.100.1"), text);
        assertTrue(text.contains("realIp=198.51.100.2"), text);
        assertTrue(text.contains("forwarded=for=198.51.100.3"), text);
        assertTrue(text.contains("test-agent"), text);
    }

    @Test
    void aServerErrorIsAnErrorLine() throws Exception {
        run(filter(RequestTraceFilter.BodyMode.ERRORS), request("GET", "/posts/1"), 500);

        assertEquals(Level.ERROR, theLine().getLevel());
    }

    // ----------------------------------------------------------------- the request id

    @Test
    void aWellFormedRequestIdIsKeptAndAnsweredAndAvailableToTheRestOfTheRequest() throws Exception {
        MockHttpServletRequest request = request("GET", "/posts");
        request.addHeader("X-Request-ID", "abc-123_X.y");
        AtomicReference<String> seenInChain = new AtomicReference<>();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(RequestTraceFilter.BodyMode.NEVER).doFilter(request, response, (req, res) -> seenInChain.set(MDC.get("requestId")));

        assertEquals("abc-123_X.y", response.getHeader("X-Request-ID"));
        assertEquals("abc-123_X.y", seenInChain.get());
        assertTrue(theLine().getFormattedMessage().contains("id=abc-123_X.y"));
        assertNull(MDC.get("requestId"), "the id is cleared when the request ends");
    }

    @Test
    void aSuppliedRequestIdThatCouldForgeALogLineIsReplacedByAGeneratedOne() throws Exception {
        MockHttpServletRequest request = request("GET", "/posts");
        request.addHeader("X-Request-ID", "x\nHTTP.REQUEST id=forged status=200");

        MockHttpServletResponse response = run(filter(RequestTraceFilter.BodyMode.NEVER), request, 200);

        String id = response.getHeader("X-Request-ID");
        assertTrue(id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), id);
        assertFalse(theLine().getFormattedMessage().contains("forged"));
    }

    @Test
    void aRequestIdWithCharactersOutsideTheAllowedSetIsReplacedEvenWithoutLineBreaks() throws Exception {
        for (String unsafe : new String[]{"has space", "<script>alert(1)</script>", "a=b&c=d", "id;drop"}) {
            MockHttpServletRequest request = request("GET", "/posts");
            request.addHeader("X-Request-ID", unsafe);

            MockHttpServletResponse response = run(filter(RequestTraceFilter.BodyMode.NEVER), request, 200);

            assertEquals(36, response.getHeader("X-Request-ID").length(), unsafe);
        }
    }

    @Test
    void aMissingOrTooLongRequestIdGetsAGeneratedOne() throws Exception {
        MockHttpServletResponse none = run(filter(RequestTraceFilter.BodyMode.NEVER), request("GET", "/a"), 200);
        MockHttpServletRequest longId = request("GET", "/b");
        longId.addHeader("X-Request-ID", "a".repeat(81));
        MockHttpServletResponse tooLong = run(filter(RequestTraceFilter.BodyMode.NEVER), longId, 200);

        assertEquals(36, none.getHeader("X-Request-ID").length());
        assertEquals(36, tooLong.getHeader("X-Request-ID").length());
    }

    @Test
    void theUserIdOfTheRequestIsLoggedAndThenCleared() throws Exception {
        MockHttpServletRequest request = request("GET", "/posts");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter(RequestTraceFilter.BodyMode.NEVER).doFilter(request, response, (req, res) -> MDC.put(RequestTraceFilter.USER_ID_MDC_KEY, "user-42"));

        assertTrue(theLine().getFormattedMessage().contains("userId=user-42"));
        assertNull(MDC.get(RequestTraceFilter.USER_ID_MDC_KEY));
    }

    // ----------------------------------------------------------------- the body

    @Test
    void secretsInAJsonBodyAreRedactedAtEveryDepth() throws Exception {
        String json = "{\"username\":\"budi\",\"password\":\"hunter2\",\"profile\":{\"email\":\"b@x.com\",\"city\":\"Medan\"},"
                + "\"devices\":[{\"pushToken\":\"t-1\",\"os\":\"android\"}],\"otpCode\":\"123456\"}";

        run(filter(RequestTraceFilter.BodyMode.ERRORS), jsonRequest(json), 400);

        String text = theLine().getFormattedMessage();
        assertTrue(text.contains("\"username\":\"budi\""), text);
        assertTrue(text.contains("\"city\":\"Medan\""), text);
        assertTrue(text.contains("\"os\":\"android\""), text);
        for (String secret : new String[]{"hunter2", "b@x.com", "t-1", "123456"}) {
            assertFalse(text.contains(secret), secret + " leaked: " + text);
        }
        assertEquals(4, text.split("\\[REDACTED]", -1).length - 1);
    }

    @Test
    void alwaysLogsTheBodyOfASuccessfulRequestAndNeverNeverDoes() throws Exception {
        run(filter(RequestTraceFilter.BodyMode.ALWAYS), jsonRequest("{\"a\":1}"), 200);
        assertTrue(theLine().getFormattedMessage().contains("body={\"a\":1}"));

        logged.list.clear();
        run(filter(RequestTraceFilter.BodyMode.NEVER), jsonRequest("{\"a\":1}"), 400);
        assertTrue(theLine().getFormattedMessage().contains("body=[not logged]"));
    }

    @Test
    void bodiesThatCannotBeLoggedSafelyAreSummarisedInstead() throws Exception {
        RequestTraceFilter filter = filter(RequestTraceFilter.BodyMode.ALWAYS);

        run(filter, request("GET", "/posts"), 200);
        MockHttpServletRequest text = request("POST", "/x");
        text.setContentType("text/plain");
        text.setContent("password=hunter2".getBytes(StandardCharsets.UTF_8));
        run(filter, text, 200);
        run(filter, jsonRequest("{broken"), 200);
        run(filter, jsonRequest("{\"blob\":\"" + "x".repeat(9000) + "\"}"), 200);

        List<String> lines = logged.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertTrue(lines.get(0).contains("body=[empty or unread]"), lines.get(0));
        assertTrue(lines.get(1).contains("body=[omitted: non-JSON body]"), lines.get(1));
        assertFalse(lines.get(1).contains("hunter2"));
        assertTrue(lines.get(2).contains("body=[unparseable JSON]"), lines.get(2));
        assertTrue(lines.get(3).contains("body=[omitted: body exceeds 8 KB logging limit]"), lines.get(3));
    }

    @Test
    void aChunkedBodyWithoutAContentLengthIsStillCutAtTheLoggingLimit() throws Exception {
        // no Content-Length to go by: only what the wrapper managed to cache tells the body is too big
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/x") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.setContentType("application/json");
        request.setContent(("{\"blob\":\"" + "x".repeat(9000) + "\"}").getBytes(StandardCharsets.UTF_8));

        run(filter(RequestTraceFilter.BodyMode.ALWAYS), request, 200);

        assertTrue(theLine().getFormattedMessage().contains("body=[omitted: body exceeds 8 KB logging limit]"));
    }

    @Test
    void aContainerThatHidesTheHeaderNamesStillGetsItsFailureLogged() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/x") {
            @Override
            public java.util.Enumeration<String> getHeaderNames() {
                return null;
            }
        };

        run(filter(RequestTraceFilter.BodyMode.NEVER), request, 500);

        assertTrue(theLine().getFormattedMessage().contains("headers={}"));
    }

    // ----------------------------------------------------------------- query and headers

    @Test
    void secretsInTheQueryStringAreRedactedWhateverTheCaseOrEncodingOfTheName() throws Exception {
        MockHttpServletRequest request = request("GET", "/verify");
        request.setQueryString("page=2&Token=abc&to%6Ben=def&email=a@b.c&flag&api_key=k&q=hello");

        run(filter(RequestTraceFilter.BodyMode.NEVER), request, 200);

        String text = theLine().getFormattedMessage();
        assertTrue(text.contains("query=page=2&Token=[REDACTED]&to%6Ben=[REDACTED]&email=[REDACTED]&flag&api_key=[REDACTED]&q=hello"), text);
        for (String secret : new String[]{"abc", "def", "a@b.c", "=k&"}) {
            assertFalse(text.contains(secret), secret + " leaked: " + text);
        }
    }

    @Test
    void aMalformedQueryNameIsStillLoggedWithoutFailingTheRequest() throws Exception {
        MockHttpServletRequest request = request("GET", "/search");
        request.setQueryString("100%=x&ok=1");

        MockHttpServletResponse response = run(filter(RequestTraceFilter.BodyMode.NEVER), request, 200);

        assertEquals(200, response.getStatus());
        assertTrue(theLine().getFormattedMessage().contains("query=100%=x&ok=1"));
    }

    @Test
    void lineBreaksInThePathAndQueryCannotStartAForgedLogLine() throws Exception {
        MockHttpServletRequest request = request("GET", "/a\nHTTP.REQUEST id=forged");
        request.setQueryString("q=x\r\nHTTP.REQUEST id=forged2");

        run(filter(RequestTraceFilter.BodyMode.NEVER), request, 200);

        String text = theLine().getFormattedMessage();
        assertFalse(text.contains("\n") || text.contains("\r"), text);
    }

    @Test
    void longValuesAreCutAndSensitiveHeadersAreRedactedInAFailedRequest() throws Exception {
        MockHttpServletRequest request = request("GET", "/posts");
        request.addHeader("Authorization", "Bearer secret-jwt");
        request.addHeader("Cookie", "session=secret-cookie");
        request.addHeader("X-Api-Key", "secret-key");
        request.addHeader("X-Note", "n".repeat(600));
        request.setQueryString("q=" + "v".repeat(700));

        run(filter(RequestTraceFilter.BodyMode.NEVER), request, 401);

        String text = theLine().getFormattedMessage();
        for (String secret : new String[]{"secret-jwt", "secret-cookie", "secret-key"}) {
            assertFalse(text.contains(secret), secret + " leaked");
        }
        assertTrue(text.contains("\"Authorization\"") || text.contains("Authorization="), text);
        assertTrue(text.contains("[REDACTED]"), text);
        assertTrue(text.contains("n".repeat(512) + "..."), "a header value is cut at 512 characters");
        assertFalse(text.contains("n".repeat(513)));
    }
}

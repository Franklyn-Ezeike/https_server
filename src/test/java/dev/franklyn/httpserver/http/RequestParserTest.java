package dev.franklyn.httpserver.http;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.nio.ByteBuffer;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class RequestParserTest {
    private final RequestParser parser = new RequestParser();

    private void feed(String text) {
        parser.feed(ByteBuffer.wrap(text.getBytes(UTF_8)));
    }

    private HttpStatus failureOf(String input) {
        feed(input);
        return catchThrowableOfType(ParseException.class, parser::poll).status();
    }

    @Test
    void parsesRequestLineQueryAndHeaders() throws Exception {
        feed("GET /a/b?x=1&x=2&name=a%20b HTTP/1.1\r\nHost: h\r\nX-Test:  v \r\n\r\n");

        HttpRequest request = parser.poll().orElseThrow();

        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.path()).isEqualTo("/a/b");
        assertThat(request.query().get("x")).containsExactly("1", "2");
        assertThat(request.query().get("name")).containsExactly("a b");
        assertThat(request.version()).isEqualTo("HTTP/1.1");
        assertThat(request.header("x-test")).contains("v");
        assertThat(request.body()).isEmpty();
        assertThat(parser.hasPartialRequest()).isFalse();
    }

    @Test
    void headerNamesIgnoreCase() throws Exception {
        feed("POST / HTTP/1.1\r\nhOsT: h\r\ncontent-LENGTH: 2\r\n\r\nhi");

        HttpRequest request = parser.poll().orElseThrow();

        assertThat(request.header("Content-Length")).contains("2");
        assertThat(request.body()).asString(UTF_8).isEqualTo("hi");
    }

    @Test
    void contentLengthCountsBytesNotCharacters() throws Exception {
        feed("POST / HTTP/1.1\r\nHost: h\r\nContent-Length: 6\r\n\r\néé€x");

        assertThat(parser.poll().orElseThrow().body()).hasSize(6);
        assertThat(parser.hasPartialRequest()).isTrue();
    }

    @Test
    void acceptsEverySplitPointOfHeadersAndBody() throws Exception {
        byte[] bytes = "POST /p HTTP/1.1\r\nHost: h\r\nContent-Length: 5\r\n\r\nhello".getBytes(UTF_8);
        for (int split = 1; split < bytes.length; split++) {
            RequestParser split2 = new RequestParser();
            split2.feed(ByteBuffer.wrap(bytes, 0, split));
            assertThat(split2.poll()).isEmpty();
            split2.feed(ByteBuffer.wrap(bytes, split, bytes.length - split));
            assertThat(split2.poll().orElseThrow().body()).asString(UTF_8).isEqualTo("hello");
        }
    }

    @Test
    void acceptsOneByteAtATime() throws Exception {
        byte[] bytes = "POST /p HTTP/1.1\r\nHost: h\r\nContent-Length: 3\r\n\r\nabc".getBytes(UTF_8);
        Optional<HttpRequest> result = Optional.empty();
        for (byte b : bytes) {
            assertThat(result).isEmpty();
            parser.feed(ByteBuffer.wrap(new byte[] {b}));
            result = parser.poll();
        }
        assertThat(result).isPresent();
    }

    @Test
    void returnsPipelinedRequestsInOrder() throws Exception {
        feed("POST /1 HTTP/1.1\r\nHost: h\r\nContent-Length: 1\r\n\r\nAGET /2 HTTP/1.1\r\nHost: h\r\n\r\n");

        assertThat(parser.poll().orElseThrow().path()).isEqualTo("/1");
        assertThat(parser.poll().orElseThrow().path()).isEqualTo("/2");
        assertThat(parser.poll()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "GARBAGE\r\n\r\n",
        "GET  / HTTP/1.1\r\nHost: h\r\n\r\n",
        "GET nopath HTTP/1.1\r\nHost: h\r\n\r\n",
        "GET / HTTP/1.1\nHost: h\n\n",
        "GET / HTTP/1.1\r\n\r\n",
        "GET / HTTP/1.1\r\nHost: a\r\nHost: b\r\n\r\n",
        "GET / HTTP/1.1\r\nHost : h\r\n\r\n",
        "GET / HTTP/1.1\r\nHost: h\r\n folded\r\n\r\n",
        "GET / HTTP/1.1\r\nHost: h\r\nNoColon\r\n\r\n",
        "GET / HTTP/1.1\r\nHost: h\r\nX: a\rb\r\n\r\n",
        "GET /?a=%zz HTTP/1.1\r\nHost: h\r\n\r\n",
        "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: -1\r\n\r\n",
        "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: abc\r\n\r\n",
        "POST / HTTP/1.1\r\nHost: h\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\n",
        "POST / HTTP/1.1\r\nHost: h\r\nTransfer-Encoding: chunked\r\n\r\n",
    })
    void rejectsMalformedInputWith400(String input) {
        assertThat(failureOf(input)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HTTP/2.0", "HTTP/0.9", "HTTP/1.2"})
    void rejectsUnsupportedVersionWith505(String version) {
        assertThat(failureOf("GET / " + version + "\r\nHost: h\r\n\r\n"))
                .isEqualTo(HttpStatus.VERSION_NOT_SUPPORTED);
    }

    @Test
    void rejectsOversizedHeadersWith431EvenBeforeTheyEnd() {
        assertThat(failureOf("GET / HTTP/1.1\r\nHost: h\r\nX: " + "a".repeat(9000)))
                .isEqualTo(HttpStatus.HEADERS_TOO_LARGE);
    }

    @Test
    void acceptsHeadOfExactlyTheLimit() throws Exception {
        String start = "GET / HTTP/1.1\r\nHost: h\r\nX: ";
        feed(start + "a".repeat(RequestParser.MAX_HEAD_BYTES - start.length() - 4) + "\r\n\r\n");

        assertThat(parser.poll()).isPresent();
    }

    @ParameterizedTest
    @CsvSource({"1048577", "99999999999999999999"})
    void rejectsOversizedBodyWith413(String length) {
        assertThat(failureOf("POST / HTTP/1.1\r\nHost: h\r\nContent-Length: " + length + "\r\n\r\n"))
                .isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
    }

    @Test
    void keepAliveDependsOnVersionAndConnectionHeader() throws Exception {
        feed("GET / HTTP/1.1\r\nHost: h\r\n\r\n"
                + "GET / HTTP/1.1\r\nHost: h\r\nConnection: Close\r\n\r\n"
                + "GET / HTTP/1.0\r\n\r\n"
                + "GET / HTTP/1.0\r\nConnection: keep-alive\r\n\r\n");

        assertThat(parser.poll().orElseThrow().wantsKeepAlive()).isTrue();
        assertThat(parser.poll().orElseThrow().wantsKeepAlive()).isFalse();
        assertThat(parser.poll().orElseThrow().wantsKeepAlive()).isFalse();
        assertThat(parser.poll().orElseThrow().wantsKeepAlive()).isTrue();
    }
}

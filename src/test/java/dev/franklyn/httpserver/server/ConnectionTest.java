package dev.franklyn.httpserver.server;

import static org.assertj.core.api.Assertions.assertThat;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Connection behaviour that every mode must share. */
class ConnectionTest {
    private static final String GET = "GET /a HTTP/1.1\r\nHost: h\r\n\r\n";

    private Server server;

    private int start(Mode mode) throws IOException {
        ServerConfig config = ServerConfig.defaults().withPort(0)
                .withTimeouts(Duration.ofMillis(600), Duration.ofMillis(600));
        server = mode.create(config, request -> {
            if (request.path().equals("/boom")) {
                throw new IllegalStateException("boom");
            }
            return HttpResponse.status(HttpStatus.OK).body(request.path().getBytes()).build();
        }, AccessLog.off());
        server.start();
        return server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void reusesAKeptAliveConnection(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            for (int i = 0; i < 3; i++) {
                client.send(GET);
                assertThat(client.read().body()).isEqualTo("/a");
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void answersPipelinedRequestsInOrder(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send(GET + GET.replace("/a", "/b"));

            assertThat(client.read().body()).isEqualTo("/a");
            assertThat(client.read().body()).isEqualTo("/b");
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void honoursConnectionClose(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send("GET /a HTTP/1.1\r\nHost: h\r\nConnection: close\r\n\r\n");

            assertThat(client.read().headers()).containsEntry("Connection", "close");
            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void closesIdleConnectionsSilently(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send(GET);
            client.read();

            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void answers408WhenARequestStalls(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send("GET /a HTTP/1.1\r\nHo");

            assertThat(client.read().status()).isEqualTo(408);
            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void reportsParseErrorsAndCloses(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send("nonsense\r\n\r\n");

            assertThat(client.read().status()).isEqualTo(400);
            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void deliversThe413EvenWhileTheClientIsStillSending(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send("POST /a HTTP/1.1\r\nHost: h\r\nContent-Length: 2000000\r\n\r\n" + "x".repeat(200_000));

            assertThat(client.read().status()).isEqualTo(413);
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void turnsHandlerFailuresInto500(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send(GET.replace("/a", "/boom"));

            assertThat(client.read().status()).isEqualTo(500);
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void servesTwoHundredParallelRequests(Mode mode) throws Exception {
        int port = start(mode);
        try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            var futures = new ArrayList<CompletableFuture<java.net.http.HttpResponse<String>>>();
            for (int i = 0; i < 200; i++) {
                var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/" + i))
                        .timeout(Duration.ofSeconds(20)).build();
                futures.add(http.sendAsync(request, BodyHandlers.ofString()));
            }
            for (int i = 0; i < futures.size(); i++) {
                var response = futures.get(i).get();
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).isEqualTo("/" + i);
            }
        }
    }
}

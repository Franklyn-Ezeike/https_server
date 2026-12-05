package dev.franklyn.httpserver.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.ConnectException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ShutdownAndLimitsTest {
    private static final String GET = "GET /a HTTP/1.1\r\nHost: h\r\n\r\n";

    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ByteArrayOutputStream logged = new ByteArrayOutputStream();
    private Server server;

    private int start(Mode mode, ServerConfig config) throws IOException {
        server = mode.create(config.withPort(0), request -> {
            if (request.path().equals("/slow")) {
                entered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            return HttpResponse.status(HttpStatus.OK).text("done").build();
        }, AccessLog.to(new PrintStream(logged, true)));
        server.start();
        return server.port();
    }

    private static ServerConfig longTimeouts() {
        return ServerConfig.defaults().withTimeouts(Duration.ofSeconds(30), Duration.ofSeconds(30));
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop();
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void finishesARunningRequestBeforeStopping(Mode mode) throws Exception {
        int port = start(mode, longTimeouts());
        try (RawClient client = new RawClient(port)) {
            client.send(GET.replace("/a", "/slow"));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

            CompletableFuture<Void> stopped = CompletableFuture.runAsync(server::stop);
            Thread.sleep(100);
            assertThat(stopped).isNotDone();
            release.countDown();

            var response = client.read();
            assertThat(response.body()).isEqualTo("done");
            assertThat(response.headers()).containsEntry("Connection", "close");
            stopped.get(3, TimeUnit.SECONDS);
        }
        assertThatThrownBy(() -> new RawClient(port)).isInstanceOf(ConnectException.class);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void finishesAHalfReceivedRequestBeforeStopping(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode, longTimeouts()))) {
            client.send(GET);
            client.read();
            client.send(GET.substring(0, 10));
            Thread.sleep(100);

            CompletableFuture<Void> stopped = CompletableFuture.runAsync(server::stop);
            Thread.sleep(100);
            client.send(GET.substring(10));

            assertThat(client.read().status()).isEqualTo(200);
            stopped.get(3, TimeUnit.SECONDS);
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void closesIdleConnectionsAtOnceWhenStopping(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode, longTimeouts()))) {
            client.send(GET);
            client.read();

            CompletableFuture.runAsync(server::stop).get(2, TimeUnit.SECONDS);

            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void forcesStalledConnectionsClosedAfterTheGracePeriod(Mode mode) throws Exception {
        int port = start(mode, longTimeouts().withShutdownGrace(Duration.ofMillis(300)));
        try (RawClient client = new RawClient(port)) {
            client.send("GET /a HT");
            Thread.sleep(100);

            CompletableFuture.runAsync(server::stop).get(3, TimeUnit.SECONDS);

            assertThat(client.isClosedByServer()).isTrue();
        }
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void refusesConnectionsOverTheLimitWith503(Mode mode) throws Exception {
        int port = start(mode, longTimeouts().withMaxConnections(1));
        try (RawClient first = new RawClient(port)) {
            first.send(GET);
            first.read();
            try (RawClient second = new RawClient(port)) {
                second.send(GET);
                assertThat(second.read().status()).isEqualTo(503);
            }
            first.send(GET);
            assertThat(first.read().status()).isEqualTo(200);
        }
        assertThat(statusOnceSlotIsFree(port)).isEqualTo(200);
    }

    private static int statusOnceSlotIsFree(int port) throws Exception {
        int status = 503;
        for (int attempt = 0; attempt < 50 && status == 503; attempt++) {
            Thread.sleep(50);
            try (RawClient client = new RawClient(port)) {
                client.send(GET);
                status = client.read().status();
            }
        }
        return status;
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void logsMethodPathStatusAndLatency(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode, longTimeouts()))) {
            client.send(GET);
            client.read();
        }
        assertThat(logged.toString()).containsPattern("method=GET path=/a status=200 latency_ms=\\d+\\.\\d{3}");
    }
}

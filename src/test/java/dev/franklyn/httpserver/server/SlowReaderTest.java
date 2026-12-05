package dev.franklyn.httpserver.server;

import static org.assertj.core.api.Assertions.assertThat;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Responses far larger than socket buffers, to force partial writes. */
class SlowReaderTest {
    @ParameterizedTest
    @EnumSource(Mode.class)
    void survivesPartialWritesWithoutBlockingOthers(Mode mode) throws Exception {
        byte[] large = new byte[16_000_000];
        new Random(7).nextBytes(large);
        Server server = mode.create(ServerConfig.defaults().withPort(0),
                request -> HttpResponse.status(HttpStatus.OK)
                        .body(request.path().equals("/large") ? large : new byte[0])
                        .build(),
                AccessLog.off());
        server.start();
        try (RawClient slow = new RawClient(server.port()); RawClient other = new RawClient(server.port())) {
            String get = "GET /large HTTP/1.1\r\nHost: h\r\n\r\n";
            slow.send(get + get);
            Thread.sleep(200);

            other.send("GET /small HTTP/1.1\r\nHost: h\r\n\r\n");
            assertThat(other.read().status()).isEqualTo(200);

            for (int i = 0; i < 2; i++) {
                assertThat(slow.read().body().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))
                        .isEqualTo(large);
            }
        } finally {
            server.stop();
        }
    }
}

package dev.franklyn.httpserver.server;

import static org.assertj.core.api.Assertions.assertThat;

import dev.franklyn.httpserver.handlers.BuiltinHandlers;
import dev.franklyn.httpserver.handlers.StaticFileHandler;
import dev.franklyn.httpserver.routing.Router;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RoutesAndFilesTest {
    @TempDir
    Path temp;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private Server server;

    private int start(Mode mode) throws IOException {
        Path root = Files.createDirectories(temp.resolve("root"));
        Files.writeString(root.resolve("index.html"), "<p>home</p>");
        Files.writeString(root.resolve("a b+c.txt"), "spaced");
        Files.writeString(temp.resolve("secret.txt"), "secret");
        Files.createSymbolicLink(root.resolve("link.txt"), temp.resolve("secret.txt"));
        byte[] large = new byte[5_000_000];
        new Random(1).nextBytes(large);
        Files.write(root.resolve("large.bin"), large);

        Router router = BuiltinHandlers.register(new Router()).fallback(new StaticFileHandler(root));
        server = mode.create(ServerConfig.defaults().withPort(0), router, AccessLog.off());
        server.start();
        return server.port();
    }

    @AfterEach
    void stop() {
        server.stop();
        http.close();
    }

    private HttpResponse<String> send(int port, String method, String path, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, BodyPublishers.ofString(body))
                .build();
        return http.send(request, BodyHandlers.ofString());
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void healthReturnsJson(Mode mode) throws Exception {
        var response = send(start(mode), "GET", "/health", "");

        assertThat(response.body()).isEqualTo("{\"status\":\"ok\"}");
        assertThat(response.headers().firstValue("Content-Type")).contains("application/json");
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void echoReturnsALargeBodyUnchanged(Mode mode) throws Exception {
        String body = "é".repeat(500_000);

        assertThat(send(start(mode), "POST", "/echo", body).body()).isEqualTo(body);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void wrongMethodGives405WithAllow(Mode mode) throws Exception {
        int port = start(mode);

        var echo = send(port, "GET", "/echo", "");
        assertThat(echo.statusCode()).isEqualTo(405);
        assertThat(echo.headers().firstValue("Allow")).contains("POST");
        assertThat(send(port, "DELETE", "/health", "").headers().firstValue("Allow")).contains("GET, HEAD");
        assertThat(send(port, "DELETE", "/index.html", "").statusCode()).isEqualTo(405);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void unknownPathGives404(Mode mode) throws Exception {
        int port = start(mode);

        assertThat(send(port, "GET", "/missing", "").statusCode()).isEqualTo(404);
        assertThat(send(port, "GET", "/index.html/more", "").statusCode()).isEqualTo(404);
        assertThat(send(port, "POST", "/missing", "x").statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void servesFilesWithMimeTypes(Mode mode) throws Exception {
        int port = start(mode);

        var index = send(port, "GET", "/", "");
        assertThat(index.body()).isEqualTo("<p>home</p>");
        assertThat(index.headers().firstValue("Content-Type")).contains("text/html; charset=utf-8");
        assertThat(send(port, "GET", "/a%20b+c.txt", "").body()).isEqualTo("spaced");
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void servesALargeFileIntact(Mode mode) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + start(mode) + "/large.bin")).build();

        assertThat(http.send(request, BodyHandlers.ofByteArray()).body())
                .isEqualTo(Files.readAllBytes(temp.resolve("root/large.bin")));
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void headSendsHeadersOnly(Mode mode) throws Exception {
        try (RawClient client = new RawClient(start(mode))) {
            client.send("HEAD /index.html HTTP/1.1\r\nHost: h\r\n\r\n");
            assertThat(client.read(false).headers()).containsEntry("Content-Length", "11");

            // The next response starting cleanly proves no body followed the HEAD.
            client.send("GET /health HTTP/1.1\r\nHost: h\r\n\r\n");
            assertThat(client.read().status()).isEqualTo(200);
        }
    }

    // Raw sockets, because HttpClient may normalise ".." before sending.
    @ParameterizedTest
    @EnumSource(Mode.class)
    void blocksPathTraversalWith403(Mode mode) throws Exception {
        List<String> attacks = List.of("/../secret.txt", "/%2e%2e/secret.txt", "/..%2fsecret.txt",
                "/a/..%5c..%5csecret.txt", "/link.txt");
        int port = start(mode);
        for (String path : attacks) {
            try (RawClient client = new RawClient(port)) {
                client.send("GET " + path + " HTTP/1.1\r\nHost: h\r\n\r\n");

                var response = client.read();
                assertThat(response.status()).as(path).isEqualTo(403);
                assertThat(response.body()).doesNotContain("secret");
            }
        }
    }
}

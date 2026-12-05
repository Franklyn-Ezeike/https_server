package dev.franklyn.httpserver.server;

import static org.assertj.core.api.Assertions.assertThat;

import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import org.junit.jupiter.api.Test;

class SingleThreadServerTest {
    @Test
    void answersARealClient() throws Exception {
        Server server = new SingleThreadServer(0,
                request -> HttpResponse.status(HttpStatus.OK).text(request.path()).build());
        server.start();
        try (HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + server.port() + "/x")).build();
            var response = client.send(request, BodyHandlers.ofString());

            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("/x");
        } finally {
            server.stop();
        }
    }
}

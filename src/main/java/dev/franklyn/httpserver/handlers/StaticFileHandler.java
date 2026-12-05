package dev.franklyn.httpserver.handlers;

import dev.franklyn.httpserver.http.HttpRequest;
import dev.franklyn.httpserver.http.HttpResponse;
import dev.franklyn.httpserver.http.HttpStatus;
import dev.franklyn.httpserver.routing.Handler;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Arrays;

/** Serves files below a root directory. Files are read fully into memory. */
public final class StaticFileHandler implements Handler {
    private final Path root;

    public StaticFileHandler(Path root) throws IOException {
        this.root = root.toRealPath();
    }

    @Override
    public HttpResponse handle(HttpRequest request) {
        String path;
        try {
            // Decode before checking, or "%2e%2e" would slip past. "+" is literal in a path.
            path = URLDecoder.decode(request.path().replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return HttpResponse.error(HttpStatus.BAD_REQUEST);
        }
        if (Arrays.asList(path.split("[/\\\\]")).contains("..")) {
            return HttpResponse.error(HttpStatus.FORBIDDEN);
        }
        try {
            return serve(request.method(), path);
        } catch (InvalidPathException e) {
            return HttpResponse.error(HttpStatus.BAD_REQUEST);
        } catch (IOException e) {
            // Missing files, and paths such as "file.txt/more".
            return HttpResponse.error(HttpStatus.NOT_FOUND);
        }
    }

    private HttpResponse serve(String method, String path) throws IOException {
        Path file = root.resolve(path.replaceFirst("^/+", "")).toRealPath();
        if (Files.isDirectory(file)) {
            file = file.resolve("index.html").toRealPath();
        }
        // toRealPath follows symlinks, so this also stops a link that points outside the root.
        if (!file.startsWith(root)) {
            return HttpResponse.error(HttpStatus.FORBIDDEN);
        }
        if (!Files.isRegularFile(file)) {
            return HttpResponse.error(HttpStatus.NOT_FOUND);
        }
        if (!method.equals("GET") && !method.equals("HEAD")) {
            return HttpResponse.error(HttpStatus.METHOD_NOT_ALLOWED).withHeader("Allow", "GET, HEAD");
        }
        return HttpResponse.status(HttpStatus.OK)
                .header("Content-Type", MimeTypes.forFileName(file.getFileName().toString()))
                .body(Files.readAllBytes(file))
                .build();
    }
}

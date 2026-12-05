package dev.franklyn.httpserver;

import dev.franklyn.httpserver.server.Mode;
import dev.franklyn.httpserver.server.ServerConfig;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/** Parsed command line. */
record CliOptions(Mode mode, ServerConfig config, Optional<Path> root, boolean accessLog) {
    static final String USAGE = "usage: [--port=N] [--mode=pool|nio] [--threads=N] [--root=DIR]"
            + " [--max-connections=N] [--access-log=on|off]";

    /** Accepts both {@code --name=value} and {@code --name value}. */
    static CliOptions parse(String... args) {
        Mode mode = Mode.POOL;
        ServerConfig config = ServerConfig.defaults();
        Optional<Path> root = Optional.empty();
        boolean accessLog = true;
        for (int i = 0; i < args.length; i++) {
            String name = args[i];
            String value;
            int equals = name.indexOf('=');
            if (equals >= 0) {
                value = name.substring(equals + 1);
                name = name.substring(0, equals);
            } else if (i + 1 < args.length) {
                value = args[++i];
            } else {
                throw new IllegalArgumentException("missing value for " + name);
            }
            switch (name) {
                case "--port" -> config = config.withPort(number(name, value, 0, 65535));
                case "--threads" -> config = config.withThreads(number(name, value, 1, 10_000));
                case "--mode" -> mode = Mode.valueOf(value.toUpperCase(Locale.ROOT));
                case "--root" -> root = Optional.of(Path.of(value));
                case "--max-connections" ->
                        config = config.withMaxConnections(number(name, value, 1, 1_000_000));
                case "--access-log" -> accessLog = onOrOff(name, value);
                default -> throw new IllegalArgumentException("unknown option " + name);
            }
        }
        return new CliOptions(mode, config, root, accessLog);
    }

    private static boolean onOrOff(String name, String value) {
        if (!value.equals("on") && !value.equals("off")) {
            throw new IllegalArgumentException(name + " must be on or off");
        }
        return value.equals("on");
    }

    private static int number(String name, String value, int min, int max) {
        int number = Integer.parseInt(value);
        if (number < min || number > max) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max);
        }
        return number;
    }
}

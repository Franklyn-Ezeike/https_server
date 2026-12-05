package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.routing.Handler;

/** The available concurrency models. */
public enum Mode {
    POOL,
    NIO;

    public Server create(ServerConfig config, Handler handler, AccessLog log) {
        return switch (this) {
            case POOL -> new PoolServer(config, handler, log);
            case NIO -> new NioServer(config, handler, log);
        };
    }
}

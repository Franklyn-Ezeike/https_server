package dev.franklyn.httpserver.server;

import dev.franklyn.httpserver.routing.Handler;

/** The available concurrency models. */
public enum Mode {
    POOL;

    public Server create(ServerConfig config, Handler handler, AccessLog log) {
        return new PoolServer(config, handler, log);
    }
}

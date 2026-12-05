package dev.franklyn.httpserver.server;

/** Bytes to write, and whether the connection stays open afterwards. */
record Reply(byte[] bytes, boolean keepAlive) {
}

package dev.franklyn.httpserver.http;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A growable FIFO of bytes: append at the back, consume from the front. */
final class ByteQueue {
    private byte[] data = new byte[1024];
    private int start;
    private int end;

    void append(ByteBuffer source) {
        int incoming = source.remaining();
        ensureRoom(incoming);
        source.get(data, end, incoming);
        end += incoming;
    }

    int size() {
        return end - start;
    }

    byte get(int index) {
        return data[start + index];
    }

    String latin1(int length) {
        return new String(data, start, length, StandardCharsets.ISO_8859_1);
    }

    byte[] take(int length) {
        byte[] taken = Arrays.copyOfRange(data, start, start + length);
        discard(length);
        return taken;
    }

    void discard(int length) {
        start += length;
        if (start == end) {
            start = 0;
            end = 0;
        }
    }

    private void ensureRoom(int incoming) {
        if (end + incoming <= data.length) {
            return;
        }
        int size = size();
        byte[] target = data;
        if (size + incoming > data.length) {
            target = new byte[Math.max(data.length * 2, size + incoming)];
        }
        System.arraycopy(data, start, target, 0, size);
        data = target;
        start = 0;
        end = size;
    }
}

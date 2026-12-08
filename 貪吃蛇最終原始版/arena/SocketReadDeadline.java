package arena;

import java.io.FilterInputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;

/** A deadline for the whole handshake/frame/command, even when bytes arrive slowly. */
final class SocketReadDeadline extends FilterInputStream {
    private final Socket socket;
    private long deadline;
    private int lastTimeout;

    SocketReadDeadline(Socket socket) throws IOException {
        super(socket.getInputStream()); this.socket = socket;
    }
    void begin(int milliseconds) {
        if (milliseconds <= 0) throw new IllegalArgumentException("Positive deadline required");
        deadline = System.nanoTime() + milliseconds * 1_000_000L;
    }
    private void beforeRead() throws IOException {
        if (deadline == 0) throw new IllegalStateException("Begin a message before reading");
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw new SocketTimeoutException("Message deadline exceeded");
        int timeout = (int)Math.max(1, (remaining + 999_999) / 1_000_000);
        if (timeout != lastTimeout) { socket.setSoTimeout(timeout); lastTimeout = timeout; }
    }
    private void afterRead() throws SocketTimeoutException {
        if (System.nanoTime() >= deadline) throw new SocketTimeoutException("Message deadline exceeded");
    }
    @Override public int read() throws IOException {
        beforeRead(); int value = in.read(); afterRead(); return value;
    }
    @Override public int read(byte[] bytes, int offset, int length) throws IOException {
        if (length == 0) return 0;
        beforeRead(); int count = in.read(bytes, offset, length); afterRead(); return count;
    }
}

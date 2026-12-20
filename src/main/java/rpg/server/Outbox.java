package rpg.server;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;

/**
 * Sends lines to one player from a thread of its own, so that a slow connection holds back neither
 * the room nor the other players. One that falls too far behind is disconnected.
 */
final class Outbox {

    private static final int MAX_WAITING = 500;
    private static final String END = new String("end");

    private final Socket socket;
    private final OutputStream out;
    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>(MAX_WAITING);
    private final Thread writer;

    Outbox(Socket socket, ThreadFactory threads) throws IOException {
        this.socket = socket;
        out = socket.getOutputStream();
        writer = threads.newThread(this::write);
        writer.start();
    }

    void send(String line) {
        if (!lines.offer(line)) {
            disconnect();
        }
    }

    /** Sends what is waiting, for up to a second, and stops the thread. */
    void finish() {
        if (!lines.offer(END)) {
            disconnect();
        }
        try {
            writer.join(1_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        writer.interrupt();
        disconnect();
    }

    private void write() {
        try {
            // The very same object, so that no text from a player can stop the thread.
            for (String line = lines.take(); line != END; line = lines.take()) {
                out.write((line + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            disconnect();
        } catch (InterruptedException e) {
            // finish() gave up waiting.
        }
    }

    private void disconnect() {
        try {
            socket.close();
        } catch (IOException e) {
            // Closed all the same.
        }
    }
}

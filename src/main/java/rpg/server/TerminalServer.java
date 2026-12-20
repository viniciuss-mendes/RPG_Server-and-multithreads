package rpg.server;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import rpg.room.Lobby;

/** Accepts players on a TCP port and gives each one a thread. */
public final class TerminalServer implements Closeable {

    private static final int MAX_CONNECTIONS = 1_000;

    private final Lobby lobby;
    private final ServerSocket listener;
    private final Semaphore places;
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();

    /**
     * @param port the port, or 0 for any that is free
     */
    public TerminalServer(Lobby lobby, InetAddress address, int port) throws IOException {
        this(lobby, address, port, MAX_CONNECTIONS);
    }

    TerminalServer(Lobby lobby, InetAddress address, int port, int maxConnections)
            throws IOException {
        this.lobby = lobby;
        places = new Semaphore(maxConnections);
        listener = new ServerSocket(port, 1_000, address);
    }

    public int port() {
        return listener.getLocalPort();
    }

    public void start() {
        new Thread(this::accept, "terminal-accept").start();
    }

    private void accept() {
        while (!listener.isClosed()) {
            try {
                Socket socket = listener.accept();
                if (places.tryAcquire()) {
                    connections.add(socket);
                    lobby.settings().threads().newThread(() -> serve(socket)).start();
                } else {
                    refuse(socket);
                }
            } catch (IOException e) {
                if (!listener.isClosed()) {
                    System.err.println("Não foi possível aceitar um jogador: " + e.getMessage());
                }
            }
        }
    }

    /** A few bytes always fit in the buffer of a new connection, so this does not wait. */
    private static void refuse(Socket socket) throws IOException {
        try (socket) {
            socket.getOutputStream()
                    .write("O servidor está cheio. Tente mais tarde.\r\n"
                            .getBytes(StandardCharsets.UTF_8));
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            new TerminalSession(lobby, socket).run();
        } catch (IOException e) {
            // The player left without saying goodbye. The room keeps the place for a while.
        } finally {
            connections.remove(socket);
            places.release();
        }
    }

    @Override
    public void close() throws IOException {
        listener.close();
        for (Socket socket : connections) {
            socket.close();
        }
    }
}

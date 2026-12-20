package rpg.server;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import rpg.game.Battle;

/** Accepts players on a TCP port and gives each one a thread. */
public final class TerminalServer implements Closeable {

    private static final int MAX_CONNECTIONS = 64;

    private final Battle battle;
    private final ServerSocket listener;
    private final Semaphore places = new Semaphore(MAX_CONNECTIONS);
    private final Set<Socket> connections = ConcurrentHashMap.newKeySet();

    /**
     * @param port the port, or 0 for any that is free
     */
    public TerminalServer(Battle battle, InetAddress address, int port) throws IOException {
        this.battle = battle;
        listener = new ServerSocket(port, 50, address);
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
                // Over the limit, new players wait in the queue of the operating system.
                places.acquire();
            } catch (InterruptedException e) {
                return;
            }
            try {
                Socket socket = listener.accept();
                connections.add(socket);
                new Thread(() -> serve(socket), "player-" + socket.getPort()).start();
            } catch (IOException e) {
                places.release();
                if (!listener.isClosed()) {
                    System.err.println("Não foi possível aceitar um jogador: " + e.getMessage());
                }
            }
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            new TerminalSession(battle, socket).run();
        } catch (IOException e) {
            // The player left without saying goodbye. The session has already taken the hero out.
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

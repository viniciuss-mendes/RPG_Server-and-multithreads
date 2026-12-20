package rpg;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/** Shows what the server sends and sends what is typed. The game itself is on the server. */
final class TerminalClient {

    private TerminalClient() {}

    static void run(String host, int port) {
        try (Socket socket = new Socket(host, port)) {
            Thread keyboard = new Thread(() -> sendKeyboard(socket), "keyboard");
            // Waiting for a key must not keep the program open after the server closes.
            keyboard.setDaemon(true);
            keyboard.start();
            BufferedReader in =
                    new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                System.out.println(line);
            }
            System.out.println("Conexão encerrada.");
        } catch (IOException e) {
            System.err.println("Sem conexão com " + host + ":" + port + ": " + e.getMessage());
        }
    }

    private static void sendKeyboard(Socket socket) {
        Charset charset =
                System.console() == null ? StandardCharsets.UTF_8 : System.console().charset();
        try {
            BufferedReader keyboard = new BufferedReader(new InputStreamReader(System.in, charset));
            PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
            for (String line = keyboard.readLine(); line != null; line = keyboard.readLine()) {
                out.println(line);
            }
            out.println("sair");
        } catch (IOException e) {
            // The connection closed, and the other thread says so.
        }
    }
}

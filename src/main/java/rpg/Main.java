package rpg;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import rpg.game.Battle;
import rpg.game.Dice;
import rpg.server.TerminalServer;
import rpg.server.WebServer;

/** Starts the server, or the terminal client when the first argument is {@code client}. */
public final class Main {

    private static final int TERMINAL_PORT = 4000;
    private static final int WEB_PORT = 8081;

    private Main() {}

    public static void main(String[] args) throws IOException {
        if (args.length > 0 && args[0].equals("client")) {
            TerminalClient.run(args.length > 1 ? args[1] : "127.0.0.1", TERMINAL_PORT);
            return;
        }
        // This computer only, unless the address of a network is given.
        InetAddress address = InetAddress.getByName(args.length > 0 ? args[0] : "127.0.0.1");
        Battle battle = new Battle(Dice.random(), () -> System.nanoTime() / 1_000_000);
        try {
            TerminalServer terminal = new TerminalServer(battle, address, TERMINAL_PORT);
            WebServer web = new WebServer(battle, address, WEB_PORT);
            terminal.start();
            web.start();
        } catch (BindException e) {
            System.err.println(
                    "As portas " + TERMINAL_PORT + " e " + WEB_PORT + " precisam estar livres em "
                            + address.getHostAddress() + ": " + e.getMessage());
            System.exit(1);
        }
        String host = address.isAnyLocalAddress() ? "localhost" : address.getHostAddress();
        System.out.println("Servidor de RPG no ar. Ctrl+C para parar.");
        System.out.println("  Navegador: http://" + host + ":" + WEB_PORT);
        System.out.println("  Terminal:  porta " + TERMINAL_PORT);
    }
}

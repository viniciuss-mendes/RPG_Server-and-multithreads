package rpg;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import rpg.room.Lobby;
import rpg.room.Settings;
import rpg.server.TerminalServer;
import rpg.server.WebServer;

/** Reads the command line and starts the server, the terminal client or one of the tools. */
public final class Main {

    private static final String USAGE =
            """
            Uso:
              rpg-server [ENDEREÇO] [--web=8081] [--terminal=4000]   inicia o servidor
                         [--turn=1500] [--threads=virtual|platform]
              rpg-server client [ENDEREÇO] [PORTA]                   joga em um terminal
              rpg-server load [--port=8081] [--rooms=100]            teste de carga
                         [--players=4] [--seconds=20] [--slow=0]
              rpg-server site PASTA                                  página com uma batalha gravada
            """;

    private Main() {}

    public static void main(String[] args) throws Exception {
        String command = args.length == 0 ? "" : args[0];
        try {
            switch (command) {
                case "client" ->
                        TerminalClient.run(
                                args.length > 1 ? args[1] : "127.0.0.1",
                                args.length > 2 ? Integer.parseInt(args[2]) : 4000);
                case "load" ->
                        System.exit(
                                new LoadTest(
                                                option(args, "port", 8081),
                                                option(args, "rooms", 100),
                                                option(args, "players", 4),
                                                option(args, "seconds", 20),
                                                option(args, "slow", 0))
                                        .run());
                case "site" -> Site.write(Path.of(args[1]));
                case "--help", "-h" -> System.out.print(USAGE);
                default -> serve(args);
            }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            System.err.print(USAGE);
            System.exit(2);
        }
    }

    private static void serve(String[] args) throws IOException {
        int webPort = option(args, "web", 8081);
        int terminalPort = option(args, "terminal", 4000);
        Settings settings = Settings.standard().withTurnMillis(option(args, "turn", 1_500));
        if (List.of(args).contains("--threads=platform")) {
            // Only to compare: one thread of the system for each room and each connection.
            settings = settings.withThreads(Thread.ofPlatform().factory());
        }
        // This computer only, unless the address of a network is given.
        String given = args.length > 0 && !args[0].startsWith("--") ? args[0] : "127.0.0.1";
        InetAddress address = InetAddress.getByName(given);
        Lobby lobby = new Lobby(settings);
        try {
            TerminalServer terminal = new TerminalServer(lobby, address, terminalPort);
            WebServer web = new WebServer(lobby, address, webPort);
            terminal.start();
            web.start();
        } catch (BindException e) {
            System.err.println(
                    "As portas " + terminalPort + " e " + webPort + " precisam estar livres em "
                            + address.getHostAddress() + ": " + e.getMessage());
            System.exit(1);
        }
        String host = address.isAnyLocalAddress() ? "localhost" : address.getHostAddress();
        System.out.println("Servidor de RPG no ar. Ctrl+C para parar.");
        System.out.println("  Navegador: http://" + host + ":" + webPort);
        System.out.println("  Terminal:  porta " + terminalPort);
    }

    private static int option(String[] args, String name, int otherwise) {
        String start = "--" + name + "=";
        for (String arg : args) {
            if (arg.startsWith(start)) {
                return Integer.parseInt(arg.substring(start.length()));
            }
        }
        return otherwise;
    }
}

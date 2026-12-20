package rpg.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static rpg.LoadedDice.CALM;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import rpg.game.Battle;
import rpg.game.HeroClass;
import rpg.room.Lobby;
import rpg.room.Settings;

@Timeout(20)
class TerminalServerTest {

    private static final int MAX_CONNECTIONS = 3;

    private final Lobby lobby =
            new Lobby(Settings.standard()
                    .withTurnMillis(50).withGraceMillis(300).withDice(seed -> CALM));
    private TerminalServer server;

    @BeforeEach
    void start() throws IOException {
        server = new TerminalServer(
                lobby, InetAddress.getLoopbackAddress(), 0, MAX_CONNECTIONS);
        server.start();
    }

    @AfterEach
    void stop() throws IOException {
        server.close();
        lobby.close();
    }

    /** Someone at a terminal. */
    private final class Person implements AutoCloseable {
        final Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port());
        final BufferedReader in =
                new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

        Person() throws IOException {
            socket.setSoTimeout(10_000);
        }

        void type(String... lines) throws IOException {
            for (String line : lines) {
                socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }

        String waitFor(String text) throws IOException {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.contains(text)) {
                    return line;
                }
            }
            throw new AssertionError("The connection closed before: " + text);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    @Test
    void twoPeopleFightTheSameBoss() throws IOException {
        try (Person ana = new Person(); Person bruno = new Person()) {
            ana.type("Ana", "2", "1");
            ana.waitFor("Ana (Guerreiro) entrou na sala");
            bruno.type("Ana", "x", "9", "3", "3", "Bruno");
            bruno.waitFor("Já há um herói com esse nome.");
            ana.waitFor("Bruno (Mago) entrou");

            ana.type("1");
            bruno.waitFor("Ana causou 360 de dano com Porrete.");
            bruno.type("2", "4");
            ana.waitFor("Bruno causou 640 de dano com Flama Gelada.");
            assertEquals(2 * Battle.BOSS_LIFE - 1000, lobby.rooms().get(0).bossLife());

            bruno.type("sair");
            bruno.waitFor("Até a próxima!");
            ana.waitFor("Bruno saiu da batalha.");
        }
    }

    @Test
    void aLostConnectionCanComeBackWithItsCode() throws Exception {
        String code;
        try (Person ana = new Person()) {
            ana.type("Ana", "2", "1");
            code = ana.waitFor("volte com: voltar ").replaceAll(".*voltar ", "");
            ana.type("1");
            ana.waitFor("Ana causou 360");
        }
        try (Person ana = new Person()) {
            ana.type("voltar " + code);
            ana.waitFor("De volta à sala");
            ana.waitFor("Ana  vida 4000/4000");
        }
        while (!lobby.rooms().isEmpty()) {
            Thread.sleep(10);
        }
        try (Person ana = new Person()) {
            ana.type("voltar " + code);
            ana.waitFor("Esse código não vale mais.");
            ana.type("Ana", "1", "1");
            ana.waitFor("Ana (Guerreiro) entrou na sala");
        }
    }

    @Test
    void changesRoomsAfterABattle() throws Exception {
        try (Person ana = new Person()) {
            ana.type("Ana", "2", "1");
            for (int i = 0; i < 28; i++) {
                ana.waitFor("Sua ação:");
                ana.type("1");
            }
            ana.waitFor("CHEFE DERROTADO!");
            ana.type("", "1");
            ana.waitFor("Ana (Guerreiro) entrou na sala");
            ana.type("sair");
            ana.waitFor("Até a próxima!");
        }
    }

    @Test
    void aLineWithoutEndIsCut() throws IOException {
        try (Person person = new Person()) {
            person.waitFor("Nome do seu herói");
            person.type("x".repeat(150) + "y".repeat(100));
            boolean closed;
            try {
                closed = person.in.readLine() == null;
            } catch (IOException e) {
                closed = true;
            }
            assertTrue(closed);
        }
    }

    @Test
    void aFullServerSaysSoAndTheNextPlaceWorks() throws Exception {
        Person[] people = new Person[MAX_CONNECTIONS];
        for (int i = 0; i < people.length; i++) {
            people[i] = new Person();
            people[i].waitFor("Nome do seu herói");
        }
        try (Person late = new Person()) {
            late.waitFor("O servidor está cheio.");
        }
        for (Person person : people) {
            person.close();
        }
        while (true) {
            try (Person next = new Person()) {
                if (next.in.readLine().contains("RPG")) {
                    return;
                }
            }
            Thread.sleep(20);
        }
    }

    @Test
    void terminalsAndOtherPlayersShareTheRooms() throws Exception {
        String room = lobby.create("", 0, "Web", HeroClass.TROLL).room().code();
        try (Person ana = new Person()) {
            ana.type("Ana");
            ana.waitFor("3) Sala " + room + " - 1 de 8 heróis");
        }
    }
}

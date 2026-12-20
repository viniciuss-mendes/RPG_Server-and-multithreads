package rpg.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

@Timeout(20)
class TerminalServerTest {

    private final Battle battle =
            new Battle(
                    (min, max) -> min == 1 && max == 100 ? 100 : min == 1 && max == 6 ? 5 : min,
                    () -> System.nanoTime() / 1_000_000);
    private TerminalServer server;

    @BeforeEach
    void start() throws IOException {
        server = new TerminalServer(battle, InetAddress.getLoopbackAddress(), 0);
        server.start();
    }

    @AfterEach
    void stop() throws IOException {
        server.close();
    }

    /** Someone at a terminal. */
    private final class Person implements AutoCloseable {
        final Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port());
        final BufferedReader in =
                new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));

        Person() throws IOException {}

        void type(String... lines) throws IOException {
            for (String line : lines) {
                socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }

        void waitFor(String text) throws IOException {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.contains(text)) {
                    return;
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
            ana.type("Ana", "1");
            ana.waitFor("Ana (Guerreiro) entrou");
            bruno.type("Ana", "x", "9", "3", "Bruno");
            bruno.waitFor("Já há um herói com esse nome.");
            ana.waitFor("Bruno (Mago) entrou");

            ana.type("1");
            bruno.waitFor("Ana causou 360 de dano com Porrete.");
            bruno.type("2", "4");
            ana.waitFor("Bruno causou 640 de dano com Flama Gelada.");
            assertEquals(Battle.BOSS_LIFE - 1000, battle.view().bossLife());

            bruno.type("sair");
            bruno.waitFor("Até a próxima!");
            ana.waitFor("Bruno saiu da batalha.");
        }
    }

    @Test
    void aLostConnectionTakesTheHeroOut() throws Exception {
        battle.join("Fica", HeroClass.TROLL);
        try (Person ana = new Person()) {
            ana.type("Ana", "1");
            ana.waitFor("Ana (Guerreiro) entrou");
        }
        while (battle.view().heroes().size() > 1) {
            Thread.sleep(10);
        }
    }

    @Test
    void aLineWithoutEndIsCut() throws IOException {
        try (Person person = new Person()) {
            person.waitFor("Nome do seu herói:");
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
}

package rpg.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static rpg.LoadedDice.CALM;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.HeroClass;
import rpg.game.RefusedException;
import rpg.room.Lobby;
import rpg.room.Settings;

@Timeout(30)
class WebServerTest {

    private static final int MAX_STREAMS = 3;

    private Lobby lobby;
    private WebServer server;

    @BeforeEach
    void start() throws IOException {
        start(Settings.standard().withGraceMillis(300).withDice(seed -> CALM));
    }

    private void start(Settings settings) throws IOException {
        lobby = new Lobby(settings);
        server = new WebServer(lobby, InetAddress.getLoopbackAddress(), 0, MAX_STREAMS);
        server.start();
    }

    @AfterEach
    void stop() {
        server.close();
        lobby.close();
    }

    private static HttpClient browser() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path));
    }

    private HttpResponse<String> get(HttpClient browser, String path) throws Exception {
        return browser.send(request(path).build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient browser, String path, String form)
            throws Exception {
        return browser.send(
                request(path).POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                BodyHandlers.ofString());
    }

    private String onlyRoom() {
        return lobby.rooms().get(0).code();
    }

    private InputStream events(HttpClient browser) throws Exception {
        return browser.send(request("/api/events?room=" + onlyRoom()).build(),
                BodyHandlers.ofInputStream()).body();
    }

    private static String waitFor(BufferedReader events, String text) throws IOException {
        for (String line = events.readLine(); line != null; line = events.readLine()) {
            if (line.contains(text)) {
                return line;
            }
        }
        throw new AssertionError("The stream ended before: " + text);
    }

    private static BufferedReader reader(InputStream events) {
        return new BufferedReader(new InputStreamReader(events, StandardCharsets.UTF_8));
    }

    @Test
    void playsAndShowsEveryTurnToEveryone() throws Exception {
        HttpClient ana = browser();
        assertEquals(201, post(ana, "/api/heroes", "name=%22Ana%22&class=GUERREIRO").statusCode());

        try (InputStream mine = events(ana); InputStream other = events(browser())) {
            BufferedReader anaEvents = reader(mine);
            BufferedReader otherEvents = reader(other);
            String first = waitFor(anaEvents, "data:");
            assertTrue(first.contains("\"you\":1"), first);
            assertTrue(first.contains("\"name\":\"\\\"Ana\\\"\""), first);
            assertTrue(waitFor(otherEvents, "data:").contains("\"you\":0"));
            waitFor(anaEvents, "\"watching\":1");

            assertEquals(200, post(ana, "/api/actions", "action=attack").statusCode());
            waitFor(anaEvents, "\"bossLife\":9640");
            waitFor(otherEvents, "causou 360 de dano com Porrete.");

            HttpResponse<String> hurry = post(ana, "/api/actions", "action=attack");
            assertEquals(409, hurry.statusCode());
            assertTrue(hurry.body().contains("Espere seu próximo turno."));
        }
    }

    @Test
    void aHeroLeavesSomeTimeAfterItsPageCloses() throws Exception {
        post(browser(), "/api/heroes", "name=Ana&class=MAGO");
        assertEquals(1, lobby.rooms().size());
        HttpClient ana = browser();
        post(ana, "/api/heroes", "name=Bruno&class=MAGO&room=" + onlyRoom());

        while (!lobby.rooms().isEmpty()) {
            Thread.sleep(10);
        }
        assertEquals(404, get(ana, "/api/events?room=ABCD").statusCode());
    }

    @Test
    void leavingIsImmediate() throws Exception {
        HttpClient ana = browser();
        post(ana, "/api/heroes", "name=Ana&class=MAGO");
        assertTrue(get(ana, "/api/lobby").body().contains("\"yours\":\"" + onlyRoom() + "\""));
        assertEquals(200, post(ana, "/api/leave", "").statusCode());
        assertTrue(get(ana, "/api/lobby").body().contains("\"yours\":null"));
    }

    @Test
    void nobodyPlaysWithoutTheirOwnHero() throws Exception {
        lobby.create("", 0, "Ana", HeroClass.MAGO);

        assertEquals(409, post(browser(), "/api/actions", "action=attack").statusCode());

        assertEquals(Battle.BOSS_LIFE, lobby.rooms().get(0).bossLife());
    }

    @Test
    void refusesWhatItDoesNotUnderstand() throws Exception {
        HttpClient ana = browser();

        assertEquals(400, post(ana, "/api/heroes", "name=Ana&class=DEUS").statusCode());
        assertEquals(400, post(ana, "/api/heroes", "name=%zz&class=MAGO").statusCode());
        assertEquals(400, post(ana, "/api/heroes", "name=" + "x".repeat(2000)).statusCode());
        assertEquals(400,
                post(ana, "/api/heroes", "name=Ana&class=MAGO&allies=999").statusCode());
        assertEquals(400, post(ana, "/api/heroes", "name=Ana&class=MAGO&allies=x").statusCode());
        assertEquals(409, post(ana, "/api/heroes", "name=&class=MAGO").statusCode());
        assertEquals(409, post(ana, "/api/heroes", "name=Ana&class=MAGO&room=..").statusCode());
        assertEquals(400, post(ana, "/api/actions", "action=99999;Ana").statusCode());
        assertEquals(404, get(ana, "/../build.gradle.kts").statusCode());
        assertEquals(404, get(ana, "/api/replay?id=%2e%2e").statusCode());
        assertEquals(404, get(ana, "/api/replay").statusCode());
    }

    @Test
    void refusesFormsFromOtherSites() throws Exception {
        HttpRequest.Builder form = request("/api/heroes")
                .POST(HttpRequest.BodyPublishers.ofString("name=Ana&class=MAGO"));

        assertEquals(400, browser().send(
                form.copy().header("Origin", "http://example.com").build(),
                BodyHandlers.ofString()).statusCode());
        assertEquals(201, browser().send(
                form.copy().header("Origin", "http://127.0.0.1:" + server.port()).build(),
                BodyHandlers.ofString()).statusCode());
    }

    @Test
    void servesThePage() throws Exception {
        HttpResponse<String> page = get(browser(), "/");

        assertEquals(200, page.statusCode());
        assertTrue(page.body().startsWith("<!DOCTYPE html>"));
        assertTrue(
                page.headers().firstValue("Content-Security-Policy").orElse("")
                        .contains("default-src 'none'"));
        for (String file : PageFiles.NAMES) {
            assertEquals(200, get(browser(), "/" + file).statusCode(), file);
        }
        assertTrue(get(browser(), "/api/classes").body().contains("\"label\":\"Ladrão\""));
    }

    @Test
    void aFinishedBattleCanBeWatchedAgain() throws Exception {
        stop();
        start(Settings.standard().withTurnMillis(0).withDice(seed -> CALM));
        HttpClient ana = browser();
        post(ana, "/api/heroes", "name=Ana&class=GUERREIRO");
        while (lobby.replays().isEmpty()) {
            assertEquals(200, post(ana, "/api/actions", "action=attack").statusCode());
        }

        String id = lobby.replays().get(0).id();
        assertTrue(get(ana, "/api/lobby").body().contains("\"id\":\"" + id + "\""));
        String replay = get(ana, "/api/replay?id=" + id).body();
        assertTrue(replay.contains("Ana causou 360 de dano"), replay);
        assertTrue(replay.endsWith("CHEFE DERROTADO! Parabéns, heróis!\"}]}]}"), replay);
    }

    /** Someone who asks for the news and never reads them. */
    private Socket stuckPage() throws Exception {
        Socket socket = new Socket();
        socket.setReceiveBufferSize(1_024);
        socket.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), server.port()));
        socket.getOutputStream().write(
                ("GET /api/events?room=" + onlyRoom() + " HTTP/1.1\r\nHost: localhost\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        while (!get(browser(), "/api/status").body().contains("\"pages\":1")) {
            Thread.sleep(10);
        }
        return socket;
    }

    @Test
    void aPageThatDoesNotReadIsDroppedWithoutHoldingTheRoom() throws Exception {
        stop();
        start(Settings.standard().withTurnMillis(0).withDice(seed -> (min, max) ->
                min == 1 && max == 100 ? 1 : min));
        Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.MAGO);
        try (Socket stuck = stuckPage()) {
            assertTrue(stuck.isConnected());
            long slowest = 0;
            // The boss dodges every blow, so the battle goes on for as long as the test needs.
            while (get(browser(), "/api/status").body().contains("\"pages\":1")) {
                for (int i = 0; i < 500; i++) {
                    long start = System.nanoTime();
                    ana.room().act(ana.token(), new Action.Attack());
                    slowest = Math.max(slowest, System.nanoTime() - start);
                }
            }
            assertTrue(slowest < 1_000_000_000L, "A move took " + slowest / 1_000_000 + " ms");
        }
    }

    @Test
    void aRequestThatNeverEndsIsCut() throws Exception {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.port())) {
            socket.getOutputStream().write("GET / HTTP/1.1\r\nHost: loc".getBytes(
                    StandardCharsets.UTF_8));
            socket.setSoTimeout(15_000);
            int read;
            try {
                read = socket.getInputStream().read();
            } catch (java.net.SocketTimeoutException e) {
                throw new AssertionError("Still open", e);
            } catch (IOException e) {
                read = -1;
            }
            assertEquals(-1, read);
        }
    }

    @Test
    void thereIsALimitOfPages() throws Exception {
        lobby.create("", 0, "Ana", HeroClass.MAGO);
        InputStream[] pages = new InputStream[MAX_STREAMS];
        for (int i = 0; i < pages.length; i++) {
            pages[i] = events(browser());
        }
        assertEquals(503, get(browser(), "/api/events?room=" + onlyRoom()).statusCode());
        for (InputStream page : pages) {
            page.close();
        }
        // The server finds out that they closed when it writes to them.
        while (!get(browser(), "/api/status").body().contains("\"pages\":0")) {
            Thread.sleep(50);
        }
    }

    @Test
    void refusedMovesDoNotBreakARoom() {
        Lobby.Ticket ana = lobby.create("", 0, "Ana", HeroClass.MAGO);
        ana.room().act(ana.token(), new Action.Attack());
        org.junit.jupiter.api.Assertions.assertThrows(
                RefusedException.class,
                () -> ana.room().act(ana.token(), new Action.Attack()));
        assertEquals(1, lobby.rooms().size());
    }
}

package rpg.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.InetAddress;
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
import rpg.game.Battle;
import rpg.game.HeroClass;

@Timeout(20)
class WebServerTest {

    private final Battle battle =
            new Battle(
                    (min, max) -> min == 1 && max == 100 ? 100 : min == 1 && max == 6 ? 5 : min,
                    () -> System.nanoTime() / 1_000_000);
    private WebServer server;

    @BeforeEach
    void start() throws IOException {
        server = new WebServer(battle, InetAddress.getLoopbackAddress(), 0, 300);
        server.start();
    }

    @AfterEach
    void stop() {
        server.close();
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

        try (InputStream mine =
                        ana.send(request("/api/events").build(), BodyHandlers.ofInputStream())
                                .body();
                InputStream other =
                        browser().send(request("/api/events").build(), BodyHandlers.ofInputStream())
                                .body()) {
            BufferedReader anaEvents = reader(mine);
            BufferedReader otherEvents = reader(other);
            String first = waitFor(anaEvents, "data:");
            assertTrue(first.contains("\"you\":1"), first);
            assertTrue(first.contains("\"name\":\"\\\"Ana\\\"\""), first);
            assertTrue(waitFor(otherEvents, "data:").contains("\"you\":null"));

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
        battle.join("Fica", HeroClass.TROLL);
        post(browser(), "/api/heroes", "name=Ana&class=MAGO");
        assertEquals(2, battle.view().heroes().size());

        while (battle.view().heroes().size() > 1) {
            Thread.sleep(10);
        }
    }

    @Test
    void nobodyPlaysWithoutTheirOwnHero() throws Exception {
        battle.join("Ana", HeroClass.MAGO);

        assertEquals(409, post(browser(), "/api/actions", "action=attack").statusCode());

        assertEquals(Battle.BOSS_LIFE, battle.view().bossLife());
    }

    @Test
    void refusesWhatItDoesNotUnderstand() throws Exception {
        HttpClient ana = browser();

        assertEquals(400, post(ana, "/api/heroes", "name=Ana&class=DEUS").statusCode());
        assertEquals(400, post(ana, "/api/heroes", "name=%zz&class=MAGO").statusCode());
        assertEquals(400, post(ana, "/api/heroes", "name=" + "x".repeat(2000)).statusCode());
        assertEquals(409, post(ana, "/api/heroes", "name=&class=MAGO").statusCode());
        assertEquals(400, post(ana, "/api/actions", "action=99999;Ana").statusCode());
        assertEquals(404, get(ana, "/../build.gradle.kts").statusCode());
    }

    @Test
    void servesThePage() throws Exception {
        HttpResponse<String> page = get(browser(), "/");

        assertEquals(200, page.statusCode());
        assertTrue(page.body().startsWith("<!DOCTYPE html>"));
        assertTrue(
                page.headers().firstValue("Content-Security-Policy").orElse("")
                        .contains("default-src 'none'"));
        assertTrue(get(browser(), "/api/classes").body().contains("\"label\":\"Ladrão\""));
    }
}

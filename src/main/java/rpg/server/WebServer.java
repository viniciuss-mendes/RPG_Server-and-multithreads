package rpg.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import rpg.game.Action;
import rpg.game.Battle;
import rpg.game.BattleView;
import rpg.game.HeroClass;
import rpg.game.HeroView;
import rpg.game.RefusedException;
import rpg.game.Spell;
import rpg.game.Weapon;

/**
 * The same battle in the browser. Moves arrive as forms, and what happens goes out as server-sent
 * events, each page on a thread of its own.
 */
public final class WebServer implements Closeable {

    private static final int MAX_FORM_BYTES = 1_000;
    private static final int MAX_STREAMS = 128;
    private static final int MAX_WAITING = 200;
    private static final String COOKIE = "rpg_hero";
    private static final String PAGE_POLICY =
            "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self';"
                    + " connect-src 'self'; base-uri 'none'; form-action 'none';"
                    + " frame-ancestors 'none'";

    private static final Map<String, String> FILES =
            Map.of(
                    "/", "index.html",
                    "/app.js", "app.js",
                    "/style.css", "style.css",
                    "/icon.svg", "icon.svg");
    private static final Map<String, String> TYPES =
            Map.of(
                    "html", "text/html; charset=utf-8",
                    "js", "text/javascript; charset=utf-8",
                    "css", "text/css; charset=utf-8",
                    "svg", "image/svg+xml");

    /** A hero played in a browser, for as long as a page shows it. */
    private static final class Player {
        final int heroId;
        int pages;
        int visits;

        Player(int heroId) {
            this.heroId = heroId;
        }
    }

    private record Update(BattleView view, List<String> news) {}

    private final Battle battle;
    private final HttpServer server;
    private final long leaveAfterMillis;
    private final ExecutorService threads = Executors.newCachedThreadPool();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Map<String, Player> players = new ConcurrentHashMap<>();
    private final Semaphore streams = new Semaphore(MAX_STREAMS);
    private final SecureRandom random = new SecureRandom();

    /**
     * @param port the port, or 0 for any that is free
     */
    public WebServer(Battle battle, InetAddress address, int port) throws IOException {
        this(battle, address, port, 10_000);
    }

    /**
     * @param leaveAfterMillis how long a hero stays after its page closes, so that reloading works
     */
    WebServer(Battle battle, InetAddress address, int port, long leaveAfterMillis)
            throws IOException {
        this.battle = battle;
        this.leaveAfterMillis = leaveAfterMillis;
        server = HttpServer.create(new InetSocketAddress(address, port), 0);
        server.setExecutor(threads);
        server.createContext("/", this::handle);
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void start() {
        server.start();
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
        timer.shutdownNow();
    }

    private void handle(HttpExchange http) throws IOException {
        try (http) {
            String route = http.getRequestMethod() + " " + http.getRequestURI().getPath();
            try {
                switch (route) {
                    case "GET /api/classes" -> sendJson(http, 200, classes());
                    case "GET /api/events" -> stream(http);
                    case "POST /api/heroes" -> join(http);
                    case "POST /api/actions" -> act(http);
                    default -> sendFile(http, route);
                }
            } catch (RefusedException e) {
                sendJson(http, 409, Map.of("error", e.getMessage()));
            } catch (IllegalArgumentException e) {
                sendJson(http, 400, Map.of("error", "Pedido inválido."));
            }
        }
    }

    private void join(HttpExchange http) throws IOException {
        Map<String, String> form = readForm(http);
        HeroClass heroClass = HeroClass.valueOf(form.getOrDefault("class", ""));
        Player current = players.get(token(http));
        if (current != null && battle.view().phase() == BattleView.Phase.FIGHTING
                && battle.view().hero(current.heroId).isPresent()) {
            throw new RefusedException("Você já tem um herói nesta batalha.");
        }
        Player player = new Player(battle.join(form.getOrDefault("name", ""), heroClass));
        byte[] secret = new byte[16];
        random.nextBytes(secret);
        String token = HexFormat.of().formatHex(secret);
        players.put(token, player);
        leaveLater(token, player);
        http.getResponseHeaders()
                .add("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
        sendJson(http, 201, Map.of("id", player.heroId));
    }

    private void act(HttpExchange http) throws IOException {
        Map<String, String> form = readForm(http);
        Player player = players.get(token(http));
        String option = form.getOrDefault("option", "");
        Action action =
                switch (form.getOrDefault("action", "")) {
                    case "attack" -> new Action.Attack();
                    case "cast" -> new Action.Cast(Spell.valueOf(option));
                    case "equip" -> new Action.Equip(Weapon.valueOf(option));
                    case "legendary" -> new Action.Legendary();
                    default -> throw new IllegalArgumentException();
                };
        // No hero has the id 0, and the battle says what to do about that.
        battle.act(player == null ? 0 : player.heroId, action);
        sendJson(http, 200, Map.of());
    }

    /** Sends the battle now and after each change, until the page closes. */
    private void stream(HttpExchange http) throws IOException {
        if (!streams.tryAcquire()) {
            sendJson(http, 503, Map.of("error", "O servidor está cheio."));
            return;
        }
        String token = token(http);
        Player player = players.get(token);
        BlockingQueue<Update> updates = new LinkedBlockingQueue<>(MAX_WAITING);
        Thread self = Thread.currentThread();
        Battle.Listener listener =
                (view, news) -> {
                    if (!updates.offer(new Update(view, news))) {
                        // Too far behind. The browser connects again and gets the whole picture.
                        self.interrupt();
                    }
                };
        if (player != null) {
            synchronized (player) {
                player.pages++;
                player.visits++;
            }
        }
        try {
            updates.add(new Update(battle.listen(listener), List.of()));
            http.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            http.getResponseHeaders().set("Cache-Control", "no-store");
            http.sendResponseHeaders(200, 0);
            OutputStream out = http.getResponseBody();
            while (true) {
                // Without news, a comment finds out whether the page is still there.
                Update update = updates.poll(2, TimeUnit.SECONDS);
                String event =
                        update == null
                                ? ":\n\n"
                                : "data: " + Json.write(describe(update, player)) + "\n\n";
                out.write(event.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        } catch (InterruptedException e) {
            // Closing, or the page was too slow.
        } finally {
            battle.ignore(listener);
            streams.release();
            if (player != null) {
                synchronized (player) {
                    player.pages--;
                }
                leaveLater(token, player);
            }
        }
    }

    /** Takes the hero out if no page has shown it by then. */
    private void leaveLater(String token, Player player) {
        int visits;
        synchronized (player) {
            visits = player.visits;
        }
        if (timer.isShutdown()) {
            return;
        }
        timer.schedule(
                () -> {
                    synchronized (player) {
                        if (player.pages > 0 || player.visits != visits) {
                            return;
                        }
                    }
                    players.remove(token);
                    battle.leave(player.heroId);
                },
                leaveAfterMillis,
                TimeUnit.MILLISECONDS);
    }

    private static Map<String, Object> describe(Update update, Player player) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("phase", update.view().phase().name());
        event.put("bossLife", update.view().bossLife());
        event.put("bossMaxLife", Battle.BOSS_LIFE);
        event.put("turnMillis", Battle.TURN_MILLIS);
        event.put("you", player == null ? null : player.heroId);
        event.put("heroes", update.view().heroes().stream().map(WebServer::describe).toList());
        event.put("news", update.news());
        return event;
    }

    private static Map<String, Object> describe(HeroView hero) {
        return Map.of(
                "id", hero.id(),
                "name", hero.name(),
                "class", hero.heroClass().name(),
                "life", hero.life(),
                "mana", hero.mana(),
                "weapon", hero.weapon().name(),
                "legendary", hero.legendaryReady());
    }

    private static List<Object> classes() {
        List<Object> classes = new ArrayList<>();
        for (HeroClass c : HeroClass.values()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", c.name());
            entry.put("label", c.label());
            entry.put("life", c.life());
            entry.put("mana", c.mana());
            entry.put("strength", c.strength());
            entry.put("magic", c.magic());
            entry.put("armor", c.armor());
            entry.put("resistance", c.resistance());
            entry.put("agility", c.agility());
            entry.put(
                    "weapons",
                    c.weapons().stream()
                            .map(w -> Map.of("id", w.name(), "label", w.label(),
                                    "min", w.minDamage(), "max", w.maxDamage()))
                            .toList());
            entry.put(
                    "spells",
                    c.spells().stream()
                            .map(s -> Map.of("id", s.name(), "label", s.label(), "cost", s.cost(),
                                    "power", s.power(), "healing", s.healing()))
                            .toList());
            classes.add(entry);
        }
        return classes;
    }

    private static String token(HttpExchange http) {
        return http.getRequestHeaders().getOrDefault("Cookie", List.of()).stream()
                .flatMap(header -> Arrays.stream(header.split(";")))
                .map(String::strip)
                .filter(cookie -> cookie.startsWith(COOKIE + "="))
                .map(cookie -> cookie.substring(COOKIE.length() + 1))
                .findFirst()
                .orElse("");
    }

    private static Map<String, String> readForm(HttpExchange http) throws IOException {
        byte[] body = http.getRequestBody().readNBytes(MAX_FORM_BYTES + 1);
        if (body.length > MAX_FORM_BYTES) {
            throw new IllegalArgumentException("Form too long");
        }
        Map<String, String> form = new HashMap<>();
        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2) {
                form.put(parts[0], URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
            }
        }
        return form;
    }

    /** Only the files of the list, so no path can reach anything else. */
    private static void sendFile(HttpExchange http, String route) throws IOException {
        String file = route.startsWith("GET ") ? FILES.get(route.substring(4)) : null;
        if (file == null) {
            sendJson(http, 404, Map.of("error", "Não encontrado."));
            return;
        }
        try (InputStream content = WebServer.class.getResourceAsStream("/web/" + file)) {
            http.getResponseHeaders().set("Content-Security-Policy", PAGE_POLICY);
            send(http, 200, TYPES.get(file.substring(file.indexOf('.') + 1)),
                    content.readAllBytes());
        }
    }

    private static void sendJson(HttpExchange http, int status, Object body) throws IOException {
        send(http, status, "application/json; charset=utf-8",
                Json.write(body).getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange http, int status, String type, byte[] body)
            throws IOException {
        http.getResponseHeaders().set("Content-Type", type);
        http.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        http.getResponseHeaders().set("Cache-Control", "no-store");
        http.sendResponseHeaders(status, body.length);
        http.getResponseBody().write(body);
    }
}
